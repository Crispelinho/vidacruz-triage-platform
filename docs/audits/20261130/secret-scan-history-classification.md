# Secret scan: classification of the history findings (2026-11-30)

Read-only classification of the gitleaks findings in the history of `origin/develop` ∪ `origin/main` (gitleaks 8.30.1, default rules, merge diffs included with `-m`). Values are not reproduced; each value shows its first 4 characters and its length.

## Scope

| Ref | SHA |
| --- | --- |
| `origin/develop` | `24cc06a` (fetched 2026-11-30) |
| `origin/main` | `38d9d77` |

Command: `gitleaks git --log-opts="-m origin/develop origin/main"`. Output: **46 findings in 12 commits**.

## Counts per class

| Class | Meaning | Count |
| --- | --- | --- |
| (a) | known development value (`test-triage-key`, `test-assistant-key`, `local-*`) | 40 |
| (b) | placeholder, example or test fixture that no production config or deployment uses | 6 |
| (c) | could be real | 0 |

**Count reconciliation:** the adr-cleanup report counted 42 findings in 12 commits. This scan counts 46 in the same 12 commits, on the same refs, with the same flags. The source of the 4-finding difference is not known and was not reproduced here; the 4 extra findings are not identified in the adr-cleanup message.

## Checks for the six owner/legacy fixtures

Owner decision: a fixture is (b) only if (1) it is inside `src/test`, (2) it is a literal used only as a test value and (3) no production config or deployment file uses it.

| Commit | File | Masked | Len | Inside src/test | Test files on develop | Also quoted in | Production hits | Class |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `2fbb06c66d15` | `ScopedRouteAuthorizationTest.java` | `owne...` | 14 | yes | 2 | `docs/audits/20261128/secret-scan-repo-history-images.md` | 0 | (b) |
| `34192b713078` | `ScopedRouteAuthorizationTest.java` | `owne...` | 14 | yes | 2 | `docs/audits/20261128/secret-scan-repo-history-images.md` | 0 | (b) |
| `6ef625353d04` | `ScopedRouteAuthorizationTest.java` | `lega...` | 21 | yes | 0 | `docs/audits/20261128/secret-scan-repo-history-images.md` | 0 | (b) |
| `790a69a020f1` | `ScopedRouteAuthorizationTest.java` | `owne...` | 14 | yes | 2 | `docs/audits/20261128/secret-scan-repo-history-images.md` | 0 | (b) |
| `a61ed7ef9610` | `ScopedRouteAuthorizationTest.java` | `owne...` | 14 | yes | 2 | `docs/audits/20261128/secret-scan-repo-history-images.md` | 0 | (b) |
| `f4e17abcf3bc` | `ScopedRouteAuthorizationTest.java` | `owne...` | 14 | yes | 2 | `docs/audits/20261128/secret-scan-repo-history-images.md` | 0 | (b) |

Notes:
- The owner fixture (`owner-…`, 14 characters) is used on develop in two `ScopedRouteAuthorizationTest.java` files, one in the clinical service and one in the triage service. Both are in `src/test`.
- The legacy fixture (`legacy-…`, 21 characters) was in `ScopedRouteAuthorizationTest.java` at commit `6ef625353d04`. On `origin/develop` it no longer appears in test code.
- Both values also appear as quoted text in `docs/audits/20261128/secret-scan-repo-history-images.md`. That is documentation, not code, and it is not used by any production config. It is listed here so the owner can decide whether to keep the quote; the scan does not change it.

## All findings

| Commit | File | Rule | Masked | Len | Class | Reason |
| --- | --- | --- | --- | --- | --- | --- |
| `1dc2362e3b77` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `1dc2362e3b77` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 18 | (a) | known development value (test prefix) |
| `2fbb06c66d15` | `triage-service/triage-service/src/test/java/com/vidacruz/triageservice/infrastructure/security/ScopedRouteAuthorizationTest.java` | `generic-api-key` | `owne...` | 14 | (b) | test fixture: inside src/test in this commit; on origin/develop used only in src/test (2 test file(s)); quoted as text in docs/audits/20261128/secret-scan-repo-history-images.md (documentation, not a value used by code); no production config or deployment file uses it |
| `34192b713078` | `triage-service/triage-service/src/test/java/com/vidacruz/triageservice/infrastructure/security/ScopedRouteAuthorizationTest.java` | `generic-api-key` | `owne...` | 14 | (b) | test fixture: inside src/test in this commit; on origin/develop used only in src/test (2 test file(s)); quoted as text in docs/audits/20261128/secret-scan-repo-history-images.md (documentation, not a value used by code); no production config or deployment file uses it |
| `364e83665851` | `README.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 18 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 18 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 18 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `364e83665851` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 18 | (a) | known development value (test prefix) |
| `364e83665851` | `k8s/local/README.md` | `curl-auth-header` | `loca...` | 16 | (a) | known development value (local prefix) |
| `364e83665851` | `k8s/local/README.md` | `curl-auth-header` | `loca...` | 16 | (a) | known development value (local prefix) |
| `364e83665851` | `k8s/local/README.md` | `curl-auth-header` | `loca...` | 16 | (a) | known development value (local prefix) |
| `364e83665851` | `k8s/local/README.md` | `curl-auth-header` | `loca...` | 19 | (a) | known development value (local prefix) |
| `364e83665851` | `k8s/local/README.md` | `curl-auth-header` | `loca...` | 16 | (a) | known development value (local prefix) |
| `6175df732a79` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `6175df732a79` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 18 | (a) | known development value (test prefix) |
| `6ef625353d04` | `triage-service/triage-service/src/test/java/com/vidacruz/triageservice/infrastructure/security/ScopedRouteAuthorizationTest.java` | `generic-api-key` | `lega...` | 21 | (b) | test fixture: inside src/test in this commit; on origin/develop used only in src/test (no longer in test code on origin/develop); quoted as text in docs/audits/20261128/secret-scan-repo-history-images.md (documentation, not a value used by code); no production config or deployment file uses it |
| `790a69a020f1` | `triage-service/triage-service/src/test/java/com/vidacruz/triageservice/infrastructure/security/ScopedRouteAuthorizationTest.java` | `generic-api-key` | `owne...` | 14 | (b) | test fixture: inside src/test in this commit; on origin/develop used only in src/test (2 test file(s)); quoted as text in docs/audits/20261128/secret-scan-repo-history-images.md (documentation, not a value used by code); no production config or deployment file uses it |
| `79bc9f5a9460` | `README.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `79bc9f5a9460` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `79bc9f5a9460` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `79bc9f5a9460` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `79bc9f5a9460` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `79bc9f5a9460` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `79bc9f5a9460` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `79bc9f5a9460` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `79bc9f5a9460` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 15 | (a) | known development value (test prefix) |
| `79bc9f5a9460` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 18 | (a) | known development value (test prefix) |
| `79bc9f5a9460` | `docs/demo/local-verification.md` | `curl-auth-header` | `test...` | 18 | (a) | known development value (test prefix) |
| `a61ed7ef9610` | `triage-service/triage-service/src/test/java/com/vidacruz/triageservice/infrastructure/security/ScopedRouteAuthorizationTest.java` | `generic-api-key` | `owne...` | 14 | (b) | test fixture: inside src/test in this commit; on origin/develop used only in src/test (2 test file(s)); quoted as text in docs/audits/20261128/secret-scan-repo-history-images.md (documentation, not a value used by code); no production config or deployment file uses it |
| `f4e17abcf3bc` | `triage-service/triage-service/src/test/java/com/vidacruz/triageservice/infrastructure/security/ScopedRouteAuthorizationTest.java` | `generic-api-key` | `owne...` | 14 | (b) | test fixture: inside src/test in this commit; on origin/develop used only in src/test (2 test file(s)); quoted as text in docs/audits/20261128/secret-scan-repo-history-images.md (documentation, not a value used by code); no production config or deployment file uses it |
| `f96507ca65bd` | `k8s/local/README.md` | `curl-auth-header` | `loca...` | 16 | (a) | known development value (local prefix) |
| `fe2915eafad4` | `k8s/local/README.md` | `curl-auth-header` | `loca...` | 16 | (a) | known development value (local prefix) |
| `fe2915eafad4` | `k8s/local/README.md` | `curl-auth-header` | `loca...` | 16 | (a) | known development value (local prefix) |
| `fe2915eafad4` | `k8s/local/README.md` | `curl-auth-header` | `loca...` | 16 | (a) | known development value (local prefix) |
| `fe2915eafad4` | `k8s/local/README.md` | `curl-auth-header` | `loca...` | 19 | (a) | known development value (local prefix) |

## Limits

- Read-only: no change to `develop` and no Azure or GitHub secret access.
- Only the history of `origin/develop` ∪ `origin/main` was classified. The working tree of `origin/develop` is covered by [`../20261130/secret-scan-rescan-develop-c38e15a.md`](secret-scan-rescan-develop-c38e15a.md) and the 2026-11-28 records. Other remote branches were not scanned.
- Classes (a) and (b) are judgements from the value's prefix and location. They do not prove a value is absent from Azure or GitHub. That needs a known-value check against the Azure and GitHub values, which has not been done. It requires salted hashes supplied by the owner, and no record in these folders reports it as completed.
