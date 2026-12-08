# Entropy and image scanner evidence (2026-11-28)

## Scope and tooling

Complements [`secret-scan-repo-history-images.md`](secret-scan-repo-history-images.md) at `develop` `94c060f`.
Both scanners ran locally in containers; no host binary was installed and no cloud resource was created.

| Scanner | Version | Scope | Raw result |
|---|---|---|---|
| `zricethezav/gitleaks` | 8.30.1 | Full clone of the repo, 536 commits, ~11.07 MB of diff text | 39 findings, all `--redact` |
| `aquasec/trivy` | 0.76.2 | `--scanners secret` on two exported image filesystems | 0 secret findings |
| `aquasec/trivy` | 0.76.2 | `--severity HIGH,CRITICAL` on the same two images | 45 vulnerability findings |

Only metadata is published here. The attached reports keep rule/CVE IDs, file names, short commit prefixes and
package versions; they omit matched values, author names, e-mail addresses, prompts, response text, patient data and
account identifiers. Raw scanner output stayed outside the repository and was not committed.

Attachments: [`gitleaks-sanitized.json`](gitleaks-sanitized.json),
[`trivy-assistant-local-sanitized.json`](trivy-assistant-local-sanitized.json),
[`trivy-triage-local-sanitized.json`](trivy-triage-local-sanitized.json).

## gitleaks: repository and history

Command shape: `gitleaks git /repo --redact --report-format json --report-path /out/gitleaks.json --no-banner`.

| Rule | Findings | Files | Classification |
|---|---:|---|---|
| `curl-auth-header` | 37 | `docs/demo/local-verification.md` (26), `k8s/local/README.md` (9), `README.md` (2) | Documentation `curl` examples using `X-API-Key: test-*`, `local-*` and shell variables such as `$REVIEWER_KEY`. No provider key or deployed password. |
| `generic-api-key` | 2 | `ScopedRouteAuthorizationTest.java` | Java test fixture key (`metrics-key-0003`), entropy 3.8956, introduced in commits `6ef62535` and `fd30339e`. No live credential. |

The redacted report was reviewed by masking every alphanumeric run of four or more characters; all 14 distinct
match shapes were documentation commands or the same test fixture. A previous pattern-only scan reported four
OpenAI-style candidates that were the substring `sk-` inside `task-*` document names; gitleaks confirms none.

## trivy: secrets in image filesystems

Images were exported with `docker save` and scanned as tar inputs, because the Docker Desktop socket path failed
with `context deadline exceeded` when trivy tried to read the image config directly.

| Image | Exported size | Secret findings |
|---|---:|---:|
| `clinical-assistant-service:local` | 205.2 MB | 0 |
| `triage-service:local` | 185.7 MB | 0 |

An initial reader reported two findings because PowerShell's `@($null).Count` evaluates to 1; inspection of the
reports showed `Results[].Packages` only and no `Secrets`/`RuleID` field. The corrected count is zero.

## trivy: HIGH/CRITICAL CVE findings

This is a **separate risk from secret hygiene**, recorded because the earlier ADR-11 note listed an image CVE scan
as an open item. No dependency was upgraded and no image was rebuilt as part of this evidence.

| Image | CRITICAL | HIGH | Total |
|---|---:|---:|---:|
| `clinical-assistant-service:local` | 5 | 21 | 26 |
| `triage-service:local` | 4 | 15 | 19 |

CRITICAL IDs: `CVE-2026-75595` (netty-handler), `CVE-2026-8763` (bcprov-jdk18on), `CVE-2026-22738`
(spring-ai-vector-store, assistant only), `CVE-2026-47890` and `CVE-2026-47892` (spring-webflux). Both images also
carry HIGH findings in Jackson, Netty, Guava, PostgreSQL driver, Spring AI, Bouncy Castle and Snappy. The full
package/version list is in the attached sanitized JSON files.

The `:local` tags are the locally built service images used for verification; this scan does **not** certify any
AKS image digest and does not establish that the Azure deployment is unaffected.

## Outcome

- **PASS** for credential detection: no credential value in the tracked tree, full history, or the filesystems and
  metadata of the two scanned images. Rotation remains attested in
  [`secret-hygiene-rotation.md`](secret-hygiene-rotation.md) with names and timestamps only.
- **OPEN** for image CVE posture: 9 CRITICAL and 36 HIGH findings across the two images, with no remediation in
  this change.
- **OPEN** for GitHub Actions protection: the `environment: azure` gap recorded in
  [`github-actions-secret-hygiene.md`](../20261127/github-actions-secret-hygiene.md) is unchanged.
- **ADR-11 remains Proposed.** This record does not close the ADR, authorize a deploy, or support promotion to
  `release`/`main`.
