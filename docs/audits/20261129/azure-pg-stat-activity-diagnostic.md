# Live PostgreSQL connection-count diagnostic procedure (2026-11-29)

> Metadata and procedure only. No credentials, no public IP addresses, no subscription or tenant identifiers, no prompts, answers or patient data. The owner runs the diagnostic from their own workstation; this document records how, not the values used.

## Purpose

Issue #251 asks whether the shared Azure PostgreSQL server is close to its non-superuser connection limit after the pool caps in PR #249 (`9b66b1c`). The worst-case configured demand from code is `3x5 + 3x10 = 45` during a `maxSurge: 1` rollout, against 40 usable slots (50 total minus the measured `superuser_reserved_connections = 10`). PR #256 later changed the rollout to `maxSurge: 0`, reducing that demand to about 30. No `pg_stat_activity` sample had been taken when this procedure was written. This document records the reproducible procedure for that sample, together with why the first attempt failed.

## Why the first attempt failed

- `infra/azure/main.bicep` sets `publicNetworkAccess: 'Enabled'` on the flexible server, but its only firewall rule (`aks-egress`) allows exactly the fixed outbound IP of the AKS cluster. No rule covers the owner's workstation.
- A `psql` connection attempt from the workstation to the server FQDN on port 5432 timed out at TCP level, before authentication. The command still contained literal placeholders for database and user, so no credential was used.
- There is no VPN or private endpoint in the Bicep tree. The failure is therefore an IP allow-list restriction, not a missing VPN and not a database authentication failure.

## Environment facts (non-secret)

| Item | Value |
|---|---|
| Resource group | `vidacruz-rg` |
| Flexible server | `vidacruz-l7rsr6-pg` |
| Server host | `vidacruz-l7rsr6-pg.postgres.database.azure.com`, port `5432` |
| Databases | `triage`, `assistant` |
| Administrator login name | `triage_admin` (name only; no password is recorded) |
| Azure CLI path | `C:\Program Files\Microsoft SDKs\Azure\CLI2\wbin\az.cmd` |

The workstation's public IP is supplied at run time through the `OWNER_DIAG_IP` environment variable. Its value is deliberately not stored here or in the repository.

## Procedure (CMD)

The operator sets `OWNER_DIAG_IP` in their own shell, then runs the following batch file. The password is entered interactively through `psql -W`; it is never written to a file, a command line or this document.

```bat
@echo off
set "AZ=C:\Program Files\Microsoft SDKs\Azure\CLI2\wbin\az.cmd"
set "RG=vidacruz-rg"
set "SERVER=vidacruz-l7rsr6-pg"
set "RULE=owner-temp-diagnostic"

if "%OWNER_DIAG_IP%"=="" (
  echo Defini OWNER_DIAG_IP con tu IP publica antes de ejecutar.
  exit /b 1
)

call "%AZ%" account show >nul 2>&1
if errorlevel 1 call "%AZ%" login

call "%AZ%" postgres flexible-server firewall-rule create -g %RG% -s %SERVER% -n %RULE% --start-ip-address %OWNER_DIAG_IP% --end-ip-address %OWNER_DIAG_IP% -o none

psql "host=vidacruz-l7rsr6-pg.postgres.database.azure.com port=5432 dbname=triage user=triage_admin sslmode=require" -W -c "SHOW max_connections;" -c "SELECT datname, usename, state, count(*) FROM pg_stat_activity WHERE datname IN ('triage','assistant') GROUP BY 1,2,3 ORDER BY 4 DESC;"

call "%AZ%" postgres flexible-server firewall-rule delete -g %RG% -s %SERVER% -n %RULE% --yes -o none
call "%AZ%" postgres flexible-server firewall-rule list -g %RG% -s %SERVER% -o table
```

The final `list` call must show only `aks-egress`. If the batch is aborted before the delete step, the operator must remove `owner-temp-diagnostic` manually:

```bat
call "%AZ%" postgres flexible-server firewall-rule delete -g vidacruz-rg -s vidacruz-l7rsr6-pg -n owner-temp-diagnostic --yes
```

## Scope of the temporary change

- A single firewall rule is added for the duration of the query, then removed. The Bicep template is not modified, so the rule is not persisted in infrastructure code.
- No Azure resource other than that firewall rule is created, changed or deleted. No repository secret or Kubernetes Secret value is read by this procedure.
- The database password is supplied by the owner directly to `psql`; it is not handled by the repository, CI or this document.

## Result

The owner executed the procedure from their workstation on 2026-11-29. Output, without credentials or IP addresses:

```
max_connections = 50

 datname  |   usename    | state  | count
-----------+--------------+--------+-------
 assistant | triage_admin | idle   |    10
 triage    | triage_admin | idle   |     5
 triage    | triage_admin | active |     1
```

Comparison with the expected limits:

- `max_connections = 50` matches the value reported earlier by `az postgres flexible-server parameter show`.
- 16 sessions were open across the two application databases at sample time, all under `triage_admin`: 10 idle assistant, 5 idle triage, 1 active triage.
- That sample is 24 slots below the 40-slot non-superuser budget. A separate read-only sample recorded in [`azure-followup-readonly-verification.md`](azure-followup-readonly-verification.md) counted roughly 23 application connections after excluding background workers, also within 40 slots.
- The 45-connection worst case computed in PR #249 would have exceeded the 40-slot budget. PR #256 changed the rollout to `maxSurge: 0`, lowering the configured demand to about 30.
- Limitation: these are point-in-time steady-state samples, not a time series. They do not capture peak usage during a rolling update or sessions in other databases, so they do not prove the ceiling was never approached.

The temporary firewall rule was removed after the query; the final rule list contained only `aks-egress`. With deploy run #17 and the four pods at `Restart Count: 0` on image `01b8cbc`, all three acceptance criteria in #251 were considered evidenced and the issue was closed `COMPLETED`. This acta was corrected afterwards to use the measured 40-slot budget instead of the earlier assumed 47 (issue #266). Nothing here closes ADR-05 or ADR-11, authorizes promotion to `release`/`main`, or changes the deployed configuration.

## Related evidence

- [triage pod restart: owner report and read-only describe](triage-pod-restart-readonly-describe.md) — the failure and the post-fix pod state.
- Issue #251 — traceability for the pool-cap fix.
- PR #249 / commit `9b66b1c` — the pool-cap code change.
- PR #256 — measured `superuser_reserved_connections = 10` and the `maxSurge: 0` rollout correction.
- PR #261 — correction of the same budget figure in another acta.
- Issue #266 — traceability for this correction.
- Deploy run [#17](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46324034190) — deploy of the capped configuration.
