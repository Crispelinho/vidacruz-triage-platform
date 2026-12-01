# ADR-04: Vector store and JDBC isolation for the Clinical Assistant

- **Status:** Proposed, amended 2026-12-01. Not accepted.
  - The amendment replaces the proposed route. Option A (Spring AI `PgVectorStore`) is the original 2026-11-25 proposal. It was not implemented, and it is now recorded as not adopted.
  - The proposed decision is now Option D: the repository's own `VectorRepository` over `JdbcClient` and pgvector SQL, behind reactive domain ports, on a dedicated bounded scheduler. That is the code that runs.
  - The amendment does not accept the ADR. Acceptance still needs the developer's decision, recorded under D-ADR-FORMAL. See [Amendment record](#amendment-record-2026-12-01).
- **Date:** 2026-11-25. Amended 2026-12-01.
- **Deciders:** developer (pending acceptance of the amended decision)
- **Scope:** the C-06 retrieval path of `POST /asistente/consulta`.
  - This ADR chooses the vector store access model and how the blocking JDBC call is isolated.
  - It does not choose the LLM or embedding provider (ADR-05).
  - It does not define the relevance gate or citation validation (RN-05, R-10, C-06).
- **Related:** DER-06, TC-11, TC-12, NFR-01, NFR-08, R-03, R-05, G-14, G-15, G-19, CA-G-18, DEC-06, DEC-07, DEC-10, ADR-05, TST-RXN, TST-RAG in [clinical-assistant-service.md](../services/clinical-assistant-service.md) and [requirements.md](../requirements.md)

## Context

TC-11 fixes the Spring AI 1.x line, and DER-06 records that its pgvector store is JDBC-based. When this ADR was proposed, the service analysis read the Spring AI `VectorStore` methods (`similaritySearch`, `add`, `delete`) as synchronous, without `Mono` or `Flux`. Calling a blocking JDBC API on a Netty event-loop thread would violate NFR-01. R-03 rates this as a medium-probability performance risk.

The skeleton had an R2DBC stack and a pgvector starter, but no JDBC URL or JDBC driver. The Assistant database also holds the clinical document registry, so two connection pools coexist on the same PostgreSQL database. There is no cross-store transaction between the document and vector tables, which makes ingestion idempotency necessary.

At the time of the proposal the schema owner was undecided: Flyway under TC-12, or Spring AI's table creation at startup (G-14). Flyway owns the schema. The table layout, the ANN index and the distance metric are defined under G-15 in migrations V3 to V7. The embedding dimension (768) and the embedding provider are decided with ADR-05, because changing the embedding model requires re-ingesting the whole corpus.

ADR-05 keeps retrieval embeddings on the service's own `EmbeddingProvider` port and deliberately defines no Spring AI `EmbeddingModel`. Spring AI's `PgVectorStore` requires an `EmbeddingModel`, so `PgVectorStoreAutoConfiguration` is excluded in `application.yaml`. This is the main reason Option A was not implemented.

## Decision drivers

- NFR-01: no blocking call on the request path, demonstrated with BlockHound (TST-RXN).
- A bounded queue: overload fails fast instead of queueing without limit.
- A JDBC pool sized from the scheduler and separate from the R2DBC pool.
- Flyway owns the schema; ingestion is idempotent and off the request path.
- The vector data stays in the Assistant database under DEC-10.
- The choice is reversible without rewriting the domain ports.
- Embeddings come from the `EmbeddingProvider` port chosen under ADR-05, not from a Spring AI `EmbeddingModel`.

## Alternatives considered

| Option | Description | Pros | Cons | Status / why not chosen |
|---|---|---|---|---|
| **A. Spring AI `PgVectorStore` behind a reactive port on a dedicated bounded scheduler** | An adapter calls Spring AI's store inside `Mono.fromCallable(...)` on a bounded elastic scheduler with a separate JDBC pool. Flyway owns the schema. | Keeps the Spring AI abstraction and its ingestion helpers. Satisfies NFR-01 by isolation. Small custom surface. | `PgVectorStore` needs a Spring AI `EmbeddingModel`, which conflicts with the `EmbeddingProvider` port chosen under ADR-05. Its document and metadata model must be mapped to `EvidenceFragment`. It gives no control over the nearest-neighbour SQL. | **Not adopted (amended 2026-12-01).** Proposed on 2026-11-25 but never implemented. Its isolation design (bounded scheduler, separate pool, Flyway-owned schema) is kept in Option D. |
| **B. Custom R2DBC retrieval adapter with pgvector SQL** | Run `embedding <=> :query` directly through R2DBC. | No JDBC on the request path. One pool. Explicit control of the table and the query. | Needs custom vector serialization and result mapping over R2DBC, and was never spiked. | Not chosen. Option D already has the same control over SQL with less custom code. Kept as the escape hatch if JDBC isolation stops meeting the load gate. |
| **C. External vector service** | Move pgvector storage and search to a separate service or a managed vector database. | Removes JDBC from this service. Scales independently. | Adds a network boundary, a second data store and a new failure mode. Conflicts with DEC-10, which keeps vector data with the Assistant. Complicates the Azure perimeter. | Rejected: the boundary is not justified for this scope. |
| **D. Own JDBC repository with pgvector SQL behind reactive ports on a dedicated bounded scheduler** | `VectorRepository` runs pgvector SQL through Spring's `JdbcClient`. `PgvectorVectorStoreAdapter` implements the domain `VectorStore` and `ScoredVectorStore` ports and isolates every call on a bounded scheduler with its own Hikari pool. Flyway owns the schema. | No dependency on a Spring AI `EmbeddingModel`. Full control of the SQL, which the load fix needed (F-1b). Domain and C-06 depend only on reactive ports. Measured and observable. | The repository, the row mapping and the vector text conversion are this service's own code. One blocking thread per in-flight retrieval. | **Proposed (amended 2026-12-01).** This is the implemented design. |

## Decision

**Proposed: Option D.** This ADR is not yet accepted.

**Ports.** The domain depends on reactive ports only:
- `VectorStore` and `ScoredVectorStore`: save, find, delete, `similaritySearch` and `similaritySearchWithScores`, all returning `Mono`.
- `ClinicalDocumentRepository`: the document registry.

Callers pass query embeddings produced by the ADR-05 `EmbeddingProvider`. No Spring AI vector store class appears in the domain or in C-06.

**Adapters.**
- `PgvectorVectorStoreAdapter` and `JdbcClinicalDocumentAdapter` are the JDBC adapters.
- Both run every blocking call through `BoundedJdbcCalls`, which uses `Mono.fromCallable(...).subscribeOn(scheduler)` on one dedicated scheduler.
- The scheduler is `Schedulers.newBoundedElastic(thread-cap, queued-task-cap, "pgvector-jdbc")`. Its settings are `clinical.vector-store.scheduler.thread-cap` (default 4) and `queued-task-cap`, which is 25 per backing thread (104 tasks in total).
- `VectorRepository` runs the nearest-neighbour query through `JdbcClient`. `NEAREST_SQL` orders and limits in a subquery, and casts and scores only the rows it keeps.

**Pool.**
- `JdbcConfiguration` declares the JDBC `DataSource` explicitly, because Spring Boot skips JDBC auto-configuration when R2DBC is present (G-14).
- Its Hikari pool is `thread-cap + 1`, derived from the scheduler property. The R2DBC pool is separate and has its own limit.

**Schema.**
- Flyway owns the schema: V3 to V7, with an HNSW `vector_cosine_ops` index, `vector(768)`, and `STORAGE PLAIN` from V7.
- `PgVectorStoreAutoConfiguration` is excluded, so Spring AI neither creates nor reads the table.

**Saturation.**
- When the scheduler rejects a retrieval call, `RetrievalCapacityExceededException` is raised.
- It maps to 503 `RETRIEVAL_SATURATED` on `/asistente/consulta` and `/clinical/corpus/retrieve`, and is counted in `pgvector.jdbc.scheduler.rejected`. On `/asistente/consulta` it is also counted as `assistant.answers{outcome="retrieval_saturated"}`.
- Queue saturation is a retrieval failure owned by C-06 and G-05. ADR-09 covers only the LLM breaker and timeout.

**Ingestion.**
- Ingestion runs off the request path. It uses `concatMap`, so it holds at most one scheduler task at a time.
- Re-running it does not duplicate documents (`saveIfAbsent`).
- It shares the retrieval scheduler instead of having one of its own. That is safe because it uses only one task slot.

## Consequences

- Positive: NFR-01 is preserved by isolation, and the domain stays free of Spring AI and JDBC types.
- Positive: the service controls the nearest-neighbour SQL. This control was needed to meet the load gate below 1,800 fragments (F-1b).
- Positive: saturation is explicit (a 503 with its own code) and observable (`pgvector.jdbc.scheduler.*`, plus two Prometheus alerts).
- Negative: the design still holds one blocking thread per in-flight retrieval. Past 104 tasks, requests fail fast with 503.
- Negative: the repository, the row mapping and the vector text conversion are owned code. The Spring AI ingestion helpers are not used.
- Negative (follow-up): `spring-ai-starter-vector-store-pgvector` is still declared in `build.gradle.kts`, and the `spring.ai.vectorstore.pgvector.*` keys are still in `application.yaml`, although the auto-configuration is excluded and nothing uses them. Removing both is a separate code change. This amendment does not make it.
- C-01 and DEC-10 keep vector data in the Assistant database; no new store is introduced.
- ADR-05 fixes the embedding provider and dimension used by the Flyway column and the ANN index.

## Risks and mitigations

- **R-03 (JDBC blocking):** mitigated. Calls are isolated on the bounded scheduler with a bounded queue, and latency is measured (see Verification). TST-RXN passed.
- **R-05 (version drift):** the Spring AI BOM is pinned at 1.1.8 in `build.gradle.kts`, not 1.1.1. Option D does not call the Spring AI vector store API, so this ADR does not depend on that version.
- **G-14 (startup coexistence):** resolved. `JdbcConfiguration` declares the JDBC `DataSource` explicitly next to the R2DBC `ConnectionFactory`, and `PgVectorStoreAutoConfiguration` is excluded.
- **G-15 (table layout):** resolved in V3 to V7: columns, HNSW index, cosine distance, 768 dimensions and inline storage. Verifying the Spring AI `VectorStore` signatures is no longer needed, because Option D does not use them.
- **G-19 (test infrastructure):** resolved. Testcontainers (`pgvector/pgvector:pg17`) is in place, and BlockHound runs for the whole test suite through `blockhound-junit-platform`.
- **Residual:** the load and saturation figures come from local runs, not from Azure. Azure runs `develop` `8dd0bab` with these changes, but saturation has not been provoked there.

## Verification

- **TST-RXN:** passed (2026-11-27).
  - `blockhound-junit-platform` installs BlockHound for the whole test suite.
  - `BlockHoundNegativeControlTest` proves that the JVM is instrumented.
  - The pgvector adapter tests and the Testcontainers integration tests pass under BlockHound.
- **TST-RAG retrieval subset:** real pgvector in a Testcontainers PostgreSQL database returns the expected chunks for PROTO-001 and PROTO-002 (`SeededCorpusRn05Test`, NFR-17). `VectorRepositoryTest` covers ordering and top-K. Citation validation itself stays in C-06.
- **Load evidence:** the proposed threshold was p95 < 200 ms at 20 concurrent retrievals, with saturation failing fast and visible in metrics. Both gates are met locally.
  - **Measured 2026-11-29/30** with `./gradlew loadTest`: local Testcontainers, a scheduler of 4 threads with 25 queued per thread, and Hikari 5. Details are in [pgvector-load.md](../audits/20261129/pgvector-load.md).
  - p95 at 20 concurrent retrievals, after `V7__inline_embedding_storage.sql` and the query rewrite:

    | Corpus | p95 | Plan |
    |---|---|---|
    | Seed (3 rows) | 70.2 ms | seq scan |
    | 1,003 rows | 83.3 ms | seq scan |
    | 1,503 rows | 62.9 ms | seq scan |
    | 1,803 rows | 43.0 ms | HNSW index |
    | 2,003 rows | 42.9 ms | HNSW index |
    | 10,003 rows | 48.2 ms | HNSW index |

  - Before V7, the 10,003-row corpus failed with p95 3,482.6 ms. The vectors were TOASTed, so the planner underestimated the cost of a sequential scan and skipped the index. V7 sets `embedding` to `STORAGE PLAIN`.
  - F-1b: below about 1,800 rows the planner picks a sequential scan. The old statement cast every row's vector to text and computed its score before keeping the top 4, so p95 at 1,503 rows was 132–229 ms and failed in one run.
    - `VectorRepository.NEAREST_SQL` now orders and limits in a subquery and projects only the rows kept.
    - Same-run A/B at 1,503 rows: p95 went from 210 / 254 ms to 66 / 60 ms, and a single query from 30.1 to 3.5 ms.
    - The 10,000-row index path did not regress.
  - `queued-task-cap` applies **per thread**. It was lowered from 100 to **25** (owner decision, 2026-11-30, after checking that ingestion holds at most one task at a time), so total capacity is 4 + 4 × 25 = 104.
    - Measured: 100 queued, 200 rejected from submission #101, rejection in 0.04 ms, accepted tasks waited at most 207 ms.
    - Thread balancing is best effort, so a burst can be refused slightly below 104. One run had 1 rejection at 100 concurrent.
  - A rejected retrieval returns **503 `RETRIEVAL_SATURATED`**, through `RetrievalCapacityExceededException`, and counts as `assistant.answers{outcome="retrieval_saturated"}`. This applies on the vector search and on the document-title lookup of the retrieval path.
  - The scheduler exposes `pgvector.jdbc.scheduler.queued`, `.threads` and `.rejected`, covering both JDBC adapters. In the saturation scenario they read 100, 4 and +200.
  - A live Compose run with real HTTP load confirmed the saturation in Prometheus and Grafana, and the `PgvectorSchedulerBacklog` and `PgvectorRetrievalSaturated` alerts fired. See [pgvector-saturation-grafana.md](../audits/20261130/pgvector-saturation-grafana.md) (PR #264).
    - That load used `/clinical/corpus/retrieve`, so the `retrieval_saturated` series of `/asistente/consulta` was covered by tests, not over HTTP.
  - `hikaricp_connections_pending` stays at 0, so the pool alone could not show this saturation.
  - The JDBC pool is thread cap + 1, so 5 by default. `JdbcConfiguration` derives it from `clinical.vector-store.scheduler.thread-cap`, so the pool cannot fall below the thread count when only the thread cap is changed. The measured peak was 4 active connections and 0 waiting.
- **Deployment:** `develop` `8dd0bab`, which includes V7, the 25-per-thread cap, the 503, the scheduler metrics and the derived pool size, is deployed on Azure.
  - Flyway started cleanly on every service pod.
  - There were no `FailedScheduling` events.
  - See [requirements-reconciliation.md](../audits/20261130/requirements-reconciliation.md) and [azure-develop-8dd0bab-stage5-verification.md](../audits/20261130/azure-develop-8dd0bab-stage5-verification.md).
- The evidence belongs in the `assistant-vector-store-isolation` change of `implementation-roadmap.md` (T-14, T-15).

## Amendment record (2026-12-01)

**What changed.**
- The proposed decision moved from Option A to the new Option D, which describes the code that runs.
- Option A is kept in the table as not adopted, with its reason.
- Context, Consequences, Risks and Verification now describe Option D.
- The Verification figures are unchanged, because they were always measured on Option D.

**Why.**
- The 2026-11-27 implementation note already recorded the gap: the active adapter is `PgvectorVectorStoreAdapter` over `VectorRepository` with `JdbcClient`, not Spring AI's `PgVectorStore`.
- The acceptance acta of 2026-11-30 ([adr-acceptance-acta-20261130.md](../audits/20261130/adr-acceptance-acta-20261130.md), item 9) blocked ADR-04 on that gap: the ADR could not be accepted while it proposed a design that was not built and was not the one measured.
- On 2026-12-01 the developer asked for the ADR to be amended to the implemented design.

**What it does not change.**
- The status stays Proposed. Acceptance needs the developer's explicit decision under D-ADR-FORMAL.
- The acta also lists, as open, the six ADRs ahead of ADR-04 in the §3.3 order. Whether that order blocks acceptance is for the developer to settle under D-ADR-FORMAL. The acta records ADR-10 and ADR-07 as accepted while ADR-01 was still blocked.

**Superseded wording.**
- The 2026-11-25 Decision read: "Proposed: Option A. ... `PgVectorRetrievalAdapter` calls the store inside `Mono.fromCallable(...)` on a dedicated bounded elastic scheduler ... The JDBC pool is sized to the scheduler thread count ... Ingestion runs ... on its own scheduler".
- That wording is replaced by the Decision above. The full previous text is in git history.
