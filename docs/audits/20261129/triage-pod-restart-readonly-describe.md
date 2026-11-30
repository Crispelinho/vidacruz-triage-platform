# triage-service pod restart: owner report and read-only `describe` cross-check (2026-11-29)

> Metadata-only: pod names, images, restart counts, exit codes, timestamps, probe/event reasons and configuration values. No Secret values, prompts, answers or patient data. No Azure mutation was performed; the cluster was read with a temporary read-only kubeconfig supplied by the owner.

## Owner-reported evidence (inside the cluster)

| Item | Value |
|---|---|
| Pod | `triage-service-769f5fb986-8jjm4`, image `triage-service:464c2e3…` |
| Container | `Restart Count: 1`; last state `Terminated`/`Error`, exit code `1`, started 18:04:04, finished 18:04:20 (Azure time, UTC-05:00); current state `Running`/`Ready True` from 18:04:21 |
| Last log before restart | WARN `Exception encountered during context initialization`; ERROR `Application run failed`; `BeanCreationException` on `flywayInitializer`; `Unable to obtain connection from database`; `FATAL: remaining connection slots are reserved for roles with the SUPERUSER attribute` |
| Server parameter | `az postgres flexible-server parameter show` reported `max_connections = 50` on Standard_B1ms (default) |
| Owner interpretation | Flyway could not open a connection during startup because the non-superuser slots were exhausted; transient, self-recovered, may recur. Not measured with `pg_stat_activity`, and per-replica pool usage was not measured at the time of the report |

## Read-only cross-check performed here

Tooling: `kubectl` from `C:\Users\HP\.azure-kubectl`, `kubelogin` from the same folder, Azure CLI found at `C:\Program Files\Microsoft SDKs\Azure\CLI2\wbin`, and the owner-supplied `C:\Users\HP\AppData\Local\Temp\vidacruz-readonly.kubeconfig`. Only `get`/`describe` calls against `namespace=vidacruz`; no kubeconfig was edited and no Azure resource was created, changed or deleted.

- The reported pod `triage-service-769f5fb986-8jjm4` **no longer exists** at the time of the check: it was replaced by a later rollout.
- Current `triage-service` pods, both `Running` with `Restart Count: 0`:
  - `triage-service-7f589b5bbf-hmcmx`, created 2026-11-29T23:37:17Z, started 23:37:23Z
  - `triage-service-7f589b5bbf-9fkjt`, created 2026-11-29T23:37:43Z, started 23:37:55Z
  - Image tag on both: `vidacruzl7rsr6.azurecr.io/triage-service:01b8cbce3be370f81654597a4437cf085f8435fa`; digest `sha256:90f01835f5f0c3fe0327dd51e5d4d929f38d50c38752a6b923c9c0df87e32326`
- `describe` on `triage-service-7f589b5bbf-hmcmx` shows liveness, readiness and startup HTTP probes configured, `Ready: True`, `Restart Count: 0`, and a transient `Unhealthy` event repeated 3 times: `Startup probe failed: Get "http://10.244.0.4:8081/actuator/health/liveness": dial tcp …: connect: connection refused`. This is the pre-listener startup window, not the Flyway connection error.
- Other transient `Warning` events in the namespace during the 23:04Z and 23:37Z rollouts: startup/readiness `connection refused` on both services and Jaeger, plus `FailedScheduling` with `0/1 nodes are available: 1 Insufficient memory` for the extra rolling-update pod. No warning event after 23:38:17Z was observed at the time of the check.

## Root cause addressed in code (already on `develop`)

Commit `9b66b1c` (`fix(db): cap connection pools to fit the shared PostgreSQL`), merged through PR #249 (`11e063f`), documents the same root cause the owner diagnosed: triage had an R2DBC pool of 10 per pod; clinical-assistant had 10 R2DBC plus Hikari's default 10 per pod; two pods each plus one extra pod during a rolling update exceeded the non-superuser budget. It changes:

- triage R2DBC `initial-size: 1`, `max-size: 5` (was 2 / 10)
- clinical-assistant R2DBC `initial-size: 1`, `max-size: 5` (explicit; was the default)
- clinical-assistant JDBC `HikariDataSource.setMaximumPoolSize(5)` (was the default 10), sized for the RAG thread cap of 4 plus one for Flyway

Deploy run [#17](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46324034190) (`databaseId=46324034190`) deployed `develop` at `01b8cbce3be370f81654597a4437cf085f8435fa` with every step `success`; the job started 2026-11-29T23:34:23Z and completed 23:38:16Z. The currently running pods carry that commit, so the pool caps are deployed.

## Still open

- `pg_stat_activity` was queried after this record: 31 of 50 slots were in use (23 application connections plus 8 background workers) in [the follow-up verification](azure-followup-readonly-verification.md). Peak usage during a rolling update is still unmeasured.
- The `triage-service` restart cause is corroborated by the owner's log/describe and the fix commit's message; no new Flyway failure or restart was observed in the ~34-minute baseline recorded in that follow-up, but a longer soak is still needed.
- The `FailedScheduling`/insufficient-memory events during rolling updates are recorded but not diagnosed.
- Public-route checks from outside the cluster, a shared trace, the R-06 rerun, the full runtime spike, live OpenCode coverage and the `environment: azure` protection gap remain open.
- Nothing here closes a gate or authorizes promotion; ADR-05 and ADR-11 remain `Proposed` and `main` is untouched.
