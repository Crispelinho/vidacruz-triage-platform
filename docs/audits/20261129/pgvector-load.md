# pgvector retrieval load evidence (ADR-04, 2026-11-29)

> Local measurement on a developer workstation with Testcontainers. Synthetic corpus only: no patient data, no prompts, no credentials, no environment variables. Raw output: [`pgvector-load-raw.txt`](pgvector-load-raw.txt).

## Summary

| ADR-04 load gate | Result |
|---|---|
| p95 < 200 ms at 20 concurrent retrievals, seed corpus (3 rows) | **PASS**: p95 47.1 ms |
| Same, 1,000 synthetic rows (HNSW index used) | **PASS**: p95 41.2 ms |
| Same, 10,000 synthetic rows (production query and planner) | **FAIL**: p95 3,482.6 ms. The planner picks a sequential scan instead of the HNSW index |
| Same, 10,000 rows with the index forced (diagnostic, not a production setting) | p95 40.6 ms |
| Saturation fails fast | **PASS**: `RejectedExecutionException` in 0.04 ms (p50), but only after **400** queued tasks, not 100 |
| Saturation visible in metrics | **NOT MET**: no scheduler metric; the Hikari pool shows nothing; only a generic HTTP 500 (inferred from code) |
| JDBC pool sized to the scheduler thread count | Pool is **5** (code, not YAML) for **4** threads; measured peak 4 active, 0 waiting. No contention |

The ADR-04 load gate is therefore **not met** for a 10,000-fragment corpus. ADR-04 status is unchanged (Proposed). Acceptance is a separate decision under D-ADR-FORMAL.

## How it was measured

- **Test:** [`PgvectorRetrievalLoadTest`](../../../clinical-assistant-service/clinical-assistant-service/src/test/java/com/vidacruz/clinical/integration/PgvectorRetrievalLoadTest.java), tagged `load`.
- **Run:** `./gradlew loadTest`, needs Docker. On this workstation it ran from an ASCII-path copy of the service, because Gradle's test executor fails on the accented repository path. The default `test` task, and so `build`, excludes the `load` tag.
- **Stack under test:** real `VectorRepository` + `PgvectorVectorStoreAdapter.similaritySearchWithScores`, topK 4 (`PromptRequest.DEFAULT_TOP_K`).
  - Scheduler: `Schedulers.newBoundedElastic(4, 100, "pgvector-jdbc")`, as in `RAGConfiguration.pgvectorJdbcScheduler` with `application.yaml` values.
  - Pool: `HikariDataSource` with `maximumPoolSize=5`, as in `JdbcConfiguration`.
  - Schema: Flyway `classpath:db/migration` (V3 HNSW `vector_cosine_ops`, V4/V6 seed).
- **Queries:** 50 query vectors embedded up front with `LexicalEmbeddingAdapter(768)`: the 3 spec questions and 47 synthetic sentences. Embedding is not timed.
- **Synthetic corpus:** 40-token fragments that mix clinical terms with unique synthetic tokens, embedded with the same lexical adapter and inserted in batches of 500.
  - The HNSW index is dropped for the bulk insert and recreated with the V3 DDL, then `ANALYZE` runs.
  - Build time: 0.8 s for 1,000 rows, 19.0 s for 10,000 rows.
  - The 3 seed rows stay in place, so the corpora are 3, 1,003 and 10,003 rows.
- **Load shape:** `Flux.flatMap(..., 20)` keeps 20 retrievals in flight.
  - **End-to-end** latency is timed from subscription to result, so it includes the wait in the scheduler queue.
  - **JDBC service** time is timed inside the repository call.
  - Hikari active and waiting connections are sampled every 1 ms.
- **Iterations:** 200 warm-up and 1,000 measured retrievals per corpus at concurrency 20. The 10,000-row concurrency sweep uses 200 per level. Percentiles are nearest-rank.
- **BlockHound** is on the test classpath, as in the default suite.

### Machine

| Item | Value |
|---|---|
| OS | Windows 11 Pro 10.0.26200, 16 logical CPUs |
| Docker | Docker Desktop, server 29.2.1, WSL2 kernel 6.6.87.2, 16 CPUs and 19.2 GiB for the VM |
| Database | `pgvector/pgvector:pg17` (image `b513c48566e4`), PostgreSQL 17.12, default settings |
| JVM | Java 21.0.8, Gradle 8.14.8 |

These are single-run numbers on a shared workstation. Treat them as orders of magnitude, not as a benchmark.

## Latency at 20 concurrent retrievals

| Corpus | Plan | End-to-end p50 / p95 / p99 (ms) | JDBC service p50 / p95 / p99 (ms) | Throughput |
|---|---|---|---|---|
| Seed, 3 rows | Seq scan (expected) | 29.2 / **47.1** / 54.9 | 5.3 / 10.6 / 16.4 | 666/s |
| 1,003 rows | HNSW index scan | 25.8 / **41.2** / 53.7 | 4.9 / 8.3 / 12.8 | 737/s |
| 10,003 rows | **Seq scan** | 1,612.3 / **3,482.6** / 4,559.2 | 313.6 / 676.9 / 991.2 | 11/s |
| 10,003 rows, `enable_seqscan=off` (diagnostic) | HNSW index scan | 30.3 / **40.6** / 47.0 | 6.0 / 8.4 / 10.1 | 636/s |

With 20 in flight and 4 threads, about 16 retrievals wait in the queue at any moment. End-to-end latency is therefore roughly 5 times the service time. That is acceptable while one query costs about 6 ms.

### 10,000 rows: concurrency sweep (production plan)

| Concurrency | End-to-end p50 / p95 (ms) | JDBC service p50 (ms) |
|---|---|---|
| 4 | 300.2 / 612.5 | 268.5 |
| 20 | 1,612.3 / 3,482.6 | 313.6 |
| 50 | 3,873.8 / 4,761.2 | 327.5 |
| 100 | 7,174.7 / 7,930.2 | 282.2 |

Throughput is flat at 11–14 retrievals/s. Extra concurrency only adds queue wait.

## Finding F-1: the planner skips the HNSW index at 10,000 rows

`EXPLAIN (ANALYZE, BUFFERS)` of the exact statement `VectorRepository.searchSimilarWithScores` sends:

| Corpus | Plan | Estimated cost | Execution | Buffers |
|---|---|---|---|---|
| 1,003 rows | Index Scan `idx_evidence_fragments_embedding` | 51..60 | 1.7 ms | 771 |
| 10,003 rows | Seq Scan + top-N sort | 950 | **367.9 ms** | **90,552** |
| 10,003 rows, `enable_seqscan=off` | Index Scan `idx_evidence_fragments_embedding` | 1,098..1,107 | 9.0 ms | 1,321 |

Storage at 10,003 rows: heap 525 pages (4.2 MB), TOAST 43 MB, HNSW index 39 MB.

A 768-dimension `vector` is about 3 KB, above the 2 KB TOAST threshold, so the embeddings are stored out of line. The planner estimates the sequential scan from the 525 heap pages only, and so rates it cheaper than the index scan (950 against 1,098). In reality the scan reads 90,552 buffers.

The query also evaluates `embedding` three times per row: the `ORDER BY` distance, the `score` expression and `CAST(embedding AS text)`. In the sequential plan this happens for all 10,003 rows, not just the top 4. A first diagnostic `SELECT id ... ORDER BY embedding <=> ...` took 80 ms with 30,534 buffers. The full select list therefore roughly triples the cost of the sequential scan.

Candidate fixes. None of them was measured here, and production code is unchanged:

1. Store vectors inline: `ALTER TABLE evidence_fragments ALTER COLUMN embedding SET STORAGE PLAIN` in a new migration, then rewrite the rows. 3 KB rows fit in an 8 KB page, so the heap page count, and with it the planner estimate, would reflect the real scan cost.
2. Restructure the query so the select list (cast to text, score) is computed only for the `LIMIT` rows. For example, order and limit in a subquery or CTE, then project.
3. Set `SET LOCAL enable_seqscan = off` (or a lower `random_page_cost`) for the retrieval transaction only. This works, as the diagnostic row shows, but it is a planner override, not a fix.

Re-run `./gradlew loadTest` after any of these and update this file.

## Finding F-2: saturation fails fast, but only after 400 queued tasks

The test occupies all 4 scheduler threads with blocked tasks, then submits 600 retrievals on the 10,003-row corpus:

| Measure | Value |
|---|---|
| Accepted (queued) | **400** |
| Rejected | 200, starting exactly at submission #401 |
| Rejection | `RejectedExecutionException: Task capacity of bounded elastic scheduler reached while scheduling 1 tasks (101/100)` |
| Time to reject | p50 0.04 ms, max 25.1 ms (first call) |
| Wait of the 400 accepted retrievals after release | p50 15.7 s, p95 28.7 s, max 30.5 s |

Reactor's `queuedTaskCap` is **per backing thread**. The `Schedulers.newBoundedElastic` Javadoc says so, and the measurement confirms it (`101/100` refers to one thread's queue). Production capacity is 4 running + 4 × 100 queued = **404 retrievals**, not 104.

At the 10,000-row service time, a retrieval that is accepted last waits about 30 s. That is longer than any HTTP client would wait, so "fail fast" only takes effect after the queue is already far too deep. With the index in use (about 6 ms per query), the same depth would mean about 0.6 s.

This is not changed here. Lowering `queued-task-cap` (for example to 25 per thread, 100 in total) is a one-line YAML change, but it changes overload behaviour in production. It should be decided together with F-1.

## Finding F-3: saturation is not visible in metrics

Inferred from code, not measured over HTTP:

- No exception handler maps `RejectedExecutionException`: `RAGExceptionHandler` handles only `InvalidPromptException`, `LLMUnavailableException`, `InvalidCitationException` and `InvalidLLMResponseException`. A rejected retrieval therefore reaches the default WebFlux handler as a generic 500.
- It would appear only as `http_server_requests_seconds_count{status="500", exception="RejectedExecutionException"}`.
- The `pgvector-jdbc` scheduler exposes no queue-depth or rejection metric. The service registers no `Micrometer.timedScheduler`, and `reactor-core-micrometer` is not a dependency.
- The Hikari pool does not show saturation either. Measured `maxPending=0` in every run, because the scheduler caps concurrent JDBC calls at 4, below the pool size of 5. `hikaricp_connections_pending` stays flat while the scheduler queue holds hundreds of requests.

ADR-04's "saturation is visible in metrics" is therefore **not met**. The fix is to instrument the scheduler (queue depth and rejections) and to map `RejectedExecutionException` to an explicit 503 with its own counter. This is left as a follow-up.

## Finding F-4: JDBC pool size

- There is no `spring.datasource.hikari.*` key in `application.yaml`. The pool is set in code: `JdbcConfiguration.dataSource` calls `setMaximumPoolSize(5)`. Its comment says the value leaves one connection for Flyway and bursts above `thread-cap` 4. It is **not** Hikari's default of 10.
- Measured in every run: peak 4 active connections, 0 threads waiting for a connection. The pool never limits throughput; the 4-thread scheduler does.
- ADR-04 says the pool is "sized to the scheduler thread count". The implementation is thread count + 1. This is a minor wording mismatch with no measured effect, so no change was made.
- The same scheduler also serves `JdbcClinicalDocumentAdapter` (document registry), so corpus ingestion competes with retrieval for the 4 threads.

## Why the test is not in the default suite

- Seeding 10,000 rows, rebuilding the HNSW index and running about 3,000 timed retrievals at 11/s takes about 4–5 minutes. The first run, with 2,000 iterations and a full sweep, took 19 minutes.
- A latency assertion on shared CI runners would be flaky.
- The `load` tag is excluded from `test` (and therefore from `build`), and the new `loadTest` Gradle task runs it.
- The deterministic fail-fast contract stays in the default suite through `PgvectorVectorStoreTest.saturatedSchedulerFailsFastInsteadOfQueueingWithoutLimit`.
- `tenThousandFragmentCorpusMeetsTheP95Target` fails today by design. It is the ADR-04 gate, and it records F-1 until F-1 is fixed.
