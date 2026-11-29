# Local Ollama demo matrix through docker-compose (2026-11-28)

## Scope and provenance

Companion record: [`ollama-live-chat-verification.md`](ollama-live-chat-verification.md) covers a test-only
`300s` probe against the same Ollama container. This record covers the separate docker-compose demo matrix run with
the local `180s` node timeout and the compose default assistant key.

- Stack: local `vidacruz-e2e` compose project. Assistant published on host port `18082`; Ollama at
  `localhost:11434` in `vidacruz-e2e-ollama-1`.
- Chat path: `RAG_LLM_CHAIN=ollama`, i.e. `ollamaNode` as a `SpringAIChatAdapter` over an `OllamaChatModel`.
- Model: `llama3.1:8b`, the only model available locally. The host is CPU-only and is not the production
  Ollama endpoint behind Cloudflare Tunnel.
- Evidence source: `curl` status and wall time for each request, plus Prometheus deltas read from
  `/actuator/prometheus` (`assistant_answers_total` and `assistant_llm_latency_seconds_count`). The API key was
  read into a shell variable from the compose default and never printed.
- No prompts, answer text, patient data, credential values or account identifiers are recorded. Question IDs
  `Q1`–`Q3` and the threshold variants are the only test identifiers used here.

## Local-only configuration

These overrides were applied in the local working tree of `docker-compose.yml`; **this PR contains documentation
only** and does not change any runtime file:

| Setting | Local value |
|---|---|
| `RAG_LLM_CHAIN` | `ollama` (compose default on `develop`) |
| `OLLAMA_MODEL` | `llama3.1:8b` (local override) |
| `RAG_LLM_TIMEOUT` | `180s` (local override) |
| `OLLAMA_TIMEOUT` | `180s` (local override) |
| `ASSISTANT_PORT` | `18082` |

Production defaults in `application.yaml` are unchanged: `rag.llm.timeout: 15s`, `ollama.timeout: 15s`,
`rag.grounding.markerless-min-overlap: 0.2` and `rag.grounding.require-markers: false`. M-1 grounding was not
weakened.

## Prewarm

`POST http://localhost:11434/api/chat` returned HTTP 200 in 208.48 s. `GET /api/ps` then listed
`llama3.1:8b`, so the model was resident before the six measured queries. Without a resident model the matrix
was not started: the script aborts when `/api/ps` does not contain the model id.

## Matrix results

Three synthetic questions, each sent twice: once with the default relevance threshold and once with
`umbral_relevancia=0.0`. All six requests returned HTTP 200.

| Query | Threshold | Wall time | Answer delta | LLM outcome delta |
|---|---|---:|---|---|
| Q1 | default | 0.71 s | `no_evidence=1` | not called |
| Q1 | `0.0` | 163.77 s | `invalid_citation=1` | `success=1` |
| Q2 | default | 64.09 s | `answered=1`, `modelo_usado=ollama/llama3.1:8b` | `success=1` |
| Q2 | `0.0` | 60.67 s | `invalid_citation=1` | `success=1` |
| Q3 | default | 0.03 s | `no_evidence=1` | not called |
| Q3 | `0.0` | 74.70 s | `invalid_citation=1` | `success=1` |

Batch deltas: `answered=1`, `invalid_citation=3`, `no_evidence=2`, `unavailable=0`, `llm_success=4`,
`llm_timeout=0`.

The script's final `TOTAL` line reports absolute counters since the assistant process started, not per-batch
deltas: `answered=1`, `invalid_citation=4`, `no_evidence=4`, `unavailable=5`, `llm_success=5`,
`llm_timeout=5`. The older `unavailable` and `timeout` increments came from probes run before this batch.

## Host memory pressure

Measured on `DESKTOP-5JU9DHE` with `Get-CimInstance Win32_OperatingSystem` (host total 40,287 MB):

| Moment | Host free RAM | Observation |
|---|---:|---|
| Earlier probes at `180s` | 2,296 MB | Cold model load exceeded the node timeout; Ollama aborted the load. |
| After the first container cleanup | 966 MB | `ollama ps` was empty again. The matrix was deliberately not rerun. |
| After SonarQube was stopped | 4,081 MB | Prewarm 208.48 s; six queries completed with zero LLM timeouts. |

Docker Desktop reports a 19.21 GiB per-container limit from its WSL2 VM. That is not the host RAM figure above,
and the WSL2 VM's internal free memory was not measured separately. The earlier timeouts are attributed to host
memory pressure during cold model load; no code or wiring change was needed once memory was available.

## Download blocker

Downloading `llama3.2:1b` as a smaller alternative failed on Ollama's blob CDN with:

```text
tls: failed to verify certificate: x509: certificate is not valid for any names, but wanted to match dd20bb891979d25aebc8bec07b2b3bbc.r2.cloudflarestorage.com
```

A host-side `curl` check failed with `schannel: SEC_E_UNTRUSTED_ROOT (0x80090325)`. No certificate check was
bypassed and no untrusted model source was used; the demo kept `llama3.1:8b`.

## Interpretation and limits

- The real Ollama chat node is reachable end to end through the compose demo: one `answered` response carried
  `modelo_usado=ollama/llama3.1:8b`.
- Lowering the retrieval threshold to `0.0` made the LLM run on Q1–Q3, but all three outputs were rejected by
  citation validation (`invalid_citation`). The strict M-1 grounding rule remains effective.
- This is a local CPU-only observation with a locally raised timeout. It does not close ADR-05 or ADR-11,
  does not establish production latency, does not measure cost, does not exercise the OpenCode node, and does
  not replace a formal acceptance acta. Both ADRs remain `Proposed`.
