# Estimated LLM inference cost (2026-11-29)

> Metadata-only: counts, prices, statuses and provenance only. No prompt text, answer text, credentials, account identifiers or patient data. Public prices were fetched on 2026-11-29; this is an estimate, not billing evidence.

## Decision recorded

The owner accepted a price-based estimate to close the ADR-05 cost gate for the models that were actually executed: Gemini free tier, OpenRouter `:free` probes and a local Ollama model on owned hardware. A tight token-accounting bound is required only if a paid model is executed. Provider billing verification is **deferred** and tracked separately in issue [#241](https://github.com/Crispelinho/vidacruz-triage-platform/issues/241). ADR-05 and ADR-11 remain `Proposed`; nothing here authorizes promotion or deployment.

## Method

`estimate = Σ (executed usage × published unit price at execution date)`.

Free-tier unit prices are USD 0. No LLM-provider billing API or invoice was queried. Usage counts come from committed artifacts only. Azure infrastructure spend is a separate, already-measured category (PR #235, USD 4.0013) and is not treated as LLM inference cost.

## Public prices used

| Item | Free tier | Paid tier (per 1M tokens) | Source |
|---|---|---|---|
| `gemini-3.5-flash-lite` chat | input and output free of charge | input USD 0.30, output USD 2.50 | [Gemini 3.5 Flash-Lite](https://aistudio.google.com/docs/models/gemini-3.5-flash-lite) |
| `gemini-embedding-2` | text input free of charge | text input USD 0.20 | [Gemini Embedding 2](https://aistudio.google.com/docs/models/gemini-embedding-2) |
| OpenRouter `:free` variants | executed probes returned `cost=0` in API usage metadata | priced providers exist for non-free variants; `max_price=0` prevented paid fallback | [OpenRouter model page](https://openrouter.ai/models/nvidia/nemotron-3.5-lightning:free) |
| Local Ollama `qwen2.5:0.5b` | no vendor per-token price; owned CPU hardware | not applicable | ADR-05 model record |
| OpenCode `glm-5.3` | no live call was authorized; documented docs URL returned 404 | not verified | ADR-05 node record |

## Executed usage and estimate

| Node | Recorded usage (counts only) | Price basis | Estimated vendor charge |
|---|---|---|---:|
| Gemini chat | Independent `usageMetadata` probe: 7 prompt / 1 candidate / 8 total tokens ([R-07 results](../20261127/gemini-chat-r07-results.json)). Five-run gates recorded 15/15 in run 46138624850 and 15/15 in run 46161357217; the Azure record adds 35/35 passing chat runs. Token counts were not recorded for those runs and are not extrapolated. | Free tier, USD 0 per token | USD 0.00 |
| Gemini embeddings | 37 embedding requests and 3,687 input characters after seeding ([TST-RAG results](../20261127/gemini-embedding-tst-rag-results.json)); no per-call token counts recorded. | Free tier, USD 0 per token | USD 0.00 |
| OpenRouter | Four successful probes: prompt tokens 77 / 77 / 72 / 98 and completion tokens 107 / 107 / 122 / 530, each with API `cost=0` ([evaluation results](../20261127/openrouter-provider-evaluation-results.json)). Later gate attempts returned 404 or 429 and produced no successful tokens. | Pinned `:free` variants with `max_price=0`; API `cost=0` | USD 0.00 |
| Ollama | Five successful `qwen2.5:0.5b` calls at 15 s, 1,850–4,591 ms, answer sizes 108–237 characters ([five-run results](ollama-five-run-15s-qwen25-05b-results.json)). | No vendor invoice; owned hardware | USD 0.00 |
| OpenCode | Zero live calls under the standing owner decision. | Not applicable | USD 0.00 |

**Estimated vendor charge attributable to LLM and embedding calls: USD 0.00.**

Adding the separately measured Azure infrastructure spend gives an estimated evaluated spend of USD 4.0013, with no double counting. The Azure figure is infrastructure (VMSS, disks, ACR, public IP), not inference.

## Limits and deferred verification

- This is **not** billing evidence: no provider invoice, quota export or billing API was queried for the LLM nodes. Issue #241 records the deferred check.
- Owned-hardware electricity, free-tier quota opportunity cost and any future paid-tier use are outside this estimate.
- Token counts are missing for the majority of Gemini chat calls; they were not invented or extrapolated from the small independent probe.
- The zero price is conditional on the executed free-tier configuration. If a paid model is introduced, the cost gate requires per-call token counts, the price in effect at execution, and a billing-side bound.
- Google's free-tier terms allow content use for product improvement; OD-16 payload controls are recorded separately and are not changed by this cost estimate.
- ADR-05 and ADR-11 stay `Proposed`; this estimate closes only the cost-evidence item and does not close the runtime, OpenCode, OpenRouter gate or ADR-11 items.
