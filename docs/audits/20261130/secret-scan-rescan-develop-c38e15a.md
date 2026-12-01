# Secret scan re-run: `origin/develop` @ `c38e15a` (2026-11-30)

Follow-up to the 2026-11-28 scans, recorded in [`../20261128/secret-scanner-gitleaks-trivy.md`](../20261128/secret-scanner-gitleaks-trivy.md) and [`../20261128/secret-scan-repo-history-images.md`](../20261128/secret-scan-repo-history-images.md). This record covers only the re-run on the newer `develop` head. It stores counts, masked locations and the method. No secret value is recorded here.

## Scope

`origin/develop` moved from `593abe2` (the 2026-11-28 scope) to `4f09f86` and then to `c38e15a`, which includes PRs #226–#271, among them the Azure R-06 and pgvector changes. `origin/main` is still `38d9d77`.

Images were **not** re-scanned in this run. The local images in the 2026-11-28 image record were not rebuilt for this run.

## Results

| Scope | Method | Items | Result |
| --- | --- | --- | --- |
| Working tree `origin/develop` @ `c38e15a` | pattern scan (`scan.py`) on a `git archive` export | 663 text files | 30 hits: `azure_sql_password` 7, `generic_api_key_assignment` 23 |
| Working tree, gitleaks 8.30.1 | `gitleaks dir` on the same export, `--redact` | 663 files | 21 findings, same four files as at `593abe2` (`curl-auth-header` ×20, `generic-api-key` ×1) |
| History `origin/develop` ∪ `origin/main` | pattern scan on added lines (`git log -p -U0`) | 378 commits (283 without merges) | 33 hits: `azure_sql_password` 8, `generic_api_key_assignment` 25 |
| History, gitleaks default | `gitleaks git --log-opts="origin/develop origin/main"` | 283 commits | 21 findings in 6 commits |
| History, gitleaks with merge diffs | same, `--log-opts="-m origin/develop origin/main"` | 378 commits | 46 findings in 12 commits (same lines re-shown in merge diffs) |

**Active secrets: 0.** No gitleaks finding matches a provider key format.

## New hit, classified as a false positive

`clinical-assistant-service/.../config/JdbcConfigurationTest.java` (commit `d515285`, PR #270) sets `spring.datasource.password=unused`. It is a test value for a unit test that does not connect to a database. It is not a credential. The pattern scan reports it as `azure_sql_password` because it matches `password=` with six or more characters.

All other hits are the same files and classes as in the 2026-11-28 record: placeholders, documentation examples, test fixtures, variable references and base-image files. The history total (33) equals the earlier pass-A total (32) plus this one hit.

The per-finding classification of the 46 merge-diff findings is in [`secret-scan-history-classification.md`](secret-scan-history-classification.md).
