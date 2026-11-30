# pgvector retrieval load evidence (ADR-04, 2026-11-29/30)

> Local measurement on a developer workstation with Testcontainers. Synthetic corpus only: no patient data, no prompts, no credentials, no environment variables.
> Raw output:
> - Before V7: [`pgvector-load-raw-before-v7.txt`](pgvector-load-raw-before-v7.txt)
> - After V7: [`pgvector-load-raw.txt`](pgvector-load-raw.txt)

## Summary

The first measurement (2026-11-29) failed the p95 gate at 10,000 fragments. The planner chose a sequential scan over out-of-line (TOAST) vectors instead of the HNSW index (finding F-1). Migration `V7__inline_embedding_storage.sql` (2026-11-30) stores the vectors inline. After V7, every corpus size measured meets p95 < 200 ms.

| ADR-04 load gate | Before V7 | After V7 |
|---|---|---|
| p95 < 200 ms at 20 concurrent, seed corpus (3 rows) | 47.1 ms | 36.0 ms |
| Same, 1,003 rows | 41.2 ms (index) | **145.7 ms** (seq scan, see F-1b) |
| Same, 1,503 rows | not measured | 132.1 ms (seq scan) |
| Same, 1,803 rows | not measured | 45.8 ms (index) |
| Same, 2,003 rows | not measured | 32.7 ms (index) |
| Same, 10,003 rows | **3,482.6 ms (seq scan), FAIL** | **53.9 ms (index), pass** |
| Saturation fails fast | Yes: `RejectedExecutionException` in 0.04 ms, but only after **400** queued tasks (F-2) | Unchanged; the 400 queued retrievals now drain in 0.76 s instead of 30 s |
| Saturation visible in metrics | **Not met** (F-3) | Unchanged |
| JDBC pool sized to the scheduler | Pool 5, 4 threads; peak 4 active, 0 waiting (F-4) | Unchanged |

The latency gate now passes for all measured sizes. ADR-04 status is still unchanged (Proposed). Saturation metrics (F-3) remain open, and acceptance is a separate decision under D-ADR-FORMAL.

## How it was measured

- **Test:** [`PgvectorRetrievalLoadTest`](../../../clinical-assistant-service/clinical-assistant-service/src/test/java/com/vidacruz/clinical/integration/PgvectorRetrievalLoadTest.java), tagged `load`.
- **Run:** `./gradlew loadTest` (needs Docker). The default `test` task excludes the `load` tag, and so does `build`. On this workstation it ran from an ASCII-path copy of the service, because Gradle's test executor fails on the accented repository path.
- **Stack under test:** the real `VectorRepository` + `PgvectorVectorStoreAdapter.similaritySearchWithScores`, topK 4 (`PromptRequest.DEFAULT_TOP_K`).
  - Scheduler: `Schedulers.newBoundedElastic(4, 100, "pgvector-jdbc")`, as in `RAGConfiguration.pgvectorJdbcScheduler` with the `application.yaml` values.
  - Pool: `HikariDataSource` with `maximumPoolSize=5`, as in `JdbcConfiguration`.
  - Schema: Flyway `classpath:db/migration` (V3 HNSW `vector_cosine_ops`, V4/V6 seed, V7 inline storage).
- **Queries:** 50 query vectors, embedded up front with `LexicalEmbeddingAdapter(768)`: the 3 spec questions plus 47 synthetic sentences. Embedding is not timed.
- **Synthetic corpus:**
  - 40-token fragments that mix clinical terms with unique synthetic tokens, embedded with the same lexical adapter.
  - Inserted in batches of 500. The 3 seed rows stay, so a "1,000" corpus has 1,003 rows.
  - Before each size: delete the previous synthetic rows and run `VACUUM FULL`, so dead tuples do not inflate the planner's page count.
  - Then drop the HNSW index for the bulk insert, recreate it with the V3 DDL, and run `ANALYZE`.
- **Load shape:** `Flux.flatMap(..., 20)` keeps 20 retrievals in flight.
  - End-to-end latency runs from subscription to result, so it includes the wait in the scheduler queue.
  - JDBC service time is measured inside the repository call.
  - Hikari active and waiting connections are sampled every 1 ms.
- **Iterations:** 200 warm-up and 1,000 measured retrievals per corpus at concurrency 20. The 10,000-row concurrency sweep uses 200 per level. Percentiles are nearest-rank.
- **Assertions:** the test asserts p95 < 200 ms for every size, a rejection past the scheduler capacity, and an immediate rejection (< 50 ms).

### Machine

| Item | Value |
|---|---|
| OS | Windows 11 Pro 10.0.26200, 16 logical CPUs |
| Docker | Docker Desktop, server 29.2.1, WSL2 kernel 6.6.87.2, 16 CPUs and 19.2 GiB for the VM |
| Database | `pgvector/pgvector:pg17` (image `b513c48566e4`), PostgreSQL 17.12, default settings |
| JVM | Java 21.0.8, Gradle 8.14.8 |

These are single-run numbers on a shared workstation. Across the four post-V7 runs, the 1,003-row p95 ranged from 118.6 to 163.3 ms. Treat the figures as orders of magnitude, not a benchmark.

## Latency at 20 concurrent retrievals

### After V7 (current schema)

| Corpus | Plan | End-to-end p50 / p95 / p99 (ms) | JDBC service p50 / p95 / p99 (ms) | Throughput |
|---|---|---|---|---|
| Seed, 3 rows | Seq scan | 18.0 / **36.0** / 46.9 | 3.3 / 8.1 / 10.6 | 953/s |
| 1,003 rows | Seq scan | 75.6 / **145.7** / 191.6 | 15.4 / 29.9 / 41.5 | 236/s |
| 1,503 rows | Seq scan | 88.1 / **132.1** / 149.5 | 17.1 / 27.4 / 30.6 | 213/s |
| 1,803 rows | HNSW index | 30.3 / **45.8** / 57.6 | 5.7 / 10.5 / 13.1 | 631/s |
| 2,003 rows | HNSW index | 23.6 / **32.7** / 37.2 | 4.6 / 6.3 / 8.4 | 826/s |
| 10,003 rows | HNSW index | 36.1 / **53.9** / 59.5 | 6.9 / 12.1 / 14.7 | 524/s |
| 10,003 rows, `enable_seqscan=off` (diagnostic) | HNSW index | 29.1 / 57.8 / 76.3 | 5.6 / 11.5 / 17.8 | 612/s |

With 20 in flight and 4 threads, about 16 retrievals wait in the queue at any moment, so end-to-end latency is roughly 5 times the service time.

10,003 rows, concurrency sweep after V7 (not asserted):

| Concurrency | End-to-end p50 / p95 (ms) | JDBC service p50 (ms) |
|---|---|---|
| 4 | 8.1 / 16.0 | 7.3 |
| 20 | 36.1 / 53.9 | 6.9 |
| 50 | 119.4 / 181.2 | 8.2 |
| 100 | 201.7 / 257.9 | 7.3 |

Throughput is flat at about 400–600 retrievals/s; higher concurrency only adds queue wait. Above about 50 concurrent, p95 passes 200 ms even with the index in use. That limit comes from the 4 scheduler threads, not from the database.

### Before V7 (2026-11-29, vectors TOASTed)

| Corpus | Plan | End-to-end p50 / p95 / p99 (ms) | JDBC service p50 / p95 / p99 (ms) | Throughput |
|---|---|---|---|---|
| Seed, 3 rows | Seq scan | 29.2 / 47.1 / 54.9 | 5.3 / 10.6 / 16.4 | 666/s |
| 1,003 rows | HNSW index | 25.8 / 41.2 / 53.7 | 4.9 / 8.3 / 12.8 | 737/s |
| 10,003 rows | **Seq scan** | 1,612.3 / **3,482.6** / 4,559.2 | 313.6 / 676.9 / 991.2 | 11/s |
| 10,003 rows, `enable_seqscan=off` (diagnostic) | HNSW index | 30.3 / 40.6 / 47.0 | 6.0 / 8.4 / 10.1 | 636/s |

Before V7, the 10,003-row sweep gave these end-to-end p95 values: 612 ms at concurrency 4, 3,483 ms at 20, 4,761 ms at 50 and 7,930 ms at 100.

## Finding F-1: the planner skipped the HNSW index at 10,000 rows (fixed by V7)

Each run records `EXPLAIN (ANALYZE, BUFFERS)` of the exact statement that `VectorRepository.searchSimilarWithScores` sends.

Before V7, at 10,003 rows:

- Storage was heap 525 pages (4.2 MB), TOAST 43 MB and HNSW 39 MB.
- A 768-dimension `vector` is about 3 KB, above the 2 KB TOAST threshold, so the type's default storage kept it out of line.
- The planner costs a sequential scan by heap pages only. It rated the scan at 950, cheaper than the index scan at 1,098.
- In reality the scan read 90,552 buffers and took 367.9 ms. The query evaluates `embedding` three times per row: the distance, the score and `CAST(embedding AS text)`. In a sequential plan that happens for all rows, not just the top 4.

**Fix: `V7__inline_embedding_storage.sql`.** It runs `ALTER TABLE evidence_fragments ALTER COLUMN embedding SET STORAGE PLAIN`, then rewrites the existing rows through a text round trip. `SET STORAGE` only affects values written after it.

- A row is about 3 KB of vector plus metadata, and `content` stays TOAST-able, so it still fits an 8 KB page.
- After V7, the `attstorage` of `embedding` is `p`. At 10,003 rows the heap is 5,002 pages (39 MB) and TOAST is 3.2 MB.
- The planner now estimates the real scan cost and picks the index: 2.0 ms execution, about 1,200 buffers.

Production effect:

- V7 rewrites every row of `evidence_fragments` once, at deploy time.
- With the 3 seed rows, or a corpus of a few thousand, this is negligible.
- `UPDATE` takes row locks, so ingestion should not run during the migration.
- `./gradlew build` with V7 passes: 354 tests, 0 failures.

### F-1b: side effect of V7 on small corpora

With inline vectors, the sequential scan of a small corpus is now costed correctly, and it really is the cheapest plan for one query.

| Corpus | Planner choice | Single query (EXPLAIN ANALYZE) |
|---|---|---|
| 1,003 rows | Seq scan, cost 530 | 11.3 ms |
| 1,503 rows | Seq scan, cost 793 | 13.8 ms |
| 1,803 rows | Index scan, cost 881 | 1.7 ms |
| 2,003 rows | Index scan, cost 892 | 1.4 ms |

The planner switches from scan to index between 1,500 and 1,800 rows. Just below that point, one query takes 11–14 ms, and 15–30 ms of JDBC service time under 4-way concurrency. Queued 5-deep, that gives an end-to-end p95 of 132–163 ms. This passes, but with less margin than the index path: about 50 ms of headroom against 150 ms. Before V7, the 1,003-row corpus used the index (p95 41 ms) because TOAST then made the scan look more expensive.

Options if more margin is wanted. These were not measured, and nothing was changed:

- Lower `random_page_cost` for the retrieval role.
- Restructure the query so the cast and score are computed only for the `LIMIT` rows, In the pre-V7 diagnostic, a `SELECT id` scan took 80 ms against 368 ms for the full select list.

## Finding F-2: saturation fails fast, but only after 400 queued tasks

The test occupies all 4 scheduler threads with blocked tasks, then submits 600 retrievals on the 10,003-row corpus.

| Measure | Before V7 | After V7 |
|---|---|---|
| Accepted (queued) | **400** | **400** |
| Rejected | 200, from submission #401 | 200, from submission #401 |
| Rejection | `RejectedExecutionException: Task capacity of bounded elastic scheduler reached while scheduling 1 tasks (101/100)` | same |
| Time to reject | p50 0.04 ms, max 25.1 ms (first call) | p50 0.03 ms, max 23.4 ms |
| Wait of the 400 accepted after release | p50 15.7 s, max 30.5 s | p50 0.38 s, max 0.76 s |

Reactor's `queuedTaskCap` applies **per backing thread**. The `Schedulers.newBoundedElastic` Javadoc says so, and the measurement confirms it: `101/100` refers to one thread's queue. Production capacity is therefore 4 running + 4 × 100 queued = **404 retrievals**, not 104.

With V7 and the index in use, a full queue drains in under a second, so this depth is no longer harmful in itself. If the query falls back to a slow plan, the same depth means tens of seconds of waiting. `queued-task-cap` is unchanged; lowering it changes overload behaviour in production and is left as a decision.

## Finding F-3: saturation is not visible in metrics (open)

This finding is inferred from code; it was not measured over HTTP.

- No exception handler maps `RejectedExecutionException`. `RAGExceptionHandler` handles only `InvalidPromptException`, `LLMUnavailableException`, `InvalidCitationException` and `InvalidLLMResponseException`.
  - A rejected retrieval therefore reaches the default WebFlux handler as a generic 500.
  - It appears only as `http_server_requests_seconds_count{status="500", exception="RejectedExecutionException"}`.
- The `pgvector-jdbc` scheduler exposes no queue-depth or rejection metric. There is no `Micrometer.timedScheduler`, and `reactor-core-micrometer` is not a dependency.
- The Hikari pool does not show saturation either. `maxPending=0` was measured in every run, because the scheduler limits concurrent JDBC calls to 4, below the pool size of 5. `hikaricp_connections_pending` stays flat while the scheduler queue holds hundreds of requests.

ADR-04's "saturation is visible in metrics" is **not met**. The fix is to instrument the scheduler (queue depth and rejections) and map `RejectedExecutionException` to an explicit 503 with its own counter. This is left as a follow-up.

## Finding F-4: JDBC pool size

- `application.yaml` has no `spring.datasource.hikari.*` key. The pool size is set in code: `JdbcConfiguration.dataSource` calls `setMaximumPoolSize(5)`. Its comment says this leaves one connection for Flyway and bursts above `thread-cap` 4. It is **not** Hikari's default of 10.
- In every run the peak was 4 active connections and 0 threads waiting for one. The pool never limits throughput; the 4-thread scheduler does.
- ADR-04 says "sized to the scheduler thread count", but the implementation uses thread count + 1. This is a minor wording mismatch with no measured effect, and nothing was changed.
- The same scheduler also serves `JdbcClinicalDocumentAdapter` (the document registry). Corpus ingestion therefore competes with retrieval for the 4 threads.

## Why the test is not in the default suite

- A full run takes about 1.5 minutes after V7 and took 4–5 minutes before. It seeds six corpus sizes up to 10,000 rows, rebuilds the HNSW index each time, and runs about 9,000 timed retrievals.
- A latency assertion on shared CI runners would be flaky.
- The `load` tag is excluded from `test` (and so from `build`), and the `loadTest` Gradle task runs it.
- The deterministic fail-fast contract stays in the default suite through `PgvectorVectorStoreTest.saturatedSchedulerFailsFastInsteadOfQueueingWithoutLimit`.
