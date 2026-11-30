# ADR-05 runtime gates 4 to 7 (2026-11-30)

> Metadata only: counts, timings, statuses and provenance. No credential value, question text, answer text or patient data is recorded. This report does not change the status of ADR-05 or ADR-11; both stay `Proposed`. Acceptance is the developer's decision.

## Scope and environment

- Base: commit `8dd0bab`, which is the tip of `origin/develop`. Work was done on the feature branch `claude/adr05-runtime-gates-5a72f7` (worktree `docs-observability-evidence-7b13e6`).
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
| Ollama `qwen2.5:0.5b`, timeout 15 s | 2/5 | **FAIL** for this attempt |
| Gemini `gemini-3.5-flash-lite` | Not executed here (no key). Existing record: run `46161357217`, 5/5 for each of PROTO-001, PROTO-002, PROTO-003 (15/15), 2026-11-28 | Not re-run |
| OpenCode `glm-5.3` | Not executed (no key) | **BLOCKED** |
| OpenRouter (opt-in node) | Not attempted (no key). Last two attempts, runs `46161973529` and `46135638832`, returned HTTP 429 | **BLOCKED** |

Ollama detail (`ollama-live-five-run-15s-qwen25-05b-results.json`):

- Warm-up failed at 15 s (`LLMUnavailableException`).
- Runs 1, 2 and 3 failed at about 15 s with `ollama/qwen2.5:0.5b unavailable`.
- Runs 4 and 5 passed: 6,255 ms and 13,224 ms, with `provider=ollama` and `model=qwen2.5:0.5b`.
- Server log: the model had been unloaded before the run, so the first requests waited for a cold llama-server load. Server-side durations were 45.6 s, 35.8 s, 21.1 s, 15 s, 6.2 s and 13.1 s. The client gave up at 15 s, but Ollama kept processing the abandoned requests, so the queue delayed the following runs.
- Earlier record `docs/audits/20261129/ollama-smaller-model-15s.md` reports 5/5 at 15 s. That run was on a warm model. This run reproduces the cold-start risk that the 5-run gate is supposed to catch.

**Attempt 1 (cold model): FAIL, 2/5.** Raw file `ollama-live-five-run-15s-qwen25-05b-results.json`.

**Attempt 2 (warm model, documented as a new attempt): FAIL, 4/5.** Before the run the model was preloaded with `POST /api/generate` and `keep_alive: 30m`, and `ollama ps` showed it resident (100% CPU, 486 MB). The same test, same 15 s timeout and same 5/5 rule were used. Raw file `ollama-live-five-run-15s-qwen25-05b-warm-attempt2-results.json`.

- Warm-up: passed (server 1.67 s, client-side it was not counted).
- Run 1: failed at 15,030 ms (`LLMUnavailableException`). The server log shows the same request taking 15.03 s, just over the budget.
- Runs 2 to 5: passed at 10,804, 4,374, 4,316 and 3,927 ms.

Warming the model removed the 45 s cold-load tail, but the first measured call still lands on the 15 s boundary. The gate is therefore still not passed. Options for the developer: (a) accept the 15 s budget as a known limit and record the rate of timeouts; (b) raise the timeout, which changes the ADR-09 value and needs a decision; (c) stop here and do not repeat the run until a fixed change exists. This session has not repeated the run again.

## Gate 6: full runtime spike

**Status: NOT EXECUTED.** Reasons:

- Failover between nodes needs a second working node. Only Ollama is reachable; Gemini and OpenCode have no keys, so the "one node fails, failover succeeds" scenario cannot be shown.
- The "all nodes down, expect 503 `LLM_UNAVAILABLE`" scenario needs the application running with PostgreSQL/pgvector, Kafka and the seeded corpus, which were not started.
- The timeout and circuit-breaker scenario needs the application running and a controllable slow upstream. That was not set up.
- No reproducible script was written, because a script that was not run here would not be evidence.

## Gate 7: measured cost of cloud nodes

**Status: STOPPED before writing new code**, as the encargo requires when the adapter does not record tokens.

- The adapters record no token usage: `SpringAIChatAdapter` and the configuration classes do not read `usage`, `metadata()` or any token count (searched in `src/main/java`).
- The 2026-11-29 cost estimate (`docs/audits/20261129/llm-cost-estimate.md`) states that token counts were not recorded for most Gemini chat calls and must not be extrapolated.
- No billing export or invoice for Gemini or OpenCode is available in this session. Without it, the cost per query cannot be computed from real billing; the only figure available is a price-based estimate, which the encargo excludes.

## Pending items

1. Gate 4: boot the application with `application.yaml` against the Ollama endpoint and show that `ollama.*` resolves to `spring.ai.ollama.*` at runtime. This needs PostgreSQL/pgvector and Kafka.
2. Gate 5 (Ollama): decide on the cold-start option above and repeat the five-run gate only under that documented rule.
3. Gate 5 (Gemini, OpenCode, OpenRouter): supply the keys in the local environment. OpenRouter also depends on its free-tier rate limit; retry later and record the 429s.
4. Gate 6: needs a running stack, one working cloud node for failover, and a controllable slow upstream. Then write the reproducible script and run it.
5. Gate 7: adapters must record `usage` per response (prompt and completion tokens, model, provider), and the billing export for Gemini and OpenCode must be provided. Tracked with issue #241. Coding the adapter change is the next step only after the developer approves it.

## Files

- `docs/audits/20261130/ollama-live-five-run-15s-qwen25-05b-results.json`: raw result of the Ollama five-run attempt (counts and timings only).
- `docs/audits/20261130/adr05-runtime-gates-4-7-report.md`: this report.

## Gate 5 Ollama, attempt 3 (warm model, repeated on request): FAIL, 0/5

- Model preloaded with `keep_alive: 30m`; `ollama ps` showed it resident (486 MB, 100% CPU) before the run. The preload itself took 80 s, which means the model had been unloaded again before it.
- Same test, same 15 s production timeout, same 5/5 rule. Warm-up failed and runs 1 to 5 all failed at 15.0 to 15.0 s (`LLMUnavailableException`). Raw file: `ollama-live-five-run-15s-qwen25-05b-warm-attempt3-results.json`.
- Server log: every request completed with 200 after the client had already cancelled it, at 11.6 s, 15.0 s, 18.0 s, 16.2 s, 18.8 s and 16.3 s. In attempt 2 the same warm requests took 4 to 10 s. The host was under load from other containers (Kubernetes pods running on the same Docker Desktop VM), which is the most likely cause, but this session did not measure CPU contention to prove it.
- The abandoned requests keep generating on the server after the client cancels, so later runs queue behind them. This is a design issue in the router timeout, not only a hardware one.
- Summary of Ollama five-run attempts on 2026-11-30: 2/5 (cold), 4/5 (warm), 0/5 (warm, host loaded). None passes the 5/5 rule. This is a finding for the developer: the 15 s production budget is not met reliably on this hardware.

## Status summary for the cross-session request (2026-11-30)

Checks by name only: `GEMINI_API_KEY`, `OPENCODE_API_KEY`, `OPENROUTER_API_KEY` not set in the shell; `ASSISTANT_API_KEY` set (value not read). Ollama is not installed on the host; it runs in container `vidacruz-e2e-ollama-1` with `qwen2.5:0.5b`, `llama3.2:1b` and `llama3.1:8b`.

| Gate | Status | Reason | Evidence |
|---|---|---|---|
| 4 (static `ollama.*` key) | PASS for the request path; property resolution in a running app NOT RUN | Ollama logs show `POST /api/chat` with `qwen2.5:0.5b`; app not booted | `ollama-live-five-run-15s-qwen25-05b-results.json` and the Ollama server log |
| 5 Ollama | FAIL | 2/5 (cold), 4/5 (warm), 0/5 (warm, host CPU at 100 %) at 15 s | `ollama-live-five-run-15s-qwen25-05b-*.json` (attempts 1, 2, 3) |
| 5 Gemini | NOT RUN | `GEMINI_API_KEY` not set in the session | Existing record: run 46161357217 (5/5 per protocol, 2026-11-28) |
| 5 OpenCode | NOT RUN | `OPENCODE_API_KEY` not set | none |
| 5 OpenRouter | NOT RUN | `OPENROUTER_API_KEY` not set | Prior 429 runs 46161973529 and 46135638832 |
| 6 full spike | NOT RUN | needs app stack and a second working node for failover | none |
| 7 measured cost | NOT RUN (stopped) | adapter does not record token usage; no billing export | `docs/audits/20261129/llm-cost-estimate.md` |
