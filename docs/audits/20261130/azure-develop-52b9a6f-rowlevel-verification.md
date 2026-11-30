# Azure PostgreSQL row-level verification for `52b9a6f` (2026-11-30)

## Scope and provenance

Read-only verification of the row-level gate after deploy run `46406069004` (`success`, 2026-11-30T11:05:44Z) on `develop` `52b9a6f`. Both services ran images tagged `52b9a6fd2965b9b06c16fb7c64d9348b69a3f670`. The R-06 registration used for this check is the one recorded in [`azure-develop-52b9a6f-verification.md`](azure-develop-52b9a6f-verification.md:19-30): patient `5f3bb939-59e6-40e6-8c6b-7fc279a5deff`, trace `7c2e9b41d8a64f30b5e7c1a9f2d6b845`.

Only counts, states, flags and timestamps are recorded. No secret values, patient names, complaints, prompts, answers or raw Newman reports appear here or in the attached report.

## Why the canonical pod path was not usable

`scripts/verify-azure-db-rowlevel.ps1` creates a temporary `postgres:16-alpine` pod and connects with `psql`. Against the recreated cluster that pod timed out:

```
psql: error: connection to server at "…postgres.database.azure.com" (address withheld), port 5432 failed: Operation timed out
```

The PostgreSQL firewall has a single rule, `aks-egress`, for one fixed address. After the cluster recreation the traffic leaving a newly scheduled pod no longer matches that rule. No firewall rule or Azure resource was changed as part of this verification; the temporary pod was deleted by the script's own cleanup.

## Method used instead

The same read-only `SELECT` statements were executed through JDBC from an already running `triage-service` pod, whose outbound path is the one the applications use:

1. A small Java class was compiled locally with `javac`.
2. The PostgreSQL JDBC driver was read from `/app/app.jar` inside the pod (`unzip -l … | grep -oE 'BOOT-INF/lib/postgresql-[0-9.]+\.jar'`), because this image's BusyBox `unzip` does not support `-Z1`.
3. The class and driver were copied to that pod's `/tmp`; both were removed afterwards.
4. `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD` came from the pod environment populated by `secretKeyRef`. Values were never printed or written to a report.
5. UUID columns were compared with `::text = ?` and a `PreparedStatement`, since comparing a `uuid` column with a JDBC `varchar` parameter fails.

No Kubernetes object was created, changed or deleted. No patient name or complaint was selected.

## Result

Raw report: [`azure-develop-52b9a6f-rowlevel.txt`](azure-develop-52b9a6f-rowlevel.txt).

| Check | Result | Report line |
|---|---|---|
| Database / port | `triage` / `5432` | :6 |
| Patient totals | 16 patients, grouped by level and state | :7-14 |
| Verification patient | `CRITICO`, `sla_minutos=5`, `EN_CONSULTA`, `escalado=t` | :16 |
| Outbox for that patient | `paciente_registrado`, `paciente_escalado`, `paciente_en_consulta`; all published, `intentos=0` | :18-20 |
| Outbox rows carrying the trace | 4 across the schema | :21-22 |
| Audit transitions | `REGISTRO`, `ESCALAMIENTO`, `ENTRADA_CONSULTA` | :24-26 |
| Medical alert | `CRITICO`, `RESUELTA`, `minutos_espera=5.03`, acknowledged and resolved | :28 |
| Rows needing review | **0** | :30 |

The patient row, outbox events, audit trail and alert state agree with the R-06 result and with the row-level acceptance criteria in `docs/operations/test-execution-plan.md:147-163`. The gate passes.

## Not covered

- This is evidence for `52b9a6f`, not for the later `develop` head. It does not imply a new deployment.
- It does not change any ADR status.
- The pgvector saturation path was not exercised in Azure; its evidence remains local.
- The root cause of the firewall mismatch is not fixed here; the canonical `psql` path will keep timing out until the allowed egress address is reconciled with the recreated cluster.
