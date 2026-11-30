# Azure Stage 5 verification for `8dd0bab` (2026-11-30)

## Scope and provenance

Read-only checks after the owner confirmed the deployment. Only counts, statuses, timings, non-secret IDs and report paths are recorded. No secret values, prompts, answers, patient names/complaints, raw Newman JSON, subscription IDs or resource IDs are stored.

Deploy provenance is now established from GitHub Actions: run `46428904385`, `conclusion=success`, created `2026-11-30T13:29:24Z`, branch `develop`, head `8dd0bab68853aea3680ed90d5be3b248d31bbd45` (`docs/audits/20261130/azure-develop-8dd0bab-deploy-run.txt:2-8`). The AKS image tag matches that head (`docs/audits/20261130/azure-develop-8dd0bab-security-stack.txt:3,27`).

The canonical scripts were not modified. Temporary local copies were used to remove `curl -k`, to re-encode the chat script as UTF-8 and to work around the image's `unzip` variant; see Deviations below.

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

No rolling update was triggered. Sampling `pg_stat_activity` through a rolling update therefore remains open and would require explicit authorization because it mutates pods.

## Deviations and caveats

- The first security-stack attempt returned 404 because a stale patient ID was supplied. The final run used the patient created by R-06 and passed (`docs/audits/20261130/azure-develop-8dd0bab-security-stack.txt:24,31`). Only the final report is committed.
- `scripts/verify-azure-r6.ps1:25,99`, `scripts/verify-azure-chat-five-runs.ps1:30,47` and `scripts/verify-azure-security-stack.ps1:36` still contain `curl -k` in the canonical tree. Temporary copies without `-k` were used here; no script was committed.
- `scripts/verify-azure-connections.ps1:87` still uses `unzip -Z1`; a temporary compatible probe was used instead.
- The R-06 run used the in-cluster Jaeger check already present at `8dd0bab`. PR #273 overlaps that check and remains open.
- Row-level evidence was collected with JDBC from an existing triage pod. The canonical `psql` path still times out because the `aks-egress` firewall rule no longer matches the recreated cluster egress.
- In the NetworkPolicy smoke, `A1` used `bash` `/dev/tcp` because the assistant image has no `nc`, and `D3` used `timeout 124` as the blocked signal. All seven cases passed (`docs/audits/20261130/azure-develop-8dd0bab-networkpolicy.txt:2-8`).
- The sampler was interrupted by the harness time limit after sample 15. Sample 16 was completed immediately afterwards from the same run, and the series was finalized without restarting it (`docs/audits/20261130/azure-develop-8dd0bab-soak-peak-summary.txt:2-5`).

## Still open

- Sampled `pg_stat_activity` **through a rolling update**: the longer soak/peak series is now closed (`docs/audits/20261130/azure-develop-8dd0bab-soak-peak-summary.txt:1-5`), but the rolling-update variant from `docs/audits/20261129/azure-followup-readonly-verification.md:58` still needs explicit authorization.
- Keyed routes, full runtime spike, OpenCode coverage and issue #241 (USD 0.00, no provider invoice/usage export, paid-model validation deferred).
- Issues #250 and #221 remain open. PRs #273, #274, #275 and #277 remain open; no merge was made into `develop` and `main` was not touched.
