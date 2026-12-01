# Ollama five-run gate at the production timeout (2026-11-29)

## Scope and provenance

The owner chose to repeat the Ollama five-run chat gate with the production router timeout instead of the test-only
`300s` override. This record keeps counts, statuses, model/provider identifiers, timings and provenance only: no
prompt text, answer text, patient data, credential value or account identifier is stored. The generated probe IDs are
synthetic test values.

- Base commit: `e712ec1` (`develop`); probe harness commit: `fee2788` on branch `docs/ollama-five-run-15s`.
- Harness: `OllamaLiveVerificationTest`, opt-in via `OLLAMA_LIVE_VERIFICATION`, with `OLLAMA_LIVE_TIMEOUT=15s`.
  The new environment override defaults to `300s`, so the original diagnostic probe is unchanged by default.
- Runtime wiring: `rag.llm.chain=ollama`, `spring.ai.model.embedding=none`, Spring AI static Ollama base URL and
  model supplied from the probe. `nodeClass=SpringAIChatAdapter`, `nodeModel=llama3.1:8b`.
- Endpoint: local `http://127.0.0.1:11434/api/chat` in `vidacruz-e2e-ollama-1` (`ollama/ollama:latest`). The host is
  CPU-only and is not the production Ollama endpoint behind Cloudflare Tunnel.
- Gradle window: `2026-11-29T16:59:36Z` to `17:02:53Z` (`1 test completed, 1 failed`, `BUILD FAILED in 3m 15s`).
  The failure is the harness assertion that expected five passes; the raw metadata report was written before it.
- Raw metadata: [`ollama-five-run-15s-results.json`](ollama-five-run-15s-results.json), `generatedAt`
  `2026-11-29T17:01:10.993528Z`.

## Prewarm and residency

A direct unmeasured `POST /api/chat` completed with HTTP 200 in `290,962 ms` (`eval_count=4`, `load_duration`
`270,741,438,630 ns`, `total_duration` `274,213,383,123 ns`, `done=true`, `done_reason=stop`). `GET /api/ps` then
listed `llama3.1:8b` as resident with expiry `2026-11-29T17:04:02Z`, before the five measured calls started.

## Five measured calls

| Run | Status | Failure type | Latency |
|---|---|---|---:|
| 1 | failed | `LLMUnavailableException` | 15,012 ms |
| 2 | failed | `LLMUnavailableException` | 15,013 ms |
| 3 | failed | `LLMUnavailableException` | 15,014 ms |
| 4 | failed | `LLMUnavailableException` | 15,020 ms |
| 5 | failed | `LLMUnavailableException` | 15,014 ms |

Result: **0/5**. The unmeasured warm-up also failed with `LLMUnavailableException`, so the first real completion never
arrived inside the production window.

## Interpretation

- The gate is **not closed**. With `rag.llm.timeout=15s`, every call was cut off at the router deadline; the earlier
  `300s` diagnostic probe measured 85–275 s per call on this CPU-only host, which is incompatible with 15 s.
- The production timeout was **not** relaxed, the retrieval grounding was **not** weakened, and no fallback or paid
  provider was used. Cost was **not measured**. No retries were run: repeating the same timeout would not change the
  latency finding.
- This observation is local-only and does not characterize the production Ollama endpoint, close R-07 or the full
  runtime spike, or change the status of ADR-05 and ADR-11. Both ADRs remain `Proposed`.
