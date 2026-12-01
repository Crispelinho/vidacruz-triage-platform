# ADR-04: Vector store and JDBC isolation for the Clinical Assistant

- **Status:** Proposed, amended 2026-12-01. Not accepted.
  - This amendment replaces the proposed route.
  - Option A, Spring AI's packaged `PgVectorStore`, was the original proposal of 2026-11-25. It was not adopted, and the table below says why.
  - The proposed decision is now **Option D**. Spring AI's `VectorStore` and `EmbeddingModel` abstractions carry retrieval and ingestion. The service implements them over its own pgvector repository, behind reactive domain ports, on a dedicated bounded scheduler. This is the code that runs.
  - The amendment does not accept the ADR. Acceptance still needs the developer's decision, recorded under D-ADR-FORMAL. See the [Amendment record](#amendment-record-2026-12-01).
- **Date:** 2026-11-25. Amended 2026-12-01.
- **Deciders:** developer (pending acceptance of the amended decision)
- **Scope:** the C-06 retrieval path of `POST /asistente/consulta`, and corpus ingestion.
  - This ADR chooses the vector store access model and how blocking work is isolated.
  - It does not choose the LLM or the embedding provider. Those are in ADR-05.
  - It does not define the relevance gate or citation validation (RN-05, R-10, C-06).
- **Related:** DER-06, TC-06, TC-07, TC-11, TC-12, NFR-01, NFR-08, R-03, R-05, G-14, G-15, G-19, CA-G-18, DEC-06, DEC-07, DEC-10, ADR-05, TST-RXN, TST-RAG in [clinical-assistant-service.md](../services/clinical-assistant-service.md) and [requirements.md](../requirements.md)

## Context

The technical brief imposes two requirements on retrieval:
- the RAG must use Spring AI or LangChain4j, and the choice must be documented (TC-06);
- the vector store is free to choose, but an ADR must document it (TC-07).

TC-11 fixes the Spring AI 1.x line, and DER-06 records that its pgvector support is JDBC-based. Spring AI's `VectorStore` and `EmbeddingModel` APIs are synchronous. Calling them on a Netty event-loop thread would violate NFR-01. R-03 rates this as a medium-probability performance risk.

The Assistant database also holds the clinical document registry through R2DBC. An R2DBC pool and a JDBC pool therefore coexist on the same PostgreSQL database. There is no cross-store transaction between the document and vector tables, which makes ingestion idempotency necessary.

Flyway owns the schema (TC-12, G-14). The table layout, the ANN index and the distance metric are defined under G-15 in migrations V3 to V7. The embedding dimension (768) and the embedding provider come from ADR-05: lexical by default, Gemini optional. Changing the embedding model requires re-ingesting the whole corpus. ADR-05 keeps embeddings behind the service's own `EmbeddingProvider` port, which distinguishes query embeddings from document embeddings, as Gemini requires.

In Spring AI 1.1.8, search is text-in. `SearchRequest` carries the query text, and the store embeds that text with its `EmbeddingModel`. `EmbeddingModel.embed(String)` embeds a query and `embed(Document)` embeds a document.

## Decision drivers

- TC-06: Spring AI must carry the RAG pipeline, not just appear as a dependency.
- NFR-01: no blocking call on the request path, demonstrated with BlockHound (TST-RXN).
- A bounded queue: overload fails fast instead of queueing without limit.
- A JDBC pool sized from the scheduler and separate from the R2DBC pool.
- Flyway owns the schema; ingestion is idempotent and off the request path.
- The vector data stays in the Assistant database under DEC-10.
- p95 < 200 ms at 20 concurrent retrievals. Meeting it needs control of the nearest-neighbour SQL (F-1, F-1b).
- No clinical text leaks into telemetry.
- The choice is reversible without rewriting the domain ports.

## Alternatives considered

| Option | Description | Pros | Cons | Status / why not chosen |
|---|---|---|---|---|
| **A. Spring AI's packaged `PgVectorStore` behind a reactive port on a dedicated bounded scheduler** | An adapter calls Spring AI's own `PgVectorStore` inside `Mono.fromCallable(...)` on a bounded elastic scheduler with a separate JDBC pool. Flyway owns the schema. | Uses Spring AI's own SQL and helpers. Small custom surface. | Imposes its own table shape (`id`, `content`, `metadata json`, `embedding`). The citations (RN-05) and idempotency use typed columns (`document_id`, `chunk_index`, `protocol`, `section`, unique on `(document_id, chunk_index)`). Those would move into JSON metadata, which needs a migration and a full re-ingestion. Its nearest-neighbour SQL cannot be changed, and the F-1b fix depended on changing it. It also needs an `EmbeddingModel`, but an adapter over `EmbeddingProvider` solves that. | **Not adopted (amended 2026-12-01).** It was proposed on 2026-11-25 and never implemented. Until this amendment, `PgVectorStoreAutoConfiguration` was excluded so that startup did not require an `EmbeddingModel` (PR #99). Option D keeps the Spring AI abstraction without these costs. |
| **B. Custom R2DBC retrieval adapter with pgvector SQL** | Run `embedding <=> :query` directly through R2DBC. | No JDBC on the request path. One pool. Explicit control of the table and the query. | Needs custom vector serialization and result mapping over R2DBC, and it was never spiked. Spring AI would not carry retrieval, so that step would fail TC-06. | Not chosen. Kept as the escape hatch if JDBC isolation stops meeting the load gate. |
| **C. External vector service** | Move pgvector storage and search to a separate service or a managed vector database. | Removes JDBC from this service. Scales independently. | Adds a network boundary, a second data store and a new failure mode. Conflicts with DEC-10, which keeps vector data with the Assistant. Complicates the Azure perimeter. | Rejected: the boundary is not justified for this scope. |
| **D. Spring AI `VectorStore` and `EmbeddingModel` implemented over the service's own pgvector repository, behind reactive ports on a dedicated bounded scheduler** | `SpringAiPgvectorStore` extends Spring AI's `AbstractObservationVectorStore` over `VectorRepository`, which runs pgvector SQL through `JdbcClient`. `EmbeddingProviderModel` is a Spring AI `EmbeddingModel` over the `EmbeddingProvider` port. `PgvectorVectorStoreAdapter` runs every call on the bounded scheduler. Flyway owns the schema. | Spring AI carries every retrieval and ingestion call, with its observations. Keeps the typed schema, V7 and the tuned SQL. The domain and C-06 depend only on reactive ports. | The repository, the row mapping and the vector text conversion are this service's own code. Embedding now runs on the bounded JDBC thread, which is costly for remote providers (see Consequences). | **Proposed (amended 2026-12-01).** This is the implemented design. |

## Decision

**Proposed: Option D.** This ADR is not yet accepted.

**Domain ports.** The domain depends only on reactive, text-based ports:
- `VectorStore` and `ScoredVectorStore` offer:
  - `add(EvidenceChunk)`: stores a chunk and lets the store embed it;
  - `similaritySearch(String query, int topK)` and `similaritySearchWithScores(String query, int topK)`, which return `Mono`;
  - `save(EvidenceFragment)`: kept only for seeding and migration with precomputed vectors.
- `ClinicalDocumentRepository`: the document registry.

`RAGService`, `RagRetrievalService` and `CorpusIngestionService` no longer compute embeddings. No Spring AI or JDBC type appears in the domain, and the `DomainIsolationTest` allow-list enforces this.

**Spring AI layer (infrastructure).**
- `EmbeddingProviderModel` implements Spring AI's `EmbeddingModel` over the `EmbeddingProvider` port.
  - `embed(String)` is the query embedding: it uses `embedQuery` when the provider is task-aware.
  - `embed(Document)` is the document embedding: it uses `embedDocument`.
  - It blocks on the reactive provider, bounded by `clinical.vector-store.embedding-timeout` (default 10 s).
  - It is the only `EmbeddingModel` bean, because `spring.ai.model.embedding: none` stays set.
- `SpringAiPgvectorStore` extends `AbstractObservationVectorStore`.
  - Search embeds the query through the `EmbeddingModel` and runs `VectorRepository.NEAREST_SQL`. That statement orders and limits in a subquery, and casts and scores only the rows it keeps.
  - Hits are mapped to Spring AI `Document`s with their score and metadata (`document_id`, `chunk_index`, `protocol`, `section`).
  - The similarity threshold is applied. Filter expressions are rejected.
  - `add` embeds documents and upserts them, with the same columns and idempotency as before.
- Observations use `QueryRedactingVectorStoreObservationConvention`. It drops Spring AI's default `db.vector.query.content` key, so the clinician's question never becomes a span attribute.

**Isolation.**
- `PgvectorVectorStoreAdapter` and `JdbcClinicalDocumentAdapter` run every blocking call, embedding and JDBC together, through `BoundedJdbcCalls`. That is `Mono.fromCallable(...).subscribeOn(scheduler)` on one dedicated scheduler.
- The scheduler is `Schedulers.newBoundedElastic(thread-cap, queued-task-cap, "pgvector-jdbc")`.
- `thread-cap` defaults to 4. `queued-task-cap` is 25 per backing thread, so 104 tasks in total.

**Pool.**
- `JdbcConfiguration` declares the JDBC `DataSource` explicitly, because Spring Boot skips JDBC auto-configuration when R2DBC is present (G-14).
- Its Hikari pool is `thread-cap + 1`, derived from the scheduler property.
- The R2DBC pool is separate and has its own limit.

**Schema.**
- Flyway owns the schema: V3 to V7, with an HNSW `vector_cosine_ops` index, `vector(768)`, and `STORAGE PLAIN` from V7.
- The Spring AI pgvector starter is not used. The service depends on `spring-ai-vector-store` only.

**Saturation.**
- A scheduler rejection on retrieval raises `RetrievalCapacityExceededException`.
- It maps to 503 `RETRIEVAL_SATURATED` on `/asistente/consulta` and `/clinical/corpus/retrieve`.
- It is counted in `pgvector.jdbc.scheduler.rejected`, and also as `assistant.answers{outcome="retrieval_saturated"}` on `/asistente/consulta`.
- Queue saturation is a retrieval failure owned by C-06 and G-05. ADR-09 covers only the LLM breaker and timeout.

**Ingestion.**
- Ingestion runs off the request path through `concatMap` over `add`, so it holds at most one scheduler task at a time.
- Re-running it does not duplicate data: documents use `saveIfAbsent`, and chunks use deterministic ids with an upsert.
- It shares the retrieval scheduler. That is safe because it uses one task slot at a time.

## Consequences

- **Positive:**
  - Spring AI now carries every retrieval and ingestion call (TC-06), not only the chat step (ADR-05). Its vector store observations add a span and a timer for each search.
  - NFR-01 is preserved by isolation, and the domain stays free of Spring AI and JDBC types.
  - The service still controls the nearest-neighbour SQL. That control was needed to meet the load gate below 1,800 fragments (F-1b).
  - Saturation is explicit and observable: a 503 with its own code, the `pgvector.jdbc.scheduler.*` metrics and two Prometheus alerts.
- **Negative:**
  - One blocking thread is held for each in-flight retrieval. Past 104 tasks, requests fail fast with 503.
  - The query embedding now runs inside the bounded JDBC task.
    - With the default lexical provider this is CPU-only and negligible. The load figures below include it.
    - With `embedding-provider=gemini`, each retrieval holds one of the 4 threads for the whole Gemini round trip, so retrieval throughput falls as Gemini latency rises.
    - A hung call is cut off by `embedding-timeout` and returns a 500, like any other embedding failure today.
    - This tradeoff is accepted for Gemini mode. It has not been measured with a live key.
  - The repository, the row mapping and the vector text conversion are this service's own code.
  - Each search hit carries its stored vector in `Document` metadata, so that `EvidenceFragment` can be rebuilt unchanged.
- C-01 and DEC-10 keep vector data in the Assistant database. No new store is introduced.
- ADR-05 fixes the embedding provider and the dimension used by the Flyway column and the ANN index.

## Risks and mitigations

- **R-03 (JDBC blocking):** mitigated. Embedding and JDBC are isolated on the bounded scheduler with a bounded queue, and latency is measured (see Verification). TST-RXN passed.
- **R-05 (version drift):** Option D implements Spring AI's `VectorStore`, `AbstractObservationVectorStore`, `EmbeddingModel` and the vector store observation convention, so it is sensitive to Spring AI changes. The BOM is pinned at 1.1.8 in `build.gradle.kts`. `SpringAiPgvectorStoreTest` and `SpringAiPgvectorStoreObservationPrivacyTest` cover the contract.
- **G-14 (startup coexistence):** resolved. `JdbcConfiguration` declares the JDBC `DataSource` explicitly next to the R2DBC `ConnectionFactory`. No Spring AI vector store auto-configuration is on the classpath.
- **G-15 (table layout):** resolved in V3 to V7: columns, the HNSW index, cosine distance, 768 dimensions and inline storage.
- **G-19 (test infrastructure):** resolved. Testcontainers (`pgvector/pgvector:pg17`) is in place, and `blockhound-junit-platform` runs BlockHound for the whole test suite.
- **Telemetry privacy:** Spring AI's default convention would export the query text, and `QueryRedactingVectorStoreObservationConvention` drops it. A test asserts two things: no observation key carries the query, PII or document content, and the default convention would have carried the query.
- **Residual:**
  - The load and saturation figures come from local runs, not from Azure.
  - Gemini-mode retrieval throughput has not been measured.

## Verification

- **TST-RXN:** passed.
  - `blockhound-junit-platform` installs BlockHound for the whole test suite.
  - `BlockHoundNegativeControlTest` proves that the JVM is instrumented.
  - The adapter tests assert that embedding and search both run on the `pgvector-jdbc` thread.
  - `EmbeddingProviderModelTest` asserts that a blocking embed refuses to run on an event-loop thread, and that it times out against a provider that never answers.
- **TST-RAG retrieval subset:**
  - Real pgvector in a Testcontainers PostgreSQL database returns the expected chunks for PROTO-001 and PROTO-002, with the same scores against the calibrated threshold (`SeededCorpusRn05Test`, NFR-17).
  - `SpringAiPgvectorStoreTest` covers ordering, top-K, the threshold, metadata mapping, scores equal to the repository's, idempotent add, delete, rejected filter expressions, and observations.
  - Citation validation itself stays in C-06.
- **Load evidence:** the target was p95 < 200 ms at 20 concurrent retrievals, with saturation failing fast and visible in metrics. Option D meets both locally.
  - Measured with `./gradlew loadTest`: local Testcontainers, a scheduler of 4 threads with 25 queued per thread, and Hikari 5.
  - Details are in [pgvector-load.md](../audits/20261129/pgvector-load.md). The raw output of the Spring AI path is in [pgvector-load-raw-spring-ai.txt](../audits/20261129/pgvector-load-raw-spring-ai.txt).
  - p95 at 20 concurrent retrievals, end to end:
    - "Before" is the `VectorRepository` path after V7 and the query rewrite, measured 2026-11-30.
    - "After" is the Spring AI path with the review fixes, measured 2026-12-01.

    | Corpus | Plan | p95 before | p95 after (Spring AI path) |
    |---|---|---|---|
    | Seed (3 rows) | seq scan | 70.2 ms | 26.1 ms |
    | 1,003 rows | seq scan | 83.3 ms | 29.8 ms |
    | 1,503 rows | seq scan | 62.9 ms | 37.3 ms |
    | 1,803 rows | HNSW index | 43.0 ms | 26.4 ms |
    | 2,003 rows | HNSW index | 42.9 ms | 27.5 ms |
    | 10,003 rows | HNSW index | 48.2 ms | 32.0 ms |

    - The "after" run was on a quieter workstation, so the drop is not a speedup from Spring AI.
    - Two earlier runs of the Spring AI path, before the review fixes, measured p95 between 41.0 and 146.6 ms. All were under 200 ms with 0 rejections.
  - **V7.** Before V7, the 10,003-row corpus failed with p95 3,482.6 ms. The vectors were TOASTed, so the planner underestimated the cost of a sequential scan and skipped the index. V7 sets `embedding` to `STORAGE PLAIN`.
  - **F-1b.** Below about 1,800 rows the planner picks a sequential scan.
    - The old statement cast every row's vector to text and scored it before keeping the top 4, so p95 at 1,503 rows was 132–229 ms and failed in one run.
    - `NEAREST_SQL` now orders and limits in a subquery and projects only the rows it keeps. A same-run A/B at 1,503 rows took p95 from 210 / 254 ms to 66 / 60 ms.
    - The A/B harness was removed when retrieval moved to the Spring AI path. It remains in the `develop` history at `f1f9acd` (PR #263).
  - **Queue cap.** `queued-task-cap` applies **per thread**. It was lowered from 100 to **25** by owner decision on 2026-11-30, after checking that ingestion holds at most one task at a time. Total capacity is 4 + 4 × 25 = 104.
    - Measured on both paths: 100 queued and 200 rejected from submission #101, with rejection in under a millisecond.
    - Thread balancing is best effort, so a burst can be refused slightly below 104.
  - **503 and metrics.**
    - A rejected retrieval returns **503 `RETRIEVAL_SATURATED`** and counts as `assistant.answers{outcome="retrieval_saturated"}`.
    - The scheduler exposes `pgvector.jdbc.scheduler.queued`, `.threads` and `.rejected`. In the saturation scenario they read 100, 4 and +200.
  - **Live Compose run.** Real HTTP load confirmed the saturation in Prometheus and Grafana, and the `PgvectorSchedulerBacklog` and `PgvectorRetrievalSaturated` alerts fired. See [pgvector-saturation-grafana.md](../audits/20261130/pgvector-saturation-grafana.md) (PR #264).
    - That run predates Option D's Spring AI layer.
    - It used `/clinical/corpus/retrieve`. The `retrieval_saturated` series of `/asistente/consulta` was covered by tests, not over HTTP.
  - **Pool.**
    - `hikaricp_connections_pending` stays at 0, so the pool alone could not show this saturation.
    - The JDBC pool is thread cap + 1, so 5 by default. The measured peak was 4 active connections and 0 waiting.
- **Deployment:**
  - `develop` `8dd0bab` is deployed on Azure, with Flyway clean on every service pod and no `FailedScheduling` events. It includes V7, the 25-per-thread cap, the 503, the scheduler metrics and the derived pool size.
  - Option D's Spring AI layer is newer and has not been deployed.
  - See [requirements-reconciliation.md](../audits/20261130/requirements-reconciliation.md).
- The evidence belongs in the `assistant-vector-store-isolation` change of `implementation-roadmap.md` (T-14, T-15).

## Amendment record (2026-12-01)

**What changed.**
- The proposed decision moved from Option A to the new Option D, which describes the code that runs.
- Option A stays in the table as not adopted, with its costs.
- Context, Consequences, Risks and Verification now describe Option D.

**Why.**
- The implementation note of 2026-11-27 recorded that the active adapter was `PgvectorVectorStoreAdapter` over `VectorRepository`, not Spring AI's `PgVectorStore`.
- The acceptance acta of 2026-11-30 blocked ADR-04 on that gap ([adr-acceptance-acta-20261130.md](../audits/20261130/adr-acceptance-acta-20261130.md), item 9).
- On 2026-12-01 the developer asked for two things:
  - amend the ADR to the implemented design;
  - make Spring AI carry retrieval as well as chat (TC-06).
- Option D is the result. The change that amends this ADR also does three things:
  - moves retrieval and ingestion onto Spring AI's `VectorStore` and `EmbeddingModel`;
  - keeps the measured SQL and isolation;
  - re-runs the load test.

**What it does not change.**
- The status stays Proposed. Acceptance needs the developer's explicit decision under D-ADR-FORMAL.
- The acta also lists the six ADRs ahead of ADR-04 in the §3.3 order as open. Whether that order blocks acceptance is for the developer to settle under D-ADR-FORMAL. The acta records ADR-10 and ADR-07 as accepted while ADR-01 was still blocked.

**Superseded wording.**
- The Decision of 2026-11-25 read: "Proposed: Option A. ... `PgVectorRetrievalAdapter` calls the store inside `Mono.fromCallable(...)` on a dedicated bounded elastic scheduler ... The JDBC pool is sized to the scheduler thread count ... Ingestion runs ... on its own scheduler".
- The Decision above replaces that wording. The full previous text is in git history.
