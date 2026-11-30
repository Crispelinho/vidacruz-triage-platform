# Azure post-deploy verification for `52b9a6f` (2026-11-30)

## Scope and provenance

Read-only verification after the owner announced a deployment start. Only counts, statuses, timings, IDs and paths are recorded: no secret values, prompts, answers, traces, patient identifiers or patient data. No Azure resource was created, changed or deleted; no Kubernetes object was created, changed or deleted. A local kubeconfig file was written in `%TEMP%` because the previously supplied read-only kubeconfig pointed at the retired cluster endpoint.

The AKS cluster was recreated: `az aks list` reports `vidacruz-aks` in `vidacruz-rg` with `provisioningState=Succeeded` and FQDN `vidacruz-aks-wgw787gx.hcp.northcentralus.azmk8s.io`. The old endpoint `vidacruz-aks-dt1xu2te` no longer resolves.

**Deploy provenance:** [deploy run 46406069004](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46406069004) started at 2026-11-30T11:05:51Z on `52b9a6f` and completed `success` at 11:10:22Z. Both deployments carry the matching ACR image tag `52b9a6fd2965b9b06c16fb7c64d9348b69a3f670`. Earlier checks during this verification ran before the workflow became visible; the rollout below started shortly after the run completed.

## Rollout result

`kubectl rollout status` reported `deployment "triage-service" successfully rolled out` and `deployment "clinical-assistant-service" successfully rolled out`. At 2026-11-30T11:12Z:

| Workload | Ready | Up-to-date | Available | Restarts |
|---|---|---|---|---|
| `triage-service` | 2/2 | 2 | 2 | 0 |
| `clinical-assistant-service` | 2/2 | 2 | 2 | 0 |
| `jaeger` | 1/1 | 1 | 1 | 0 |
| `kafka-0`, `redis-0` | 1/1 | — | 1 | 0 |

`kafka-topic-init` finished `Completed`. No `FailedScheduling` event was present. The only warnings were transient startup/readiness probe failures while the pods were booting (`connection refused` on Kafka, Jaeger and the two Spring Boot liveness endpoints); all pods subsequently reached `Running` with `Restart Count: 0`.

## Flyway startup

Both `triage-service` pods logged successful Flyway work at `2026-11-30T11:10:14Z`–`11:10:15Z`:

- one pod applied 6 migrations to an empty `public` schema, ending at `v6`;
- the other validated 6 migrations and reported `Schema "public" is up to date`.

No `SQLException`, `Too many clients` or connection error was found in the scanned logs. Init containers were `wait-for-kafka-topic` only, with no error output.

## PostgreSQL connections (metadata only)

`scripts/verify-azure-connections.ps1` was executed against an existing running pod with a local compatibility copy for the image's `unzip` (the repo script uses `unzip -Z1`, which this image does not support). Sample at `2026-11-30T11:15:25Z`:

| Setting / count | Value |
|---|---|
| `max_connections` | 50 |
| `superuser_reserved_connections` | 10 |
| `total_sessions` | 33 |
| `client_backends` | 23 |
| `active` | 1 |
| `idle` | 23 |

The measurement session is included in the counts; background workers report state `NULL`. The temporary JDBC class and driver were removed from the pod `/tmp` (`CLEAN`) and the local temporary directory was deleted.

## Public routes (status codes only, no key)

| Path | Status |
|---|---|
| `/docs/triage/swagger-ui.html`, `/docs/asistente/swagger-ui.html` | 302 |
| `/docs/triage/v3/api-docs`, `/docs/asistente/v3/api-docs` | 200 |
| `/ops/triage/health`, `/ops/asistente/health` | 200 |
| `/triage`, `/asistente/consulta` | 401 |
| `/docs/triage`, `/docs/asistente` (no HTTPRoute for the bare prefix) | 404 |

Positive checks with a valid key were **not** made, because that would require reading a Secret value.

## Status impact

- This is post-deploy evidence for `52b9a6f`, not promotion. `origin/main` remains `38d9d77`; ADR-05 and ADR-11 stay `Proposed`.
- Closed elsewhere: deploy-run provenance (run `46406069004`) and the shared Azure trace (PR #271: 1 trace / 7 spans / 2 services).
- Still open: a longer soak and a sampled peak-connection series through a rollout, positive keyed route checks if the owner performs them, the full runtime spike, live OpenCode coverage and billing verification in issue #241.
- No gate is closed by this record and no release branch is authorized yet. The consolidated status, including the later deploy of `8dd0bab`, is in [requirements reconciliation](requirements-reconciliation.md).
