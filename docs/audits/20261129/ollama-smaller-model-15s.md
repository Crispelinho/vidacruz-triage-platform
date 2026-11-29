# Ollama smaller-model probes at the production timeout (2026-11-29)

## Scope and provenance

The owner chose to retry the Ollama five-run gate with a smaller model after `llama3.1:8b` returned 0/5 at the
production timeout. Two models were tried. This record keeps counts, statuses, model/provider identifiers, timings and
provenance only: no prompt text, answer text, patient data, credential value or account identifier is stored. The
generated probe IDs are synthetic test values.

- Probe branch: `docs/ollama-five-run-15s` at `c5a2f58`; `origin/develop` observed at `373a435` when this record was
  written. No product code changed in this work.
- Harness: `OllamaLiveVerificationTest`, opt-in via `OLLAMA_LIVE_VERIFICATION`, with `OLLAMA_LIVE_TIMEOUT=15s` and
  `OLLAMA_MODEL` selecting the model under test. The timeout override defaults to `300s`, so the original diagnostic
  probe is unchanged by default.
- Runtime wiring: `rag.llm.chain=ollama`, `spring.ai.model.embedding=none`, Spring AI static Ollama base URL and model
  supplied from the probe. `nodeClass=SpringAIChatAdapter` in both runs.
- Endpoint: local `http://127.0.0.1:11434/api/chat` in `vidacruz-e2e-ollama-1` (`ollama/ollama:latest`). The host is
  CPU-only and is not the production Ollama endpoint behind Cloudflare Tunnel.
- Raw metadata: [`ollama-five-run-15s-llama32-1b-results.json`](ollama-five-run-15s-llama32-1b-results.json) and
  [`ollama-five-run-15s-qwen25-05b-results.json`](ollama-five-run-15s-qwen25-05b-results.json).

## Direct endpoint prewarm and residency

| Model | HTTP | Wall time | `done_reason` | `/api/ps` residency expiry (UTC) |
|---|---:|---:|---|---|
| `llama3.2:1b` | 200 | 8,957 ms | `load` | `2026-11-29T19:32:28Z` |
| `qwen2.5:0.5b` | 200 | 4,079 ms | `load` | `2026-11-29T19:43:41Z` |

The pulls completed inside the existing Ollama container with certificate verification intact. No registry or CDN
certificate check was bypassed.

## `llama3.2:1b` — 3/5 (not closed)

`generatedAt=2026-11-29T19:28:38.994531200Z`; Gradle `BUILD FAILED in 2m 18s` at the harness assertion. The unmeasured
warm-up call failed with `LLMUnavailableException`. The model reports `Q8_0`, `1.2B` parameters.

| Run | Status | Failure type | Latency |
|---:|---|---|---:|
| 1 | ok | — | 14,573 ms |
| 2 | ok | — | 11,256 ms |
| 3 | failed | `LLMUnavailableException` | 15,008 ms |
| 4 | ok | — | 11,485 ms |
| 5 | failed | `LLMUnavailableException` | 15,019 ms |

Result: **3/5**. All successful calls reported `provider=ollama`, `model=llama3.2:1b` and a non-blank answer. The two
failures hit the 15 s router deadline; the successful calls were close to it.

## `qwen2.5:0.5b` — 5/5

`generatedAt=2026-11-29T19:40:07.024584100Z`; Gradle `BUILD SUCCESSFUL in 1m 55s`. The unmeasured warm-up call
succeeded. The model reports `Q4_K_M`, `494.03M` parameters.

| Run | Status | Provider / model | Answer chars | Latency |
|---:|---|---|---|---:|
| 1 | ok | `ollama` / `qwen2.5:0.5b` | 237 | 3,897 ms |
| 2 | ok | `ollama` / `qwen2.5:0.5b` | 179 | 4,591 ms |
| 3 | ok | `ollama` / `qwen2.5:0.5b` | 108 | 2,663 ms |
| 4 | ok | `ollama` / `qwen2.5:0.5b` | 109 | 4,071 ms |
| 5 | ok | `ollama` / `qwen2.5:0.5b` | 109 | 1,850 ms |

Result: **5/5**, with `nodeModel=qwen2.5:0.5b`. Measured latencies were 1,850–4,591 ms, all inside the production
15 s router deadline.

## Interpretation

- A five-run Ollama probe now passes at the **production** `rag.llm.timeout=15s`, but only for `qwen2.5:0.5b` selected
  by the probe-only `OLLAMA_MODEL` override. The production `ollama.model` remains `llama3.1:8b`, which measured 0/5 at
  the same timeout. This does **not** close the five-run gate for the currently configured production model.
- Changing the production model is a separate decision: it would change `application.yaml` and therefore require the
  full E2E to be repeated on rebuilt images with fresh trace IDs before any promotion.
- The production timeout was **not** relaxed, the retrieval grounding was **not** weakened, and no fallback or paid
  provider was used. Cost was **not measured**. This local CPU-only observation does not characterize the production
  Ollama endpoint behind Cloudflare Tunnel.
- No retries were hidden: both attempts and both raw reports are recorded. ADR-05 and ADR-11 remain `Proposed`. This
  record does not close R-07, the full runtime spike, measured cost or the remaining ADR-11 gates.
