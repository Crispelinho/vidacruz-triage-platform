# ADR-04: Vector store and JDBC isolation for the Clinical Assistant

- **Status:** Proposed. Not accepted. Option A is the proposed route. Implementation note (2026-11-27): the active adapter is `PgvectorVectorStoreAdapter` over the repository's own `VectorRepository` with `JdbcClient`, Flyway owns the schema (V3/V4/V6) and TST-RXN passed; reconciling that implementation with Option A requires a decision, so this ADR is not promoted. Load note (2026-11-30):
  - The p95 latency gate is met for every measured corpus size, from 3 to 10,000 fragments. Two changes got it there: V7 stores the vectors inline, and the nearest-neighbour query computes its projection only on the `LIMIT` rows.
  - Saturation returns a 503 `RETRIEVAL_SATURATED` and is visible in the `pgvector.jdbc.scheduler.*` metrics.
  - The queue is capped at 25 tasks per thread, 104 in total. See [Verification](#verification) and [pgvector-load.md](../audits/20261129/pgvector-load.md).
- **Date:** 2026-11-25
- **Deciders:** developer (pending)
- **Scope:** C-06 retrieval path of `POST /asistente/consulta`. This ADR chooses the vector store access model and how the blocking JDBC call is isolated. It does not choose the LLM or embedding provider (ADR-05), and it does not define the relevance gate or citation validation (RN-05, R-10, C-06).
- **Related:** DER-06, TC-11, TC-12, NFR-01, NFR-08, R-03, G-14, G-15, G-19, CA-G-18, DEC-06, DEC-07, ADR-05, TST-RXN, TST-RAG in [clinical-assistant-service.md](../services/clinical-assistant-service.md) and [requirements.md](../requirements.md)

## Context

TC-11 fixes the Spring AI 1.x line, and DER-06 records that its pgvector store is JDBC-based. The service analysis reads the 1.1.1 `VectorStore` methods (`similaritySearch`, `add`, `delete`) as synchronous, without `Mono` or `Flux`; the API signatures must still be verified against the pinned artifacts in the spike. Calling them on a Netty event-loop thread would violate NFR-01. R-03 rates this as a medium-probability performance risk.

The skeleton has an R2DBC stack and a pgvector starter, but no JDBC URL or JDBC driver. The Assistant database also holds `DocumentoClinico` through R2DBC, so two connection pools would coexist on the same PostgreSQL database. There is no cross-store transaction between the document and vector tables, which makes ingestion idempotency necessary.

At the time of this proposal the schema owner was undecided: Flyway under TC-12 or Spring AI's table creation at startup (G-14). The implementation note in the status line records the later outcome: Flyway owns the schema. The table layout, metadata keys and ANN index type were defined under G-15 in migrations V3/V4/V6. The embedding dimension and distance metric are decided jointly with ADR-05, because changing the embedding model later requires re-ingesting the whole corpus.

## Decision drivers

- NFR-01: no blocking call on the request path, demonstrated with BlockHound (TST-RXN).
- A bounded queue: overload fails fast instead of queueing without limit.
- A JDBC pool sized independently from the R2DBC pool.
- Flyway owns the schema; ingestion is idempotent and off the request path.
- The vector data stays in the Assistant database under DEC-10.
- The choice is reversible without rewriting the domain port.

## Alternatives considered

| Option | Description | Pros | Cons | Status / why not chosen |
|---|---|---|---|---|
| **A. Spring AI `PgVectorStore` behind a reactive port on a dedicated bounded scheduler** | The domain depends on `Mono<List<RetrievedChunk>>`; an adapter calls the store inside `Mono.fromCallable(...)` on a dedicated bounded elastic scheduler with a separate JDBC pool if the pinned API is synchronous; Flyway owns the schema, and Spring AI auto-creation is the rejected counterpart under TC-12 | Keeps the Spring AI abstraction and ingestion helpers; satisfies NFR-01 by isolation; small custom surface | One blocking thread per in-flight retrieval; pool and queue sizing must be measured; needs mapping between Spring AI's table and `FragmentoDocumental` | **Proposed**, not rejected. Acceptance depends on the spike and BlockHound evidence |
| **B. Custom R2DBC retrieval adapter with pgvector SQL** | Run `embedding <=> :query` directly through R2DBC against the `FragmentoDocumental` table | No JDBC on the request path; one pool; explicit control of table and query | Loses the Spring AI store abstraction and ingestion helpers; requires custom vector serialization and result mapping; more code to maintain | Kept as the escape hatch if the spike fails. Not selected now because the cost is higher than isolating the existing store |
| **C. External vector service** | Move pgvector storage and search to a separate service or managed vector database | Removes JDBC from this service entirely; independent scaling | Adds a network boundary, a second data store and a new failure mode; conflicts with DEC-10, which keeps vector data with the Assistant, and complicates the Azure perimeter | Rejected: the boundary is not justified for this scope |

## Decision

**Proposed: Option A.** The retrieval port has a reactive signature, for example `Mono<List<RetrievedChunk>> retrieve(String query, int k)`. `PgVectorRetrievalAdapter` calls the store inside `Mono.fromCallable(...)` on a dedicated bounded elastic scheduler named for pgvector JDBC if the pinned API is synchronous; the spike verifies the signature before implementation. The JDBC pool is sized to the scheduler thread count and is monitored separately from the R2DBC pool. Flyway owns the schema; Spring AI table auto-creation is disabled; the table is mapped to `FragmentoDocumental` with the column names, metadata keys and ANN index defined under G-15. Ingestion runs at startup or as an operator action on its own scheduler, and re-running it must not duplicate chunks. The embedding model and its dimension come from ADR-05; the ANN index type and distance metric are defined here together with that dimension under G-15. Queue saturation is a retrieval failure owned by C-06 and G-05; ADR-09 covers only the LLM breaker and timeout. This is a proposal, not an accepted decision.

## Consequences

- Positive: NFR-01 is preserved without rewriting the domain around a synchronous API; the Spring AI ingestion helpers remain available.
- Negative: the design still consumes one blocking thread per retrieval. Under load the queue fills and requests fail, so the failure behavior must be explicit.
- C-06 depends only on the reactive retrieval port, not on Spring AI classes.
- C-01 and DEC-10 keep vector data in the Assistant database; no new store is introduced.
- ADR-05 fixes the embedding dimension used by the Flyway column and the ANN index.
- Retrieval failure responses stay with C-06 and G-05; ADR-09 owns only the LLM breaker and timeout.

## Risks and mitigations

- **R-03 (JDBC blocking):** isolate on the bounded scheduler, keep the queue bounded, and measure latency. Residual risk remains until TST-RXN passes.
- **R-05 (version drift):** pin Spring AI 1.1.1 under DEC-12 and verify compatibility before the first build (CA-G-18).
- **G-14 (startup coexistence):** spike the R2DBC and JDBC auto-configuration on the same database before implementation.
- **G-15 (table layout):** define columns, metadata keys, ANN index and distance metric in the migration, and verify the `VectorStore` signatures against the pinned 1.1.1 artifacts.
- **G-19 (test infrastructure):** add Testcontainers and BlockHound before the verification tests can run.

## Verification

- **TST-RXN positive:** retrieval through the adapter passes BlockHound on the request path.
- **TST-RXN negative:** if the pinned API is synchronous, a direct `VectorStore` call from a reactor thread fails the test.
- **TST-RAG retrieval subset:** real pgvector in a Testcontainers PostgreSQL database returns the expected chunks for PROTO-001 and PROTO-002 (NFR-17); citation validation itself stays in C-06.
- **Load evidence:** the bounded queue and separate JDBC pool are measured against the proposed threshold p95 < 200 ms at 20 concurrent retrievals, to be confirmed in T-14; saturation fails fast and is visible in metrics.
  - **Measured 2026-11-29/30** with `./gradlew loadTest` (local Testcontainers, scheduler 4 threads with 25 queued per thread, Hikari 5). Details are in [pgvector-load.md](../audits/20261129/pgvector-load.md).
    - The latency and saturation gates are met.
    - The status is unchanged.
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
  - `hikaricp_connections_pending` stays at 0, so the pool alone could not show this saturation.
  - The JDBC pool is thread cap + 1, so 5 by default. `JdbcConfiguration` derives it from `clinical.vector-store.scheduler.thread-cap`, so the pool cannot fall below the thread count when only the thread cap is changed. The measured peak was 4 active connections and 0 waiting.
- The evidence belongs in the `assistant-vector-store-isolation` change of `implementation-roadmap.md` (T-14, T-15).
