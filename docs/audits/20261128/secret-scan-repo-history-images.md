# Repo / history / image secret scan (2026-11-28)

> **Superseded in part (2026-11-28):** this record calls the entropy scan and image filesystem scan unavailable. Both were subsequently executed with gitleaks 8.30.1 and trivy 0.76.2; see [`secret-scanner-gitleaks-trivy.md`](secret-scanner-gitleaks-trivy.md). The `environment: azure` gap and the zero-cost resource-group deletion recorded below remain unchanged.

## Scope

Executable ADR-11 secret-hygiene evidence at `develop` `593abe2`. Harness:
[`verify-secret-hygiene-scan.ps1`](../../../scripts/verify-secret-hygiene-scan.ps1). Raw metadata-only output:
[`secret-scan-repo-history-images.json`](secret-scan-repo-history-images.json).

| Scope item | Value |
|---|---|
| Tracked files | 581 |
| Commits, all refs | 643 |
| Local images with metadata scanned | 32 |
| Git history bytes examined | 16,220,400 |

The harness emits **counts only**: no matched line, credential value, prompt, response text, patient data or account
identifier is written to the report or to this acta.

## Patterns with zero matches in all three scopes

`AIza[0-9A-Za-z_-]{20,}` (Google), `(^|[^A-Za-z0-9])sk-or-v1-[0-9A-Za-z_-]{10,}` (OpenRouter),
`(^|[^A-Za-z0-9])sk-[A-Za-z0-9_-]{20,}` (OpenAI-style), `ghp_` / `github_pat_`, `xox[baprs]-`,
`-----BEGIN … PRIVATE KEY-----`, `Bearer <token>`, `postgres(ql)://user:password@`.

An initial run reported four `sk-` candidates in history; manual review showed they were the substring `sk-` inside
`task-*` document names, not keys. The pattern was bounded by a leading non-alphanumeric character and the final run
reports zero.

## Generic assignment candidates

| Scope | Candidates | Classification |
|---|---:|---|
| Tracked working tree | 66 | All local placeholders: `test-*`, `local-dev-*`, `owner-key-0000`, `reviewer-key-0004`, `${VAR:-fallback}` references and documentation examples. No provider key or deployed password value. |
| Full git history | 237 | Same classes, including earlier `local-triage-*`, `local-*` and `your-*-key` examples and the `legacy-key-is-ignored` test fixture. No provider key or deployed password value. |
| Docker image build history / `Config.Env` / `Config.Labels` | 0 across 32 images | No credential-shaped string in any scanned image metadata. |

Classification was performed by masking every alphanumeric run of eight or more characters before display, then
reviewing the resulting shapes. No unmasked value was copied into the acta.

## Rotation

The owner's rotation attestation and GitHub secret update metadata for the seven `azure` secrets are recorded without
values in [`secret-hygiene-rotation.md`](secret-hygiene-rotation.md). That part of the gate is covered.

## Outcome

- **PASS** for: credential-shaped patterns in the tracked tree, full git history and metadata of the 32 selected local
  images; rotation record.
- **PARTIAL** for the ADR-11 secret-hygiene gate as a whole. A real entropy-based scanner (`gitleaks`/`trufflehog`)
  is not installed, image filesystem layers were not unpacked, and no CVE scanner (`trivy`) is available locally.
  The `environment: azure` gap recorded on 2026-11-27 remains unchanged.
- **Not covered:** Azure account-level or Key Vault state. The resource group was deleted on 2026-11-28 for zero cost,
  so no live Azure verification was attempted.

ADR-11 remains **Proposed**. This record does not close the gate, authorize a deploy, or support promotion.
