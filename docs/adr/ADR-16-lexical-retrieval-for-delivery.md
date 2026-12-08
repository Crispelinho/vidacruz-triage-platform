# ADR-16: Lexical retrieval for the delivery; Gemini embeddings with re-ingestion as a deferred improvement

- **Status:** Proposed. Recorded as the retrieval decision for the delivery. Not accepted under D-ADR-FORMAL: the verification gates in [ADR-05](ADR-05-assistant-llm-provider.md) §Gate evidence status remain open.
- **Date:** 2026-11-28
- **Deciders:** developer. The choice to keep lexical retrieval was made by the user; this record restates the decision already recorded in ADR-05 (§Embedding and retrieval parameters, 2026-11-27).
- **Scope:** Retrieval step of the Clinical Assistant RAG pipeline only. It does not change the chat route (ADR-05), the vector store (ADR-04) or the relevance and citation gates (RN-05).

## Context

Retrieval turns the question into a vector, compares it with the indexed fragments, keeps the top-K above a threshold, and passes only those fragments to the LLM. In this system the chain is:

`embed(question) → top-K (k=4) → threshold → LLM → CitationValidator → GroundingCheck`

The technical test requires "RAG with Spring AI or LangChain4j" (quoted in [ADR-05](ADR-05-assistant-llm-provider.md) §Framework). The vector store is free to choose, with an ADR. The chat nodes use Spring AI (ADR-05). The question this ADR answers is which embedding model produces the vectors used by the retrieval step.

Two options were on the table:

- **A. Gemini embeddings (`gemini-embedding-2`, 768 dimensions) with full corpus re-ingestion.** Semantic matching; requires a remote call on every search and a re-embed of the corpus.
- **B. Lexical embedding (`LexicalEmbeddingAdapter`).** Accent-stripped, stopword-filtered stem overlap hashed into 768 dimensions. Deterministic, local, no API key.

## Decision

**For the delivery, keep option B.** The retrieval default is the lexical adapter, selected by `clinical.vector-store.embedding-provider` (`EMBEDDING_PROVIDER`, default `lexical`, `clinical-assistant-service/.../application.yaml:63`). The Spring AI embedding model is disabled (`spring.ai.model.embedding: none`, `application.yaml:28`), so the search path makes no external call.

Reasons:

1. **Determinism.** The same question over the same index gives the same top-K. This makes the RN-05 gates testable offline.
2. **Zero marginal cost.** No per-call embedding charge. The cost of option A has not been measured (see the evidence section).
3. **No external provider in the search path.** `docker compose up` works without keys, and the search path does not depend on a cloud provider's availability or terms.
4. **Compatibility with the seed vectors.** The V4 seed fragments and the V6 lexical vectors stay valid without re-ingestion. Switching to option A requires re-embedding the corpus and recalibrating the threshold ([ADR-05](ADR-05-assistant-llm-provider.md) §Embedding and retrieval parameters).

**Known limitation (measured 2026-11-29).** Lexical matching relies on shared stems with the question, so a paraphrase with no shared roots is missed. `LexicalParaphraseRecallTest` measures this on the seeded corpus with the production adapter and the production threshold (0.20):

| Set | Probes | Retrieved | Missed (fixed notice) | Wrong protocol |
|---|---|---|---|---|
| Canonical wording | 3 | 3 | 0 | 0 |
| Paraphrases (5 per protocol) | 15 | **2** | 12 | **1** |
| Out-of-corpus controls | 4 | — | 4 | 0 |

- **Recall with paraphrases is 2/15 (13 %).** Only the two paraphrases that keep a protocol stem pass: "Hipertensión severa con daño de órgano" (0.218) and "Rehidratación de un niño con pérdida de peso moderada" (0.336). Lay or synonym wording ("presión arterial muy alta", "septicemia", "choque séptico", "bebé deshidratado") scores 0.00–0.17 and gets the fixed notice. Even "Emergencia hipertensiva, cuánto bajar la tensión" misses (0.130). It shares `emerge` and `hipert` with PROTO-001, but the fragment has many other stems, so the overlap is diluted below the threshold.
- **One paraphrase is answered from the wrong protocol.** "Niño con diarrea y vómitos que perdió peso" (PROTO-003 intent) reaches PROTO-002 (sepsis) at 0.204. The cause is hash collisions: stems go into 768 buckets, and `diarre` shares a bucket with `antibi`, and `peso` with `hemocu`, both from PROTO-002. RN-05 cannot catch this. The citation is valid for the fragment that was retrieved, and `GroundingCheck` compares the answer with that same fragment. This is the one case where the lexical choice produces a wrong answer and not just a fixed notice.
- **Out-of-corpus controls stay below the threshold** (maximum 0.085, "Tratamiento de la diabetes tipo 2").

The probe set was written for this measurement. Each probe's outcome was recorded after the first run, so the test characterizes behaviour and is not an acceptance criterion fixed in advance (see condition 2 below). The delivery accepts the miss rate. The wrong-protocol case is a residual risk recorded under Consequences.

The chat route is unchanged and does use Spring AI (ADR-05).

## Comparison A vs B

Derived from the recorded evidence in [ADR-05](ADR-05-assistant-llm-provider.md) and [TST-RAG](../audits/20261127/gemini-embedding-tst-rag-verification.md). The table is not a copy of an external analysis document; no such document is in this repository. "Not recorded" means the repository has no measurement for that cell.

| Criterion | A. Gemini embeddings + re-ingestion | B. Lexical (chosen for delivery) |
|---|---|---|
| Quality with paraphrases | **Not directly comparable.** Measured on the six PROTO probes (PROTO-001, PROTO-002, four PROTO-003), 5 runs each, all 5/5 passing; minimum positive top score 0.7473 against negative query 0.5842 (`gemini-embedding-2`). No paraphrase set was run with this option. | **Measured on different queries.** `SeededCorpusRn05Test`: Q1 ≈ 0.29, Q2 ≈ 0.31 (both retrieve the right protocol above 0.20), Q3 ≤ 0.14 (rejected); two marker-less paraphrases pass the same filter. `LexicalParaphraseRecallTest`: 2/15 paraphrases retrieved, 12 missed, 1 retrieved the wrong protocol (hash collision). The paraphrase set was not run on the Gemini option, so there is no head-to-head result. |
| Spring AI / LangChain4j requirement | Would use Spring AI `EmbeddingModel` or a custom adapter. | Own lexical `EmbeddingProvider`. Updated 2026-12-04: since PR #296 (2026-12-01) retrieval and ingestion also run through Spring AI, with `EmbeddingProviderModel` (an `EmbeddingModel` over this provider) and `SpringAiPgvectorStore` (a `VectorStore`), per [ADR-04](ADR-04-pgvector-jdbc-isolation.md) Option D. Before that, only the chat route (ADR-05) met the framework requirement. |
| Work to switch | Full corpus re-embedding, migration, threshold recalibration (0.20 → 0.65 target) and a repeat of R-06 on the resulting commit. | None; current default. |
| Risk | Remote dependency on every search; terms and availability of the provider; cost not measured. | Recall limited to lexical overlap; hash collisions between unrelated stems can retrieve the wrong protocol (1/15 measured). |
| Determinism | Depends on the remote model version. | Deterministic. |
| Latency | 198–353 ms for embed + search over 30 runs (verification record). | Local; not separately measured in this record. |
| Timeline | Not recorded. | Already implemented. |

## Evidence

- [TST-RAG verification](../audits/20261127/gemini-embedding-tst-rag-verification.md): run 46045071910, 6 probes × 5 runs, all passing, `top-k=4`, separation 0.7473 vs 0.5842, 37 embedding requests, 3,687 input characters.
- [`LexicalParaphraseRecallTest`](../../clinical-assistant-service/clinical-assistant-service/src/test/java/com/vidacruz/clinical/infrastructure/adapters/LexicalParaphraseRecallTest.java): 3 canonical, 15 paraphrase and 4 out-of-corpus probes against the V4 seed corpus, with the production `LexicalEmbeddingAdapter` and threshold 0.20. It runs without Docker or network, and fails if any recorded outcome changes.
- **Cost: not measured.** No billing API was queried.
- Re-embedding was done only in a disposable pgvector test container. Production data was not touched.
- The chat gate on Gemini passed separately (five-run gate, run 46138624850). It does not verify the embedding route.

## Conditions to revisit option A

Option A becomes the default only when all of these are met:

1. **Real billing cost measured** against the billing data of the provider.
2. **A paraphrase test set with an acceptance criterion** fixed before the run (number of probes, pass rule, negative controls). `LexicalParaphraseRecallTest` provides the set and the lexical baseline (2/15). The same probes still have to be run against option A, with the pass rule agreed before that run.
3. **A re-ingestion plan** for production and Azure: full re-embed, migration of stored vectors, and a rollback path to the lexical vectors.
4. **Repeat R-06** (Azure functional checks) on the commit that changes the default.
5. **Framework path:** settled by PR #296 (2026-12-01). Retrieval and ingestion already go through Spring AI `VectorStore` and `EmbeddingModel`, so option A only changes the embedding provider behind that abstraction.

Until then, `EMBEDDING_PROVIDER=gemini` stays an opt-in and the threshold stays 0.20.

## Consequences

- The delivery documents a limitation instead of hiding it: paraphrases without shared stems are not retrieved (measured recall 2/15).
- Residual risk: a question can share colliding stem buckets with an unrelated protocol and get an answer from it (1/15 measured). Option A removes this cause. A cheaper mitigation inside option B would be to compare stems exactly instead of hashing them (a sparse vector or a larger bucket count), but that changes the V6 seed vectors and needs recalibration. It is not done for the delivery.
- The compliance matrix can cite this ADR as the justification for the retrieval choice. Whether that changes a requirement's status is for the compliance audit to decide; this ADR does not change any audit status.
- Option A stays a deferred improvement with explicit conditions, not a rejected option.
