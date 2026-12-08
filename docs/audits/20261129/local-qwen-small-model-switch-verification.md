# Ollama model switch: rebuilt-image local Kubernetes verification

## Scope

`qwen2.5:0.5b` replaces `llama3.1:8b` as the configured Ollama chat model in the clinical
assistant. The switch follows the five-run probe at the production `rag.llm.timeout=15s`
recorded in [`ollama-smaller-model-15s.md`](ollama-smaller-model-15s.md): 5/5 successes with
latencies of 1,850–4,591 ms, versus 0/5 for the previously configured model at that timeout.

Both images were rebuilt from the committed source tree, the local overlay was re-applied,
both deployments were restarted and the pod `imageID` values were checked against the local
digests **before** the full checklist ran. This is local evidence only: no Azure resource,
public route, provider key or paid call was used, and no `release`/`main` promotion was made.

| Item | Value |
|---|---|
| Source commit | `69ea04d0b37d40c148b58fd2de894bfc2aa47632` (`fix/clinical`: model switch; parent `ddac4ca`) |
| Triage image | `sha256:766d8b56c8d841d45a8d0ed3534d2a729e30d9e7cc89799dada3d104e272657e` (`triage-service:local`) |
| Assistant image | `sha256:39d40ca7853fb57cc389e205ee71bdbadb2341455b556d3c97c57ca4e23278dc` (`clinical-assistant-service:local`) |
| Container context | `docker-desktop`, namespace `vidacruz`, both deployments at 2/2 after rollout |
| Trace id | `2ef14e73ac4a45d292ea55bdc9a59df2` |
| Span id | `d2a0a044425c45b8` |
| Harness | `scripts/verify-local-k8s-e2e.ps1` with `-TraceId` / `-SpanId` parameters |
| Window | `2026-11-29T16:23:05-05:00` → `2026-11-29T16:25:45-05:00` (about 2m40s) |

## Result

**33 PASS / 0 FAIL**. The metadata-only report is
[`local-qwen-small-model-switch-k8s-e2e.txt`](local-qwen-small-model-switch-k8s-e2e.txt);
the raw harness output stays outside the repository.

| Area | Checks | Observed result |
|---|---:|---|
| Health and UI | 3 | Both `/actuator/health` returned 200 `UP`; Jaeger UI returned 200 |
| RF-01 classification | 6 | E1..E6 returned the expected levels with HTTP 201, including the accented E5 fixture |
| RF-02 lifecycle | 5 | `REGISTRADO` → `EN_CONSULTA` → `ALTA`; invalid transition 409; unknown id 404 |
| RF-16 / RF-04 / RF-03 | 3 | Registration with an explicit `traceparent` returned 201; urgency projection returned active criticals; one-minute SLA escalated to `PENDIENTE` |
| RF-06 acknowledgement and SSE | 5 | Invalid body 400 `TRG-004`; acknowledgement 200; duplicate 409 `TRG-009`; SSE snapshot, heartbeat, live change and resolved event present |
| RF-05 report | 2 | Valid range 200; missing parameters 400 `VALIDATION_ERROR` |
| RF-04 degraded assistant | 1 | `/asistente/consulta` with no provider configured returned 503 `LLM_UNAVAILABLE`, as expected locally |
| Auth | 2 | Missing and invalid `X-API-Key` returned 401 with a correlation id |
| NFR-07 metrics | 2 | Triage counters and assistant metric series present |
| Outbox → Kafka → trace | 3 | One outbox row carried the fresh trace id; the `triaje.eventos` header contained it; Jaeger returned spans from both services in one trace |

## Pre-merge tests

- Clinical assistant: 70 suites, 354 tests, 0 failures, 0 errors, 4 skipped.
- Triage: 48 suites, 207 tests, 0 failures, 0 errors, 0 skipped.
- Both runs used `--no-daemon` against the same source tree as commit `69ea04d`.

## Provenance notes

- The earlier final E2E for `e206a59` (33 PASS / 0 FAIL, trace `14237e7c…`) is stale for this
  configuration change and was not reused.
- An intermediate run on images built from the same pre-commit tree also reported 33 PASS /
  0 FAIL (trace `46de6ff3…`). It is not the recorded final result.
- Rebuilding the same source produced different image digests, so the final run was repeated
  **after** the commit with the digests listed above. Gradle boot jars are not
  byte-reproducible; the source content, not the digest, determines the behavior under test.

## Limits

- The local cluster has no Ollama service or provider key, so the E2E exercises the degraded
  503 path, not a live chat completion. The live model gate rests on the probe evidence cited
  above, now used as the production default.
- No Azure deployment or shared Azure trace, no billing/quota inspection and no cost claim.
  The cost, Azure and full-runtime gates remain open.
- ADR-05 and ADR-11 remain `Proposed`. This result does not authorize promotion to
  `release`/`main`.
