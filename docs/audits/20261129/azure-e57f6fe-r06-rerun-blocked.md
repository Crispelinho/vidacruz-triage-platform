# Azure R-06 rerun on e57f6fe: attempt blocked, prior run passed

Record date: 2026-11-29. The blocked attempt was made on 2026-11-28, after the Azure resources had been deleted.
Status of the rerun attempt: **BLOCKED. 0 of 13 checks executed in this attempt.**

## Existing evidence for e57f6fe (corrects an earlier draft of this record)

- An earlier R-06 run against the public endpoint on commit `e57f6fe` passed **13/13** on 2026-11-28 at 12:00 -05:00.
- Evidence: `docs/audits/20261128/azure-develop-e57f6fe-r6.txt` on `origin/develop`. It records `TOTAL=13 PASS=13 FAIL=0`.
- `e57f6fe` is an ancestor of `origin/develop` (verified with `git merge-base --is-ancestor`).
- An earlier draft of this record said no evidence existed for `e57f6fe` and that the last full verification was `206ede7`. Both statements were wrong.

## Target commit of the blocked attempt

- `develop` head and this worktree at the time of the attempt: `e57f6fec0e439f76a4456ce183cb9177ff11baad`.
- Azure does not expose a commit or version on its public endpoints. `/ops/*/info` and `/ops/*/actuator/info` return 404. The commit therefore cannot be confirmed on the running service from the public endpoints alone.

## Why the rerun attempt did not execute the checks

1. **API keys.** `scripts/verify-azure-r6.ps1` reads `TRIAGE_API_KEY` and `ASSISTANT_API_KEY` from AKS secrets via `kubectl`. The brief requires the keys as environment variables in the session. In the session where the attempt ran, none were visible (checked by name only).
2. **Azure access.** `az login` worked, but the account did not see the resource group or the cluster:
   - `az group list` in subscription `99d92ffc-…` returned only `NetworkWatcherRG`.
   - `az group show -n vidacruz-rg` returned `ResourceGroupNotFound`.
   - `az aks list` returned no clusters.
3. **Public endpoint.** `vidacruz-l7rsr6.northcentralus.cloudapp.azure.com` did not resolve (`curl` exit code 6, no HTTP response). The resources had been deleted after the 2026-11-28 12:00 run.

## Checks not executed in the blocked attempt

| Check | Result in blocked attempt | Result in prior run (e57f6fe, 2026-11-28 12:00) |
| --- | --- | --- |
| Health triage via /ops | NOT RUN | PASS (200) |
| Health assistant via /ops | NOT RUN | PASS (200) |
| Critical registration with traceparent | NOT RUN | PASS (201) |
| RF-03 SLA escalation | NOT RUN | PASS |
| RF-06 SSE snapshot/heartbeat | NOT RUN | PASS |
| RF-06 SSE live alert + resolved | NOT RUN | PASS |
| RF-06 acknowledgement 200/400/409 | NOT RUN | PASS (400, 200, 409) |
| RF-06 transition to EN_CONSULTA | NOT RUN | PASS (200) |
| RF-04 five RAG calls (real provider) | NOT RUN | PASS (5/5) |
| Kafka traceparent (`triaje.eventos`) | NOT RUN | PASS |
| Jaeger in Azure (expected absent) | NOT RUN | PASS |

## Limitations

- The blocked attempt produced no live evidence. The only live evidence for `e57f6fe` is the 2026-11-28 run cited above.
- Azure resources were deleted after that run, so `e57f6fe` cannot be re-verified on the current environment without a redeploy.
- No deployment or Azure state change was made in the blocked attempt. All calls were read-only.
- Three values pasted into the chat during the attempt are treated as compromised and need rotation. Their values are not recorded here.

## Next steps (user decisions)

1. Confirm which commit is the release candidate. `origin/develop` is now at `c38e15a`; `main` is at `38d9d77`.
2. If the rerun must reflect the current state, redeploy from the `develop` head at launch time, under `docs/operations/despliegue-azure-y-pruebas.md`.
3. Run R-06 in a session that has `TRIAGE_API_KEY` and `ASSISTANT_API_KEY` as environment variables, then fill `docs/operations/adr11-r06-rerun-evidence-template.md`.
