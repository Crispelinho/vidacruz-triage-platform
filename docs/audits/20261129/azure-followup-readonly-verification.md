# Azure follow-up verification: connections, node memory, public routes (2026-11-29)

> Metadata-only: counts, statuses, timings, timestamps, state names and route paths. No Secret values, key material, prompts, answers or patient data. No Azure resource was created, changed or deleted. Cluster reads used the owner-supplied temporary kubeconfig; one throwaway JDBC class and the PostgreSQL driver extracted from the running image were written to `/tmp` inside a pod and deleted immediately after the query.

## Scope and tooling

- Cluster reads: `kubectl get`/`describe`/`exec` in namespace `vidacruz` and node `describe`, with `kubectl`/`kubelogin` from `C:\Users\HP\.azure-kubectl` and Azure CLI already installed locally.
- Connection measurement: a compiled Java class run inside `triage-service-7f589b5bbf-hmcmx` using `SPRING_DATASOURCE_*` environment variables that the pod already has. The class printed only aggregate counts; credentials, URLs and exception messages were never printed. Both temporary files were removed from the pod.
- Public routes: `curl` from the local machine against the public HTTPS host, writing only the status code and total time to the record. No API key was used or read.

## 1. PostgreSQL connections (`pg_stat_activity`)

Measured from inside the cluster after deploy run #17 at `01b8cbc`, with the capped pools deployed.

| Sample | `max_connections` | Total rows | `state=active` | `state=idle` | `state=NULL` |
|---|---|---|---|---|---|
| First query | 50 | 31 | 1 | 22 | 8 |
| State breakdown query (includes the measurement session itself) | 50 | 32 | 1 | 23 | 8 |

Interpretation: the 8 `NULL` rows are PostgreSQL background workers, not application connections. Excluding those and the measurement session, roughly 23 application connections were open at the time, against 50 configured slots. A later check reported in PR #256 measured `superuser_reserved_connections = 10`, leaving 40 slots for non-superuser roles; the earlier `~45` figure in this record was an assumption, not a measurement. With the pool caps from commit `9b66b1c` (triage R2DBC 5; clinical R2DBC 5 + Hikari 5), three pods per service during a `maxSurge: 1` rollout can demand up to 45 connections, above that 40-slot budget, while two pods per service with `maxSurge: 0` demand about 30 and fit. This record still does **not** prove the peak during a rolling update, because the sample is a point-in-time reading, not a time series.

## 2. Node memory and the `FailedScheduling` events

Single node `aks-system-25149609-vmss000000`: capacity 4 CPU / 16379856Ki, allocatable 3860m / 12083152Ki, `MemoryPressure=False`, 28 non-terminated pods.

| Resource | Requests | Share of allocatable | Limits |
|---|---|---|---|
| CPU | 3077m | 79% | 13642m (353%, overcommitted) |
| Memory | 9826Mi | 83% | 21668128Ki (179%, overcommitted) |

Largest memory requests: two `istiod` replicas at 2Gi each, two `clinical-assistant-service` pods at 1Gi each, `kafka-0` at 1Gi, two `triage-service` pods at 512Mi each, `jaeger` at 256Mi, plus system and edge pods. About 1.7Gi of allocatable memory remained at the time of the check. During the 23:04Z and 23:37Z rollouts, the extra `maxSurge` pod for each deployment plus its Kafka topic init container pushed requests past allocatable memory, producing `FailedScheduling` with `0/1 nodes are available: 1 Insufficient memory`. The pods were rescheduled after the old ones terminated; no workload is currently Pending. This is a diagnosis of the scheduler events, not a fix: reducing Istio control-plane replicas, lowering service requests, serialising rollouts or adding node capacity are owner decisions and were not applied.

## 3. Public routes from outside the cluster

Base host withheld here; route paths and statuses only. All checks used HTTPS with no `X-API-Key` header.

| Route | Status | Time (s) | Expected |
|---|---|---|---|
| `/docs/triage/swagger-ui.html` | 302 | 0.352 | 302 to the UI |
| `/docs/triage/swagger-ui/index.html` | 200 | 0.360 | public docs |
| `/docs/triage/v3/api-docs` | 200 | 0.387 | public OpenAPI |
| `/docs/asistente/swagger-ui.html` | 302 | 0.388 | 302 to the UI |
| `/docs/asistente/swagger-ui/index.html` | 200 | 0.372 | public docs |
| `/docs/asistente/v3/api-docs` | 200 | 0.397 | public OpenAPI |
| `/ops/triage/health/readiness` | 200 | 0.379 | public health |
| `/ops/asistente/health/readiness` | 200 | 0.370 | public health |
| `/triage` | 401 | 0.411 | key required |
| `/asistente/consulta` | 401 | 0.352 | key required |

This closes the "public routes respond with the correct key" check only in its negative half: unauthenticated API calls are rejected with 401, while documentation and health routes are public. Positive calls with a valid key were **not** made because that would require reading a Secret value, which the evidence policy forbids.

## 4. Short soak baseline

All five application pods (`triage-service` ×2, `clinical-assistant-service` ×2, `jaeger` ×1) were `Running` with `Restart Count: 0` when checked at 2026-11-30T00:11:30Z, roughly 34 minutes after the 23:37Z rollout. The newest Kubernetes event in `vidacruz` was at 23:38:17Z; no Flyway failure or restart was recorded afterwards. This is a short observation window, not a completed soak; a longer window and a peak-connection series are still needed.

## Still open

- A longer soak and a sampled `pg_stat_activity` series through a rolling update.
- Positive public-route checks with a valid key, if the owner performs them and records status codes only.
- Shared Jaeger trace, R-06 functional rerun, full runtime spike and live OpenCode coverage. The `environment: azure` absence was resolved on 2026-11-30 ([verification](../20261130/azure-environment-protection-verification.md)); required reviewers and repository-level secret cleanup remain.
- Node-memory headroom decision; issue #241 remains open for deferred billing verification.
- Nothing here closes a gate or authorizes promotion. ADR-05 and ADR-11 remain `Proposed`; `main` is untouched.

## Update at 2026-11-30T13:38Z

This "Still open" list is the 2026-11-30T00:11Z snapshot. Later evidence closed the shared trace (PR #271: 1 trace / 7 spans / 2 services), the required-reviewer part of the environment gap, the deploy of the current `develop` tip (run `46428904385` at `8dd0bab`) and the temporary verification artifacts (only the 8 baseline NetworkPolicies remain; no `vidacruz-psql-verify` pod). The longer soak, sampled peak connections, positive keyed route checks, billing verification, repository-level secret copies and promotion remain open. See [requirements reconciliation](../20261130/requirements-reconciliation.md).
