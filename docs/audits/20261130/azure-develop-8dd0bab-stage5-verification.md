# Azure Stage 5 verification for `8dd0bab` (2026-11-30)

## Scope and provenance

Read-only checks after the owner confirmed the deployment. Only counts, statuses, timings, non-secret IDs and report paths are recorded. No secret values, prompts, answers, patient names/complaints, raw Newman JSON, subscription IDs or resource IDs are stored.

Deploy provenance is now established from GitHub Actions: run `46428904385`, `conclusion=success`, created `2026-11-30T13:29:24Z`, branch `develop`, head `8dd0bab68853aea3680ed90d5be3b248d31bbd45` (`docs/audits/20261130/azure-develop-8dd0bab-deploy-run.txt:2-8`). The AKS image tag matches that head (`docs/audits/20261130/azure-develop-8dd0bab-security-stack.txt:3,27`).

No canonical script was modified by this verification. Temporary local copies were used to remove `curl -k`, to re-encode the chat script as UTF-8 and to work around the image's `unzip` variant; see Deviations below. PRs #278 and #279 landed on `develop` independently while these checks were running (mandatory `-PublicHost`, JDBC probe transfer and synthetic patient creation); neither removed `curl -k`.

## Gates executed

| Gate | Result | Evidence |
|---|---|---|
| Public contract smoke | 16/16 URLs returned HTTP 200 | `docs/audits/20261130/azure-develop-8dd0bab-smoke.txt:1-17` |
| Newman | requests 31 total / 0 failed, assertions 70 total / 0 failed, `PASS` | `docs/audits/20261130/azure-develop-8dd0bab-newman-summary.txt:3-5` |
| R-06 | 13/13 PASS; shared trace `7c2e9b41d8a64f30b5e7c1a9f2d6b845`, 42 spans, 2 services | `docs/audits/20261130/azure-develop-8dd0bab-r6.txt:3,7,16-17` |
| Chat five-run gate | 7/7 PASS, each probe 5/5 runs | `docs/audits/20261130/azure-develop-8dd0bab-chat.txt:2-10` |
| PostgreSQL row level | PASS: 24 patients, 3 outbox rows published for the verification patient, 6 rows carry the trace, 0 needing review | `docs/audits/20261130/azure-develop-8dd0bab-rowlevel.txt:8,16,18-22,24-30` |
| Security stack | 25/25 PASS, including 16/16 public URLs and image-tag match | `docs/audits/20261130/azure-develop-8dd0bab-security-stack.txt:21-31` |
| NetworkPolicy smoke | 7/7 PASS: 3 allowed cases and 4 denied cases | `docs/audits/20261130/azure-develop-8dd0bab-networkpolicy.txt:2-8` |
| PostgreSQL connections | `max_connections=50`, `superuser_reserved_connections=10`, 30 sessions / 20 client backends | `docs/audits/20261130/azure-develop-8dd0bab-connections.txt:4-9` |
| Flyway startup | INFO `FlywayExecutor`, `DbValidate` and `DbMigrate` lines only in the four service pods | `docs/audits/20261130/azure-develop-8dd0bab-flyway.txt:3-21` |
| Rollout state | both services 2/2 `READY`, `RESTARTS=0`, images carry `8dd0bab` | `docs/audits/20261130/azure-develop-8dd0bab-pods.txt:2-10` |

`PublicHost` was supplied with `https://`; the R-06 report records the normalized host (`docs/audits/20261130/azure-develop-8dd0bab-r6.txt:2`). The seven event warnings are transient startup/readiness probe failures from the rollout, with no `FailedScheduling`, `BackOff`, `FailedMount` or `Failed` events (`docs/audits/20261130/azure-develop-8dd0bab-pods.txt:11-12`). The application log error scan reported `none` for all four service pods (`docs/audits/20261130/azure-develop-8dd0bab-pods.txt:13-20`).

## Soak/peak

A 17-sample read-only series ran from `2026-11-30T14:09:27Z` to `14:40:11Z`: 4 soak samples, 6 peak samples with Newman running concurrently, and 7 recovery samples (`docs/audits/20261130/azure-develop-8dd0bab-soak-peak-summary.txt:1-5`). Every sample reported 4/4 ready pods, 0 restarts and 0 new bad events (`docs/audits/20261130/azure-develop-8dd0bab-soak-peak-summary.txt:6-8`). `max_connections=50`; sessions ranged 31-34 (avg 33.1) and client backends 21-24 (avg 23.1) (`docs/audits/20261130/azure-develop-8dd0bab-soak-peak-summary.txt:9-11`). The concurrent Newman run finished with 31 requests / 0 failed and 70 assertions / 0 failed, `PASS` (`docs/audits/20261130/azure-develop-8dd0bab-soak-peak-newman-summary.txt:3-5`). Per-sample values are in `docs/audits/20261130/azure-develop-8dd0bab-soak-peak-samples.txt:1-18`.

That soak/peak series did not include a rolling update; the authorized rollout sampling is recorded in the next section.

## Authorized rolling update, keyed routes and runtime spike

With explicit owner authorization, `kubectl rollout restart deployment/clinical-assistant-service` ran at `2026-11-30T15:35:03Z`. Seven `pg_stat_activity` samples covered the churn: `updatedReplicas` moved 1→2, `availableReplicas` stayed at or above 1, the old pods were replaced by `85cb5b86b7-*`, `new_bad_events=0`, sessions ranged 26-32 (avg 30.6) and client backends 16-22 (avg 20.6) (`docs/audits/20261130/azure-develop-8dd0bab-rolling-update-summary.txt:1-13`). The rollout completed successfully and all four service pods stayed `READY` with `RESTARTS=0` on the same `8dd0bab` image (`docs/audits/20261130/azure-develop-8dd0bab-post-rollout-pods.txt:1-6`).

Keyed routes using owner keys read from Kubernetes Secrets returned 200 on 4/4 read-only endpoints (`docs/audits/20261130/azure-develop-8dd0bab-keyed-routes.txt:1-7`). A runtime spike of 144 GETs (12 rounds x 12 concurrent) returned 200 on every request; round wall time was 106-790 ms (avg 260.9 ms), sessions moved 31→33 and backends 21→23 (`docs/audits/20261130/azure-develop-8dd0bab-runtime-spike.txt:1-10`).

## Deviations and caveats

- The first security-stack attempt returned 404 because a stale patient ID was supplied. The final run used the patient created by R-06 and passed (`docs/audits/20261130/azure-develop-8dd0bab-security-stack.txt:24,31`). Only the final report is committed.
- `scripts/verify-azure-r6.ps1:26,100`, `scripts/verify-azure-chat-five-runs.ps1:31,48` and `scripts/verify-azure-security-stack.ps1:37` still contain `curl -k` on `develop` after PRs #278 and #279. Temporary copies without `-k` were used here; no script was committed.
- `scripts/verify-azure-connections.ps1:87` used `unzip -Z1` during these runs, so a temporary compatible probe was used. PR #279 replaced it with `unzip -l` and moved the probe class to stdin; that fix is on `develop` but was not exercised by this verification.
- The R-06 run used the in-cluster Jaeger check already present at `8dd0bab`. PR #273 overlaps that check and remains open.
- Row-level evidence was collected with JDBC from an existing triage pod. The canonical `psql` path still times out because the `aks-egress` firewall rule no longer matches the recreated cluster egress.
- In the NetworkPolicy smoke, `A1` used `bash` `/dev/tcp` because the assistant image has no `nc`, and `D3` used `timeout 124` as the blocked signal. All seven cases passed (`docs/audits/20261130/azure-develop-8dd0bab-networkpolicy.txt:2-8`).
- The sampler was interrupted by the harness time limit after sample 15. Sample 16 was completed immediately afterwards from the same run, and the series was finalized without restarting it (`docs/audits/20261130/azure-develop-8dd0bab-soak-peak-summary.txt:2-5`).
- The authorized rolling update restarted only `clinical-assistant-service`; no image, manifest or Azure resource was changed, and the temporary JDBC artifacts were removed from the measurement pod (`docs/audits/20261130/azure-develop-8dd0bab-rolling-update-summary.txt:15`).
- OpenCode was not called: ADR-05 records that as an owner decision, and billing verification stays deferred to issue #241 (`docs/adr/ADR-05-assistant-llm-provider.md:197-198`).

## Still open

- Live OpenCode coverage and issue #241 (USD 0.00, no provider invoice/usage export, paid-model validation deferred). OpenCode was not called per the owner decision in `docs/adr/ADR-05-assistant-llm-provider.md:197-198`.
- Issues #250, #241 and #221 remain open, as do PRs #273 and #275. PRs #274, #277, #278 and #279 were merged into `develop` by the owner while this verification was in progress; this work merged nothing and `main` was not touched.
