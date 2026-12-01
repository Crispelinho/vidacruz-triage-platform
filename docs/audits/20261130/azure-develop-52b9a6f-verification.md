# Azure R-06 verification on develop 52b9a6f (2026-11-30)

## Target

| Item | Value |
|---|---|
| Commit | `develop` `52b9a6f`. It includes #262 (paraphrase recall), #263 (pgvector V7, query rewrite, queue cap 25, 503 `RETRIEVAL_SATURATED`, scheduler metrics), #264 (saturation panels and alerts), #265 and #268 |
| Deploy | `deploy.yml` run `46406069004`, `success`, 2026-11-30 11:05Z |
| Images | `triage-service` and `clinical-assistant-service` tagged `52b9a6fd2965…`, 2/2 replicas ready each; `jaeger:2.20.0` 1/1 |
| Assistant schema | Flyway applied V3 → V7 on an empty schema (the environment had been recreated), ending with `7 - inline embedding storage`, without errors |
| Host | `https://vidacruz-l7rsr6.northcentralus.cloudapp.azure.com` |

## Result

Raw report: [`azure-develop-52b9a6f-r6.txt`](azure-develop-52b9a6f-r6.txt). Script: `scripts/verify-azure-r6.ps1` as on `develop` at the time. The API keys are read from the cluster secrets by the script, and none appears in the report.

**12 PASS, 1 FAIL as written. All 13 checks pass once the stale Jaeger check is corrected (see below).**

| Check | Result |
|---|---|
| Health triage / assistant via `/ops` | PASS, 200 / 200 |
| Critical registration with `traceparent` | PASS, 201, `CRITICO` |
| RF-03 SLA escalation on Azure | PASS, escalated after 5.2 min (SLA 5) |
| RF-06 invalid / valid / duplicate acknowledgement | PASS, 400 `TRG-004` / 200 `RECONOCIDA` / 409 `TRG-009` |
| RF-06 SSE snapshot + heartbeat, live alert + resolved | PASS |
| RF-06 patient transition to `EN_CONSULTA` | PASS |
| RAG chat 5/5 real-provider smoke (PROTO-001) | PASS, 5/5 HTTP 200 and grounded |
| Kafka consumer carries `traceparent` | PASS |
| ~~Jaeger in Azure (expected absent)~~ | **FAIL as written.** The check is stale, not a regression: Jaeger was added to the AKS namespace on purpose by #226 (`8baabda`, 2026-11-29). This PR replaces it with the check below |
| **Jaeger in Azure holds the shared trace** (new) | **PASS**: trace `7c2e9b41…`, 7 spans, services `clinical-assistant-service, triage-service` |

## Shared trace in Azure (ADR-11 gate)

The trace of the R-06 registration was read from the in-cluster Jaeger, through a temporary `kubectl port-forward` and `/api/traces/{id}`. Only a summary is recorded here. The raw trace is not committed, because its span tags carry security metadata.

| # | Service | Span | Kind | Status |
|---|---|---|---|---|
| 1 | triage-service | `http post /triage/pacientes` | server | 201, 227.8 ms |
| 2 | triage-service | `security filterchain before` | internal | OK |
| 3 | triage-service | `authorize exchange` | internal | OK |
| 4 | triage-service | `secured request` | internal | OK |
| 5 | triage-service | `security filterchain after` | internal | OK |
| 6 | triage-service | `triaje.eventos publish` | producer | 896.8 ms |
| 7 | clinical-assistant-service | `triaje.eventos receive` | consumer | 34.1 ms |

- The root span references the parent span sent by the client in `traceparent`.
- One trace id spans the HTTP request, the outbox publish and the assistant's Kafka consumer.
- ADR-11 listed this as open ("El trace compartido sigue sin evidencia"). This record is the Azure evidence for it.
- ADR status changes are a separate decision and are not made here.

Caveat: R-06 uses a fixed trace id. A later run against the same Jaeger storage adds its spans to the same trace. This run found exactly one registration's spans.

## Not covered

- The pgvector saturation path (503 `RETRIEVAL_SATURATED`, scheduler metrics) was not exercised in Azure. Its live evidence is local: [`pgvector-saturation-grafana.md`](pgvector-saturation-grafana.md).
- The JDBC pool-size follow-up (`thread-cap + 1`) is in a separate PR opened after this deploy, so it is not part of `52b9a6f`.
