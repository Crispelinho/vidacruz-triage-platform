# Azure environment protection verification (2026-11-30)

## Scope

Read-only GitHub metadata check requested after the owner reported that the `azure` environment is configured. Only counts, names, statuses, IDs and timestamps are recorded: no secret values, prompts, answers, patient data or account identifiers. No Azure resource and no GitHub configuration was changed.

## Evidence

Queried with `gh api` against `Crispelinho/vidacruz-triage-platform` at 2026-11-30T08:51Z:

| Item | Result |
|---|---|
| `GET /environments` | `azure`, `gemini-verification`, `openrouter-verification` |
| `GET /environments/azure` | `created_at=2026-11-27T22:06:34Z`, `updated_at=2026-11-27T22:06:34Z` |
| `protection_rules` | `[{"type":"branch_policy","id":74345415}]` |
| `deployment_branch_policy` | `custom_branch_policies=true`, `protected_branches=false` |
| `reviewers` / `wait_timer` | `null` / `null` |
| `GET /environments/azure/secrets` | 9 names: `ASSISTANT_API_KEY`, `ASSISTANT_REVIEWER_API_KEY`, `GEMINI_API_KEY`, `OPENCODE_API_KEY`, `OPENROUTER_API_KEY`, `POSTGRES_PASSWORD`, `REDIS_PASSWORD`, `TRIAGE_API_KEY`, `TRIAGE_REVIEWER_API_KEY` |
| `GET /environments/azure/variables` | 4 names: `AZURE_CLIENT_ID`, `AZURE_RESOURCE_GROUP`, `AZURE_SUBSCRIPTION_ID`, `AZURE_TENANT_ID` |
| `GET /actions/secrets` (repository scope) | 7 names still present; the two reviewer keys exist only in the environment |
| `GET /environments/azure/branches` | HTTP 404 with the current token; the allowed-branch list is not independently evidenced here |

`.github/workflows/deploy.yml` declares `environment: azure` and gates the job to `develop`/`main`. Deploy records in this environment include IDs `8152830372`, `8152883571` and `8153245770` at `464c2e3`, `464c2e3` and `01b8cbc`, with `success` statuses at 2026-11-29T23:05:03Z, 23:05:03Z and 23:38:17Z. The last one links to run `46324034190`. These are deployment metadata, not a new deployment performed for this check.

## Status impact

- The specific gap recorded on 2026-11-27 ("no environments configured", `total_count: 0`) is **closed**: the environment exists, holds the scoped secrets/variables and receives the deploy statuses.
- It is **not** evidence of required reviewers or a wait timer: both are `null`. The allowed-branch list could not be read with the available token.
- The seven repository-level secret copies remain by design until after the `develop` → `main` release, per `docs/operations/release-policy.md` and `docs/audits/20261127/security-review.md`. The ADR-11 secret-hygiene checkbox therefore stays unchecked.
- ADR-05 and ADR-11 remain `Proposed`. No gate is passed, no promotion is authorized and `main` is untouched.
- The remaining operational gate is unchanged: the owner must deploy the current `develop` head, confirm no `FailedScheduling` or Flyway connection errors, sample peak `pg_stat_activity` and complete a longer soak before a release branch is cut.

## Addendum: re-check at 2026-11-30T13:34Z

The table above is the 08:51Z snapshot and is kept unchanged. A later read-only `gh api` check found:

| Item | Result at 13:34Z |
|---|---|
| `protection_rules` | `branch_policy` plus `required_reviewers` (`Crispelinho`, `prevent_self_review=false`) |
| `GET /environments/azure/deployment-branch-policies` | `develop`, `main` |
| `GET /actions/secrets` (repository scope) | 7 names still present, unchanged |

The reviewer part of the gap is therefore closed. With a single maintainer (only `Crispelinho` has write access), self-review must remain allowed and branch-rule approval counts must remain 0; authors cannot approve their own PRs. The seven repository-level copies remain by design until after the `develop` → `main` release. See the consolidated [requirements reconciliation](requirements-reconciliation.md). ADR-05 and ADR-11 stay `Proposed`.
