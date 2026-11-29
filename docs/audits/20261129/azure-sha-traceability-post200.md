# Post-#200 Azure SHA traceability

This acta records which Azure SHA was actually deployed, which CI runs exist for later code states, and what must **not** be claimed. It follows PR #200 (`docs(audit): Azure e57f6fe deploy verification`) and closes the traceability gap tracked in issue #231. It does not claim a new deployment, new reviewer-key materialisation, or independent service CI for the deployed SHA.

## Quick path

1. Read **Record** for the deployed SHA and the runs that exist.
2. Read **Cost Management confirmation** before quoting any spend figure; the portal graph and the query differ by one cent and by one day.
3. Read **Limitations** before quoting any "green CI" statement in an audit.
4. Copy only the sanitised statements into ADR-05/ADR-11 notes; keep both ADRs `Proposed`.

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
| Confirmed November spend | Read-only Cost Management query: `TOTAL=4.01` for `20261101`-`20261129`, attributed by resource type; see **Cost Management confirmation** |
| ADR status | ADR-05 and ADR-11 remain `Proposed`: `docs/adr/README.md:23,28` |

## Cost Management confirmation (November 2026)

A read-only Cost Management Query API call (`2026-06-01`, `type=Usage`, `timeframe=Custom`, `2026-11-01T00:00:00+00:00` to `2026-11-29T23:59:59+00:00`, daily granularity, grouped by `ResourceType` and `ResourceGroup`, summed `PreTaxCost`) returned the following sanitised rows. Resource-group names are already public in `docs/operations/despliegue-azure-y-pruebas.md:9,15,65`; no subscription ID, tenant ID, contact address, full resource ID, credential or raw export is reproduced.

| UsageDate | ResourceType | ResourceGroup | PreTaxCost (USD) |
|---|---|---|---:|
| 20261127 | microsoft.compute/disks | mc_vidacruz-rg_vidacruz-aks_northcentralus | 0.01 |
| 20261127 | microsoft.compute/virtualmachinescalesets | mc_vidacruz-rg_vidacruz-aks_northcentralus | 0.56 |
| 20261127 | microsoft.containerregistry/registries | vidacruz-rg | 0.03 |
| 20261127 | microsoft.dbforpostgresql/flexibleservers | vidacruz-rg | 0.00 |
| 20261127 | microsoft.network/loadbalancers | mc_vidacruz-rg_vidacruz-aks_northcentralus | 0.00 |
| 20261127 | microsoft.network/publicipaddresses | vidacruz-rg | 0.04 |
| 20261128 | microsoft.compute/disks | mc_vidacruz-rg_vidacruz-aks_northcentralus | 0.08 |
| 20261128 | microsoft.compute/virtualmachinescalesets | mc_vidacruz-rg_vidacruz-aks_northcentralus | 2.94 |
| 20261128 | microsoft.containerregistry/registries | vidacruz-rg | 0.14 |
| 20261128 | microsoft.dbforpostgresql/flexibleservers | vidacruz-rg | 0.00 |
| 20261128 | microsoft.network/loadbalancers | mc_vidacruz-rg_vidacruz-aks_northcentralus | 0.00 |
| 20261128 | microsoft.network/publicipaddresses | vidacruz-rg | 0.21 |

The same query printed `TOTAL=4.01` and `AFTER_27NOV=6 rows`. Grouped by resource type: VMSS 3.50, managed disks 0.09, container registry 0.17, public IP 0.25, PostgreSQL flexible 0.00, load balancer 0.00.

- The graph's USD 4.00 and the query's USD 4.01 differ by one cent. The query rounded each row before summing, so neither figure should be quoted as exact to the cent.
- The earlier SKU-based attribution is confirmed at resource-type level: the AKS node SKU at `infra/azure/main.bicep:15,20,148` maps to `microsoft.compute/virtualmachinescalesets`, and ACR `Basic` at `infra/azure/main.bicep:54-59` maps to `microsoft.containerregistry/registries`. The graph's "Virtual Machines Basv2 Series" line must not be equated with VMSS alone: managed disks are billed separately.
- **The charges did not flatten on 27 November in Cost Management.** Six rows are dated `20261128` and total USD 3.37, against USD 0.64 on `20261127`; no `20261129` rows appeared in the query window. This may be billing lag after the retirement recorded at `docs/operations/despliegue-azure-y-pruebas.md:9,298`, or usage that continued into 28 November. The data cannot distinguish the two, so neither explanation is claimed.
- The `LOW` alert evaluated USD 2.89 at `2026-11-28T23:13:00Z`, below the USD 3.37 attributed to the whole of 28 November. That is compatible with an intra-day evaluation or billing lag; it is not proof of a second alert or of the 80 % threshold.
- The unlabelled magenta line and the partially legible "…10,00" figure in the portal screenshot are **not** interpreted or recorded.
- This is historical cost evidence only. It does not prove current spend is zero, does not close ADR-11, and does not satisfy the Jaeger, CNI-enforcement, secret-hygiene, 80 %-alert or USD 100/year-budget gates.

## Limitations

- **No independent service CI for the deployed SHA.** There is no `triage-service` or `clinical-assistant-service` run with `head_sha=e57f6fec0e439f76a4456ce183cb9177ff11baad`. The only GitHub run for that SHA is the deploy itself. The `373a435` runs are evidence for a later code state, not for `e57f6fe`.
- **No reviewer-key materialisation evidence.** The environment secrets exist and the deploy wiring is present, but the last report says `configured=False`; the 403 path was untested when false.
- **No live Azure verification.** The resource group was retired for cost control and the Azure CLI is not available locally. The read-only cost query confirms historical charges only; no live-state, current-spend, runtime or CNI-enforcement claim can be made here.
- **Budget `LOW` proves 50 % only.** It is not the documented USD 100/year budget and says nothing about the 80 % threshold. `docs/operations/despliegue-azure-y-pruebas.md:296` still has the budget-alert checkbox unchecked; treat that as a documentation inconsistency to reconcile, not as proof that alerts are absent. The USD 3.37 dated 28 November is above the alert's evaluated USD 2.89; see **Cost Management confirmation**.
- **No credential exposure.** No key values, credentials, subscription IDs, tenant IDs, contact addresses, full resource IDs, raw cost exports, private runbook paths or raw Newman JSON belong in this acta.

## Checklist

- [x] Deployed SHA and deploy run identified.
- [x] Available service runs identified and attributed to their own SHA.
- [x] Missing CI for the deployed SHA stated as a limitation.
- [x] Reviewer-key `configured=false` behaviour recorded without values.
- [x] `LOW` 50 % alert recorded as separate from the USD 100 budget; 80 % still untested.
- [x] November spend confirmed by read-only Cost Management query and attributed by resource type.
- [x] 28 November charges recorded as a discrepancy with the "flat since 27 November" reading; billing lag not assumed.
- [x] Unlabelled chart elements excluded.
- [x] ADR-05/ADR-11 left `Proposed`.

## Next step

Link this document from the ADR-11 evidence index when the external gates are revisited. Keep #221 (Spring 7 before the `2026-12-31` Trivy exception expiry), #206 (Jaeger in AKS) and #207 (CNI NetworkPolicy enforcement) open until their own evidence exists. Keep cost containment: do not restore Azure to resolve the 28 November charges.
