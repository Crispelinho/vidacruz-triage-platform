# pgvector scheduler saturation: live Grafana and Prometheus evidence (ADR-04, 2026-11-30)

> Live HTTP load against a local Compose stack, read through Prometheus and Grafana. It complements the JUnit load
> test in [`../20261129/pgvector-load.md`](../20261129/pgvector-load.md), which reads the same meters from
> Micrometer in memory. No patient data, prompts or real provider keys were used. The API key is the demo default
> from `docker-compose.yml`, the one `prometheus.yml` also uses to scrape.

## Summary

| Check | Result |
|---|---|
| Queue depth on the dashboard under saturation | Held at **100** = 4 threads × `queued-task-cap: 25` ([02](pgvector-saturation-grafana/02-grafana-pgvector-panels-during-saturation.png), [04](pgvector-saturation-grafana/04-prometheus-queued-during-saturation.png)) |
| Threads | **4**, the scheduler cap |
| Rejections | Prometheus `pgvector_jdbc_scheduler_rejected_total` = **142,748**, exactly the 503s the client saw (1,167 smoke + 141,581 saturation). Peak about 45,000 per minute ([07](pgvector-saturation-grafana/07-prometheus-rejections-per-minute.png)) |
| Hikari `hikaricp_connections_pending` | **0** for the whole run. This confirms live that the pool panel cannot show this saturation (F-3) |
| `PgvectorSchedulerBacklog` | **Firing** during saturation ([03](pgvector-saturation-grafana/03-prometheus-alerts-firing.png)) |
| `PgvectorRetrievalSaturated` | **Firing** during saturation |
| Recovery | All 9 rules inactive at 09:34:03Z, 7 min after the load dropped ([06](pgvector-saturation-grafana/06-prometheus-alerts-recovered.png)). Queue back to about 0 ([05](pgvector-saturation-grafana/05-grafana-pgvector-panels-after-recovery.png)) |

## Stack

- **Code:** a local merge, never pushed, of `develop` `460ed98` + PR #263 `04a6445` + PR #264 `d806f63`. Includes V7 inline storage, the 25-per-thread cap, the 503 mapping, the scheduler meters, the two dashboard panels and the two alert rules.
- **Legend fix:** the corrected legend of the saturation panel (commit after `d806f63` on PR #264) was copied into the running stack at about 09:23Z. Grafana reloaded it, so every screenshot shows it.
- **Compose:** `docker compose -p vidacruz-satev up -d --build`, the full stack without the `ollama` profile.
  - Host ports were moved to an unused 3xxxx range, so the run did not touch other local stacks or the Docker Desktop Kubernetes cluster.
  - `ASSISTANT_API_KEY` and the other key variables were removed from the environment for the command only. Compose then used its demo defaults, which are the keys Prometheus scrapes with.
- **Prometheus:** `prom/prometheus:v3.5.0`, scrape and evaluation interval 5 s.
- **Grafana:** `grafana/grafana:12.1.1`, anonymous viewer.
- **Host:** Windows 11, Docker Desktop 29.2.1.
- **Time zones:** Grafana screenshots show local time (UTC−5); Prometheus screenshots and this document use UTC.

## Load

[`Load.java`](pgvector-saturation-grafana/Load.java) keeps a fixed number of HTTP requests in flight:
- endpoint: `GET /clinical/corpus/retrieve?query=…`, which runs only the pgvector retrieval, with no LLM;
- client: Java `HttpClient`;
- queries: eight protocol queries in rotation, over the 3-fragment seed corpus.

Raw results: [`load-phases.jsonl`](pgvector-saturation-grafana/load-phases.jsonl).

| Phase (UTC) | In flight | Requests | 200 | 503 | Client p50 / p95 / p99 (ms) |
|---|---|---|---|---|---|
| Smoke, 09:19:56–09:20:07 | 400 | 1,838 | 671 | 1,167 | 1,738 / 4,992 / 5,866 |
| Baseline, 09:20:35–09:22:35 | 10 | 29,184 | 29,184 | 0 | 28 / 90 / 179 |
| Saturation, 09:22:42–09:26:43 | 400 | 288,812 | 147,231 | **141,581** | 257 / 788 / 1,391 |
| Recovery, 09:26:51–09:33:51 | 5 | 242,795 | 242,795 | 0 | 7 / 16 / 28 |

During saturation about half the requests were turned away with 503. The ones accepted waited at most about 1.4 s
(p99), because the queue holds 100 and not 400. This is the fail-fast behaviour ADR-04 asks for.

## Alerts

From the Prometheus `/api/v1/alerts` API, read at 09:26:22Z (during saturation) and at 09:34:03Z (after recovery):

| Alert | During saturation | After recovery | Note |
|---|---|---|---|
| `PgvectorSchedulerBacklog` | firing, `activeAt` 09:22:53Z | inactive | Pending 11 s after saturation started, firing one minute later (`for: 1m`) |
| `PgvectorRetrievalSaturated` | firing, `activeAt` 09:20:03Z | inactive | Fired on the smoke run's rejections and stayed active while rejections continued. It clears 5 min after the last rejection (`increase[5m]`) |
| `HttpServerErrorRatioHigh` | firing, `activeAt` 09:22:58Z | inactive | Expected: the 503s are more than 5% of requests. It is the existing generic alert, not specific to pgvector |
| The other six rules | inactive | inactive | Both targets `up` |

The exact clearing times were not recorded. Only the state at 09:34:03Z was.

## What this does not show

- **The `consultations answered 503 RETRIEVAL_SATURATED` series stays at 0.** This load used `/clinical/corpus/retrieve`, and that series counts only `POST /asistente/consulta`. Each saturated retrieve request is counted in `rejected tasks` and answered 503 by `CorpusExceptionHandler`. A consultation-path run would need a working LLM, so it was not done. The panel description says what each series counts.
- **The 503 body code was not sampled during this run.** `RETRIEVAL_SATURATED` is covered by `RAGControllerTest` and `CorpusControllerTest` in PR #263.
- **This is not a capacity benchmark.** The service, PostgreSQL, Prometheus, Grafana and the load client shared one workstation. The throughput of about 600 requests per second with 400 in flight is an order of magnitude for this host, not a sizing figure.
- **This was not run in Azure.**

## Screenshots

| # | File | Taken (UTC) |
|---|---|---|
| 01 | [Full dashboard during saturation](pgvector-saturation-grafana/01-grafana-dashboard-during-saturation.png) | 09:25:59 |
| 02 | [pgvector panels during saturation](pgvector-saturation-grafana/02-grafana-pgvector-panels-during-saturation.png) (crop of 01) | 09:25:59 |
| 03 | [Prometheus alerts: three firing](pgvector-saturation-grafana/03-prometheus-alerts-firing.png) | 09:26:04 |
| 04 | [Prometheus `pgvector_jdbc_scheduler_queued`](pgvector-saturation-grafana/04-prometheus-queued-during-saturation.png) | 09:26:10 |
| 05 | [pgvector panels after recovery](pgvector-saturation-grafana/05-grafana-pgvector-panels-after-recovery.png) | 09:34:18 |
| 06 | [Prometheus alerts: all inactive](pgvector-saturation-grafana/06-prometheus-alerts-recovered.png) | 09:34:22 |
| 07 | [Prometheus rejections per minute, whole run](pgvector-saturation-grafana/07-prometheus-rejections-per-minute.png) | 09:34:35 |

Screenshots were taken with headless Chrome against the anonymous Grafana viewer and the Prometheus UI.
