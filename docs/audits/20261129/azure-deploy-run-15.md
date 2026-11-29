# Azure deploy run #15 (2026-11-29)

> Metadata-only: run identifiers, commit SHA, statuses and timestamps. No credentials, account identifiers, prompt text, answer text or patient data.

## Evidence

| Item | Value |
|---|---|
| Workflow | `deploy` (`Crispelinho/vidacruz-triage-platform`) |
| Run | [#15](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46320925927) (`databaseId=46320925927`) |
| Event | `workflow_dispatch` |
| Branch / commit | `develop` / `464c2e317a83ab2a2581f292107e093488e40b46` (PR #244, `fix(k8s): apply the Kafka topic init container only to the services`) |
| Job | `deploy`, `completed` / `success` |
| Window | started 2026-11-29T23:01:00Z, completed 2026-11-29T23:05:03Z; run updated 23:05:04Z |
| Steps | `Set up job`, `actions/checkout`, `azure/login`, `azure/use-kubelogin`, `Build, push and deploy`, both post steps and `Complete job`: all `success` |
| Deploy command | `./infra/azure/deploy.ps1 -ResourceGroup <repository variable> -ImageTag <commit SHA>` from `.github/workflows/deploy.yml`; variable values are not recorded here |

## What it proves

- The full build/push/deploy job completed successfully from `develop` at `464c2e3`. This supersedes the earlier record that said no new Azure deployment had occurred after the zero-cost resource-group deletion.
- A full redeploy was therefore executed by the owner; this document records the executed job only, not the functional verification that may follow it.
- Follow-up run [#16](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46320980622) was dispatched at 2026-11-29T23:01:25Z on the same commit and also completed `success`; see § Follow-up run #16.

## What it does not prove

- No R-06 functional rerun, Newman result, row-level PostgreSQL check or Jaeger shared trace was attached to this run; those remain separate evidence items.
- It does not close ADR-11's `environment: azure` protection gap, ADR-05's full runtime spike or live OpenCode coverage, and it does not authorize promotion to `release`/`main`.
- ADR-05 and ADR-11 remain `Proposed`.

## Follow-up run #16

| Item | Value |
|---|---|
| Run | [#16](https://github.com/Crispelinho/vidacruz-triage-platform/actions/runs/46320980622) (`databaseId=46320980622`) |
| Event / branch / commit | `workflow_dispatch` / `develop` / `464c2e317a83ab2a2581f292107e093488e40b46` |
| Job | `deploy`, `completed` / `success` |
| Window | dispatched 2026-11-29T23:01:25Z, job started 23:05:08Z, completed 23:07:58Z; run updated 23:07:58Z |
| Steps | `Set up job`, `actions/checkout`, `azure/login`, `azure/use-kubelogin`, `Build, push and deploy`, both post steps and `Complete job`: all `success` |

Both runs are duplicate dispatches of the same commit. Neither run includes R-06 functional verification, a Newman result, a row-level PostgreSQL check or a shared trace; those remain separate evidence items.
