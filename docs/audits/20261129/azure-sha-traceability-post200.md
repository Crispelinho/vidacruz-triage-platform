# Post-#200 Azure SHA traceability

This acta records which Azure SHA was actually deployed, which CI runs exist for later code states, and what must **not** be claimed. It follows PR #200 (`docs(audit): Azure e57f6fe deploy verification`) and closes the traceability gap tracked in issue #231. It does not claim a new deployment, new reviewer-key materialisation, or independent service CI for the deployed SHA.

## Quick path

1. Read **Record** for the deployed SHA and the runs that exist.
2. Read **Limitations** before quoting any "green CI" statement in an audit.
3. Copy only the sanitised statements into ADR-05/ADR-11 notes; keep both ADRs `Proposed`.

## Record

| Item | Sanitised evidence |
|---|---|
| Deployed SHA | `e57f6fec0e439f76a4456ce183cb9177ff11baad` (`e57f6fe`) |
| Deploy run | `46163138392` — `workflow_dispatch`, branch `develop`, environment `azure`, `success`, created `2026-11-28T16:03:58Z` |
| Later verified `develop` HEAD | `373a4356bf898a956c0b7b0ec3fce5a104c70f3c` |
| Service CI for that later HEAD | `triage-service` run `46299020830` and `clinical-assistant-service` run `46299020821`, both `success`, created `2026-11-29T19:06:43Z` |
| Current `develop` HEAD at issue creation | `ddac4cae4405fa4d3d75625266650edbb8772151`; no service-workflow runs for this SHA at that time |
| Reviewer-key wiring | `.github/workflows/deploy.yml:47-55` maps the optional GitHub environment secrets into `deploy.ps1`; issue #205 confirmed the secret **names** exist |
| Reviewer keys in Kubernetes | Last Azure report records `configured=False` for both keys, names only: `docs/audits/20261128/azure-develop-e57f6fe-security-stack.txt:28-29` |
| Budget `LOW` alert | Cost budget USD 5.00, 50 % notification at USD 2.50, evaluated spend USD 2.89 (57.8 %), generated `2026-11-28T23:13:00Z`. No contact address, tenant ID or subscription ID is reproduced. |
| Documented budget | Separate `vidacruz-azure-for-students` USD 100/year budget with 50 %/80 % alerts: `CHANGELOG.md:92` and `docs/audits/20261128/azure-budget-alert-export.json:3,16-35` |
| ADR status | ADR-05 and ADR-11 remain `Proposed`: `docs/adr/README.md:23,28` |

## Limitations

- **No independent service CI for the deployed SHA.** There is no `triage-service` or `clinical-assistant-service` run with `head_sha=e57f6fec0e439f76a4456ce183cb9177ff11baad`. The only GitHub run for that SHA is the deploy itself. The `373a435` runs are evidence for a later code state, not for `e57f6fe`.
- **No reviewer-key materialisation evidence.** The environment secrets exist and the deploy wiring is present, but the last report says `configured=False`; the 403 path was untested when false.
- **No live Azure verification.** The resource group was retired for cost control and the Azure CLI is not available locally, so no new spend, runtime or CNI-enforcement claim can be made here.
- **Budget `LOW` proves 50 % only.** It is not the documented USD 100/year budget and says nothing about the 80 % threshold. `docs/operations/despliegue-azure-y-pruebas.md:296` still has the budget-alert checkbox unchecked; treat that as a documentation inconsistency to reconcile, not as proof that alerts are absent.
- **No credential exposure.** No key values, credentials, subscription IDs, tenant IDs, contact addresses, private runbook paths or raw Newman JSON belong in this acta.

## Checklist

- [x] Deployed SHA and deploy run identified.
- [x] Available service runs identified and attributed to their own SHA.
- [x] Missing CI for the deployed SHA stated as a limitation.
- [x] Reviewer-key `configured=false` behaviour recorded without values.
- [x] `LOW` 50 % alert recorded as separate from the USD 100 budget; 80 % still untested.
- [x] ADR-05/ADR-11 left `Proposed`.

## Next step

Link this document from the ADR-11 evidence index when the external gates are revisited. Keep #221 (Spring 7 before the `2026-12-31` Trivy exception expiry), #206 (Jaeger in AKS) and #207 (CNI NetworkPolicy enforcement) open until their own evidence exists.
