# Requirements reconciliation (2026-11-30, metadata only)

## Scope and provenance

This record merges the owner's status list with the repository and read-only verification performed at 2026-11-30T13:29Z–13:38Z. Only counts, statuses, codes, IDs, names and timestamps are recorded: no secret values, prompts, answers, traces, patient identifiers or patient data. Nothing was created, changed or deleted in Azure, GitHub or Kubernetes. A local kubeconfig copy was used because the previously supplied file points to the retired cluster endpoint `vidacruz-aks-dt1xu2te`; the current endpoint `vidacruz-aks-wgw787gx` resolves and was reachable with `kubectl` in read-only mode.

**Single maintainer:** `GET /collaborators` lists only `Crispelinho` (admin). GitHub does not allow an author to approve their own PR, so `required_approving_review_count=0` in rulesets `28391506` (`main`, `release/**`) and `28392039` (`develop`) is intentional, not a gap. The `azure` environment has one required reviewer (`Crispelinho`) with `prevent_self_review=false`, which is the only workable setting with one maintainer.

## Closed since the previous status summary

| Item | Evidence | Status |
|---|---|---|
| PR #260 / issue #258 | PR #260 merged 2026-11-30T09:20:38Z; issue #258 closed | Closed |
| Cilium NetworkPolicy enforcement, issue #234 | PR #272: 3 allowed flows connected, 4 denied flows blocked; issue #234 closed | Closed |
| Temporary verification artifacts | `kubectl get networkpolicies -A` shows only the 8 baseline policies in `vidacruz` plus `konnectivity-agent` in `kube-system`; no `vidacruz-psql-verify` pod exists at 13:37Z | Verified read-only from this session; the earlier DNS failure applied to the stale kubeconfig only |
| 16-URL smoke and security stack on `52b9a6f` | 16/16 PASS (`azure-develop-52b9a6f-security-stack.txt`), 25/25 PASS | Closed for `52b9a6f` |
| Jaeger/R-06 on `52b9a6f` | 13/13 PASS with the corrected in-cluster Jaeger check; shared trace recorded in PR #271 as 1 trace / 7 spans / 2 services | Closed for `52b9a6f` |
| Deploy provenance of `52b9a6f` | run `46406069004`, success 2026-11-30T11:10:22Z, image tag matches the commit | Closed |
| Deploy of the current `develop` tip | run `46428904385` at `8dd0bab`, success 2026-11-30T13:33:31Z; both deployments now carry image tag `8dd0bab`; both rollouts succeeded; no `FailedScheduling`; Flyway success line on each pod and 0 error lines | Closed for deployment/gate-baseline only |
| Required reviewers on `azure` | `protection_rules` now include `required_reviewers` for `Crispelinho` with `prevent_self_review=false`; deployment branch policies are `develop` and `main` | Closed; the earlier `reviewers: null` snapshot is historical |

## Post-deploy sample on the current tip

`scripts/verify-azure-connections.ps1` (local `unzip` compatibility copy) sampled an existing `triage-service` pod at 2026-11-30T13:37:54Z with no Kubernetes object created or deleted:

| Setting / count | Value |
|---|---|
| `max_connections` | 50 |
| `superuser_reserved_connections` | 10 |
| `total_sessions` | 29 |
| `client_backends` | 19 |
| `active` | 1 |
| `idle` | 20 |

Public status codes without a key were unchanged: Swagger UI 302, `api-docs` 200, both `/ops/*/health` 200, both APIs 401. This is one sample, not a peak series or a soak.

## Still open

1. **Soak and peak series:** sampled `pg_stat_activity` maximum and a longer soak, including a rollout window, on `8dd0bab`. The 29/50 sample above and the earlier 33/50 sample do not close this.
2. **Positive keyed routes:** HTTP 200 checks with a valid API key must be performed by the owner; only status codes may be recorded. The actas intentionally contain no secret values, so only 302/200/401/404 exist today.
3. **Row-level evidence for the current code:** the sanitized report with `EN_CONSULTA`, 3 ordered transitions, `CRITICO` alert resolved, 3 outbox rows published and 0 failed rows is from `01b8cbc`. No committed acta exists for `52b9a6f` or `8dd0bab`.
4. **Secret hygiene:** seven repository-level secret copies remain by design until after the `develop` → `main` release; the ADR-11 gate stays unchecked. The reviewer part is closed; the copies are not.
5. **ADR-05:** full runtime spike, live OpenCode coverage and billing verification (issue #241, still OPEN). pgvector saturation has local evidence only, not in Azure.
6. **ADR-11 / promotion:** ADR-05 and ADR-11 remain `Proposed`. No `release/vX.Y.Z` branch, no tag, `origin/main` remains `38d9d77`. Required: release branch from `develop`, changelog, PR to `main`, tag and back-merge per `docs/operations/release-policy.md`.
7. **Open PR:** #273 (`test(azure): expect Jaeger inside the cluster in the R-06 check`) is still open on `develop`.
8. **Branch protection hardening:** both rulesets have 0 required approvals and an empty required-status-check list. Adding checks awaits a decision on workflows for docs-only PRs; adding approvals awaits a second maintainer with write access.

## Status impact

No gate is closed by this reconciliation and no promotion is authorized. The stale statements in ADR-05, ADR-11, `azure-deploy-52b9a6f-verification.md`, `azure-followup-readonly-verification.md` and the ADR-11 evidence template are corrected separately in this same change; the ADR statuses remain `Proposed`.
