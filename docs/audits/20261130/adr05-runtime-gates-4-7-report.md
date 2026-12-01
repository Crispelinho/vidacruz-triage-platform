# ADR-05 runtime gates 4 to 7 (2026-11-30)

> Metadata only: counts, timings, statuses and provenance. No credential value, question text, answer text or patient data is recorded. This report does not change the status of ADR-05 or ADR-11; both stay `Proposed`. Acceptance is the developer's decision.

## Scope and environment

- Base: the local runs used commit `8dd0bab`, which was the tip of `origin/develop` at that time. The Azure run of gate 5 (Gemini) targeted image `5e1ad90` on AKS, see the Gate 5 section. Work was done on the feature branch `claude/adr05-runtime-gates-5a72f7` (worktree `docs-observability-evidence-7b13e6`).
- Ollama: an existing local container `vidacruz-e2e-ollama-1` (image `ollama/ollama`, model `qwen2.5:0.5b` present, published on `127.0.0.1:11434`). It was not created by this session and was used as is. The model reported `100% CPU`, 486 MB resident, after the run.
- Java: the project toolchain is JDK 21 (`/c/Program Files/Java/jdk-21`). Gradle failed from the original worktree path because it contains non-ASCII characters (`técnicas`), with `ClassNotFoundException` in the test executor. The run was repeated through a temporary `subst` drive letter, which was removed afterwards.
- Keys: `GEMINI_API_KEY`, `OPENCODE_API_KEY` and `OPENROUTER_API_KEY` were **not present** in the local environment of this session. No key value was read, written or echoed.

## Gate 4: static Ollama key (`ollama.*`)

**Status: PARTIAL.** The request evidence passed. The property resolution in a running application was not executed.

- Request evidence: `OllamaLiveVerificationTest` (opt-in, `OLLAMA_LIVE_VERIFICATION=1`) ran against `http://127.0.0.1:11434`. The Ollama server log shows the llama-server loading the `qwen2.5:0.5b` blob, followed by six `POST "/api/chat"` requests (one unmeasured warm-up and five measured runs), all answered with HTTP 200. The test asserted `nodeModel == qwen2.5:0.5b` and `endpoint == http://127.0.0.1:11434/api/chat`.
- Not covered: the test sets `spring.ai.ollama.base-url` and `spring.ai.ollama.chat.options.model` directly through `ApplicationContextRunner`. It does not boot the application with `application.yaml`, so the mapping `ollama.url -> spring.ai.ollama.base-url` and `ollama.model -> spring.ai.ollama.chat.options.model` (application.yaml lines 34-39 and 108-110) was checked by reading the file, not at runtime. A full application boot needs PostgreSQL/pgvector and Kafka, which were not started.

## Gate 5: live chat, five runs per question, 5/5 per question

| Node | Result | Status |
|---|---|---|
| Ollama `qwen2.5:0.5b`, timeout 15 s | 2/5 (cold), 4/5 (warm), 0/5 (warm, host loaded). Details below | **FAIL** |
| Gemini `gemini-3.5-flash-lite`, on Azure (AKS, image `5e1ad90`, 2026-12-01) | 7 probes × 5 runs = 35/35 HTTP 200 with `gemini/gemini-3.5-flash-lite`; protocol questions cite the expected source; the negative probe returns the fixed refusal. Raw file `docs/audits/20261201/azure-chat-five-runs-5e1ad90.txt`. The key was read from the cluster secret, not from the local environment | **PASS** in Azure |
| Gemini, local run | Not executed here (no local key). Earlier record: run `46161357217`, 5/5 for each of PROTO-001, PROTO-002, PROTO-003 (15/15), 2026-11-28 | **NOT RUN** locally |
| OpenCode `glm-5.3` | Not executed (no key) | **BLOCKED** |
| OpenRouter (opt-in node) | Not attempted (no key). Last two attempts, runs `46161973529` and `46135638832`, returned HTTP 429 | **BLOCKED** |

### Ollama five-run attempts

**Attempt 1 (cold model): FAIL, 2/5.** Raw file `ollama-live-five-run-15s-qwen25-05b-results.json`.

- Warm-up failed at 15 s (`LLMUnavailableException`).
- Runs 1, 2 and 3 failed at about 15 s with `ollama/qwen2.5:0.5b unavailable`.
- Runs 4 and 5 passed: 6,255 ms and 13,224 ms, with `provider=ollama` and `model=qwen2.5:0.5b`.
- Server log: the model had been unloaded before the run, so the first requests waited for a cold llama-server load. Server-side durations were 45.6 s, 35.8 s, 21.1 s, 15 s, 6.2 s and 13.1 s. The client gave up at 15 s, but Ollama kept processing the abandoned requests, so the queue delayed the following runs.
- Earlier record `docs/audits/20261129/ollama-smaller-model-15s.md` reports 5/5 at 15 s. That run was on a warm model. This run reproduces the cold-start risk that the 5-run gate is supposed to catch.

**Attempt 2 (warm model, documented as a new attempt): FAIL, 4/5.** Before the run the model was preloaded with `POST /api/generate` and `keep_alive: 30m`, and `ollama ps` showed it resident (100% CPU, 486 MB). The same test, same 15 s timeout and same 5/5 rule were used. Raw file `ollama-live-five-run-15s-qwen25-05b-warm-attempt2-results.json`.

- Warm-up: passed (server 1.67 s, client-side it was not counted).
- Run 1: failed at 15,030 ms (`LLMUnavailableException`). The server log shows the same request taking 15.03 s, just over the budget.
- Runs 2 to 5: passed at 10,804, 4,374, 4,316 and 3,927 ms.

Warming the model removed the 45 s cold-load tail, but the first measured call still lands on the 15 s boundary. The gate is therefore still not passed. Options for the developer: (a) accept the 15 s budget as a known limit and record the rate of timeouts; (b) raise the timeout, which changes the ADR-09 value and needs a decision; (c) stop here and do not repeat the run until a fixed change exists.

**Attempt 3 (warm model, repeated on request): FAIL, 0/5.** Raw file `ollama-live-five-run-15s-qwen25-05b-warm-attempt3-results.json`.

- Model preloaded with `keep_alive: 30m`; `ollama ps` showed it resident (486 MB, 100% CPU) before the run. The preload itself took 80 s, which means the model had been unloaded again before it.
- Same test, same 15 s production timeout, same 5/5 rule. Warm-up failed and runs 1 to 5 all failed at 15.0 to 15.0 s (`LLMUnavailableException`).
- Server log: every request completed with 200 after the client had already cancelled it, at 11.6 s, 15.0 s, 18.0 s, 16.2 s, 18.8 s and 16.3 s. In attempt 2 the same warm requests took 4 to 10 s. The host was under load from other containers (Kubernetes pods running on the same Docker Desktop VM), which is the most likely cause, but this session did not measure CPU contention to prove it.
- The abandoned requests keep generating on the server after the client cancels, so later runs queue behind them. This is a design issue in the router timeout, not only a hardware one.

Finding for the developer: none of the three Ollama attempts passes the 5/5 rule. The 15 s production budget is not met reliably on this hardware.

## Gate 6: full runtime spike

**Status: NOT EXECUTED.** Reasons:

- Failover between nodes needs a second working node. Only Ollama is reachable locally; Gemini and OpenCode have no local keys, so the "one node fails, failover succeeds" scenario cannot be shown from this session. The Azure deployment has a working Gemini node, but the failover scenario still needs the controlled failure and was not run.
- The "all nodes down, expect 503 `LLM_UNAVAILABLE`" scenario needs the application running with PostgreSQL/pgvector, Kafka and the seeded corpus, which were not started locally.
- The timeout and circuit-breaker scenario needs the application running and a controllable slow upstream. That was not set up.
- No reproducible script was written, because a script that was not run here would not be evidence.

## Gate 7: measured cost of cloud nodes

**Status: STOPPED before writing new code**, as the encargo requires when the adapter does not record tokens.

- The adapters record no token usage: `SpringAIChatAdapter` and the configuration classes do not read `usage`, `metadata()` or any token count (searched in `src/main/java`).
- The 2026-11-29 cost estimate (`docs/audits/20261129/llm-cost-estimate.md`) states that token counts were not recorded for most Gemini chat calls and must not be extrapolated.
- No billing export or invoice for Gemini or OpenCode is available in this session. Without it, the cost per query cannot be computed from real billing; the only figure available is a price-based estimate, which the encargo excludes.

## Status summary (2026-11-30, updated 2026-12-01)

Checks by name only: `GEMINI_API_KEY`, `OPENCODE_API_KEY`, `OPENROUTER_API_KEY` not set in the local shell; `ASSISTANT_API_KEY` set (value not read). Ollama is not installed on the host; it runs in container `vidacruz-e2e-ollama-1` with `qwen2.5:0.5b`, `llama3.2:1b` and `llama3.1:8b`.

| Gate | Status | Reason | Evidence |
|---|---|---|---|
| 4 (static `ollama.*` key) | PARTIAL | Request path passed (Ollama logs show `POST /api/chat` with `qwen2.5:0.5b`); property resolution in a running app NOT RUN | `ollama-live-five-run-15s-qwen25-05b-results.json` and the Ollama server log |
| 5 Ollama | FAIL | 2/5 (cold), 4/5 (warm), 0/5 (warm, host CPU at 100 %) at 15 s | `ollama-live-five-run-15s-qwen25-05b-*.json` (attempts 1, 2, 3) |
| 5 Gemini | PASS on Azure (5e1ad90); local NOT RUN | 7/7 probes, 5/5 each, 35/35 HTTP 200; no local key | `docs/audits/20261201/azure-chat-five-runs-5e1ad90.txt`; earlier local record run 46161357217 (2026-11-28) |
| 5 OpenCode | NOT RUN | `OPENCODE_API_KEY` not set locally | none |
| 5 OpenRouter | NOT RUN | `OPENROUTER_API_KEY` not set locally | Prior 429 runs 46161973529 and 46135638832 |
| 6 full spike | NOT RUN | needs app stack and a second working node for failover | none |
| 7 measured cost | NOT RUN (stopped) | adapter does not record token usage; no billing export | `docs/audits/20261129/llm-cost-estimate.md` |

## Pending items

1. Gate 4: boot the application with `application.yaml` against the Ollama endpoint and show that `ollama.*` resolves to `spring.ai.ollama.*` at runtime. This needs PostgreSQL/pgvector and Kafka.
2. Gate 5 (Ollama): decide on the cold-start option above and repeat the five-run gate only under that documented rule.
3. Gate 5 (OpenCode, OpenRouter): supply the keys in the local environment or run them in Azure. OpenRouter also depends on its free-tier rate limit; retry later and record the 429s. Gemini local re-run is optional now that the Azure run exists.
4. Gate 6: needs a running stack, one working cloud node for failover, and a controllable slow upstream. Then write the reproducible script and run it.
5. Gate 7: adapters must record `usage` per response (prompt and completion tokens, model, provider), and the billing export for Gemini and OpenCode must be provided. Tracked with issue #241. Coding the adapter change is the next step only after the developer approves it.

## Files

- `docs/audits/20261130/ollama-live-five-run-15s-qwen25-05b-results.json`: raw result of Ollama attempt 1 (cold; counts and timings only).
- `docs/audits/20261130/ollama-live-five-run-15s-qwen25-05b-warm-attempt2-results.json`: raw result of Ollama attempt 2 (warm).
- `docs/audits/20261130/ollama-live-five-run-15s-qwen25-05b-warm-attempt3-results.json`: raw result of Ollama attempt 3 (warm, host loaded).
- `docs/audits/20261201/azure-chat-five-runs-5e1ad90.txt`: Gemini five-run gate on Azure, image `5e1ad90`.
- `docs/audits/20261130/adr05-runtime-gates-4-7-report.md`: this report.
