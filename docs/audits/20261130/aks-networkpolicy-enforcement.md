# AKS NetworkPolicy enforcement with Cilium (issues #207 and #234, 2026-11-30)

The cluster enforces the default-deny NetworkPolicies of `infra/k8s/network-policies.yaml`. This record checks the acceptance criteria of #207 and #234 against the live AKS cluster that runs `develop` `52b9a6f`.

## Acceptance criteria

| Criterion | Issue | Result | Evidence |
|---|---|---|---|
| Bicep sets the policy engine | #207, #234 | **Met** | `infra/azure/main.bicep:155-161`: `networkPlugin: 'azure'`, `networkPluginMode: 'overlay'`, `networkDataplane: 'cilium'`, `networkPolicy: 'cilium'` (PR #227, `94b3693`) |
| `az bicep build` passes | #207, #234 | **Met** | Exit 0 on `develop` `c38e15a` |
| The cluster reports policy enforcement enabled | #207 | **Met** | `az aks list`: `vidacruz-aks` with dataplane `cilium`, policy `cilium`, mode `overlay`. Pods `cilium` and `cilium-operator` are running in `kube-system` |
| The policies are reconciled in the namespace | #207 | **Met** | 8 NetworkPolicy objects in `vidacruz`: `default-deny-all`, `allow-dns-egress`, `triage-service`, `clinical-assistant-service`, `kafka`, `kafka-topic-init`, `redis`, `jaeger` |
| Smoke test with an allowed and a denied flow confirms enforcement | #234 | **Met** | See the next section |
| The security gate stays green | #207 | **Met** | `verify-azure-security-stack.ps1` on `52b9a6f`: **25/25 PASS** ([report](azure-develop-52b9a6f-security-stack.txt)) |
| R-06 stays green | #207 | **Met** | 13/13 on `52b9a6f` with the corrected Jaeger check ([R-06](azure-develop-52b9a6f-verification.md)). Cross-service flows (HTTP, outbox to Kafka, assistant consumer, Redis projection, OTLP to Jaeger) all work under default-deny |
| Reimage risk and Azure CNI behaviour documented before applying | #234 | **Not applicable as an in-place change** | The cluster was not switched in place. The resource group was deleted on 2026-11-28 and the environment was recreated from Bicep after #227 was merged, so the cluster was created with Cilium and no node was reimaged by a dataplane switch. A future in-place switch on another cluster would still need the maintenance window that PR #227 describes |

## Smoke test (2026-11-30, 11:52Z)

The test only made connection attempts with `kubectl exec` in pods that already existed. Nothing was created or changed in the cluster. Each attempt had a 5 s limit. A blocked flow shows as a timeout (Cilium drops the packets), not as a refused connection.

| # | From → to | Policy says | Result |
|---|---|---|---|
| A1 | assistant → `redis:6379` | allowed (assistant egress to Redis; Redis ingress from the assistant only) | **Connected** |
| A2 | triage → `kafka:9092` | allowed | **Connected** |
| A3 | redis → DNS (`triage-service.vidacruz.svc.cluster.local`) | allowed by `allow-dns-egress` | **Resolved** (`10.0.205.225`) |
| D1 | triage → `redis:6379` | denied (Redis ingress admits only the assistant) | **Blocked** (timeout) |
| D2 | redis → `triage-service:8081`, also tried by ClusterIP `10.0.205.225:8081` | denied (Redis has no egress rule besides DNS) | **Blocked** (timeout, both ways) |
| D3 | assistant → `triage-service:8081` | denied (no synchronous call between the services, ADR-01) | **Blocked** (timeout) |
| D4 | kafka → `redis:6379` | denied | **Blocked** (timeout) |

Note on A3: the first attempt used busybox `nslookup triage-service`. It exits non-zero, because two of the resolver search domains answer NXDOMAIN, even though the name does resolve. With the fully qualified name it exits 0. D2 was then repeated against the ClusterIP, so its block cannot come from DNS.

## Not covered

- Only TCP flows between workloads in `vidacruz` were probed. Egress to the external LLM providers on 443 and to PostgreSQL on 5432 was exercised indirectly by R-06 (RAG 5/5 and row-level checks). It was not probed separately.
- Ingress from `vidacruz-edge` (the gateway) is exercised by every public request in R-06 and the security gate. It was not probed in isolation.
