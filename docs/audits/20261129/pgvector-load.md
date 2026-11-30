# pgvector retrieval load evidence (ADR-04, 2026-11-29/30)

> Local measurements on a developer workstation with Testcontainers. Synthetic corpus only: no patient data, no prompts, no credentials, no environment variables.
>
> Raw output:
> - Before V7: [`pgvector-load-raw-before-v7.txt`](pgvector-load-raw-before-v7.txt)
> - Current schema and metrics: [`pgvector-load-raw.txt`](pgvector-load-raw.txt)

## Summary

The first measurement (2026-11-29) failed the p95 gate at 10,000 fragments. The planner chose a sequential scan over out-of-line (TOAST) vectors instead of the HNSW index (finding F-1). Migration `V7__inline_embedding_storage.sql` stores the vectors inline, and after it every measured corpus size meets p95 < 200 ms. Saturation is now visible in metrics: a 503 `RETRIEVAL_SATURATED` response, scheduler gauges and rejection counters (F-3).

| ADR-04 load gate | Before V7 | Current (V7 + F-3) |
|---|---|---|
| p95 < 200 ms at 20 concurrent, seed corpus (3 rows) | 47.1 ms | 53.5 ms |
| Same, 1,003 rows | 41.2 ms (index) | 125.9 ms (seq scan, see F-1b) |
| Same, 1,503 rows | not measured | **177.0 ms** (seq scan, smallest margin) |
| Same, 1,803 rows | not measured | 38.3 ms (index) |
| Same, 2,003 rows | not measured | 34.0 ms (index) |
| Same, 10,003 rows | **3,482.6 ms (seq scan), FAIL** | 40.4 ms (index) |
| Saturation fails fast | Yes, with a raw `RejectedExecutionException` (generic 500), but only after **400** queued tasks (F-2) | Yes. HTTP **503 `RETRIEVAL_SATURATED`**; the 400-task depth is unchanged |
| Saturation visible in metrics | **Not met** | **Met**: `pgvector.jdbc.scheduler.{queued,threads,rejected}` and `assistant.answers{outcome="retrieval_saturated"}` |
| JDBC pool sized to the scheduler | Pool 5, 4 threads; peak 4 active, 0 waiting (F-4) | Unchanged |

ADR-04 status is unchanged (Proposed). Acceptance is a separate decision under D-ADR-FORMAL.

## How it was measured

**Test and run.**
- The test is [`PgvectorRetrievalLoadTest`](../../../clinical-assistant-service/clinical-assistant-service/src/test/java/com/vidacruz/clinical/integration/PgvectorRetrievalLoadTest.java), tagged `load`.
- It runs with `./gradlew loadTest` and needs Docker. The default `test` task, and so `build`, excludes the `load` tag.
- On this workstation it ran from an ASCII-path copy of the service, because Gradle's test executor fails on the accented repository path.

**Stack under test.**
- The real `VectorRepository` and `PgvectorVectorStoreAdapter.similaritySearchWithScores`, with topK 4 (`PromptRequest.DEFAULT_TOP_K`).
- Scheduler: `Schedulers.newBoundedElastic(4, 100, "pgvector-jdbc")`, as built by `RAGConfiguration.pgvectorJdbcScheduler` from the `application.yaml` values.
- Pool: `HikariDataSource` with `maximumPoolSize=5`, as in `JdbcConfiguration`.
- Schema: Flyway `classpath:db/migration`, covering V3 (HNSW `vector_cosine_ops`), V4/V6 (seed) and V7 (inline storage).
- Metrics: `PgvectorSchedulerMetrics` on a `SimpleMeterRegistry`.

**Queries.** 50 query vectors, embedded up front with `LexicalEmbeddingAdapter(768)`: the 3 spec questions plus 47 synthetic sentences. Embedding is not timed.

**Synthetic corpus.**
- 40-token fragments that mix clinical terms with unique synthetic tokens, embedded with the same lexical adapter and inserted in batches of 500.
- The 3 seed rows stay, so the "1,000" corpus has 1,003 rows.
- Before each size, the previous synthetic rows are deleted and `VACUUM FULL` runs, so dead tuples do not inflate the planner's page count.
- The HNSW index is dropped for the bulk insert and recreated with the V3 DDL, then `ANALYZE` runs.

**Load shape.**
- `Flux.flatMap(..., 20)` keeps 20 retrievals in flight.
- End-to-end latency runs from subscription to result, so it includes the wait in the scheduler queue.
- JDBC service time is measured inside the repository call.
- Hikari active and waiting connections are sampled every 1 ms.

**Iterations.**
- 200 warm-up and 1,000 measured retrievals per corpus at concurrency 20.
- The 10,000-row concurrency sweep uses 200 per level.
- Percentiles are nearest-rank.

**Assertions.**
- p95 < 200 ms for every size.
- A rejection past the scheduler capacity, and an immediate one (< 50 ms).
- Queue gauge = accepted backlog, threads gauge = 4, rejection counter = number of rejections, and a queue gauge back at 0 after the queue drains.

### Machine

| Item | Value |
|---|---|
| OS | Windows 11 Pro 10.0.26200, 16 logical CPUs |
| Docker | Docker Desktop, server 29.2.1, WSL2 kernel 6.6.87.2, 16 CPUs and 19.2 GiB for the VM |
| Database | `pgvector/pgvector:pg17` (image `b513c48566e4`), PostgreSQL 17.12, default settings |
| JVM | Java 21.0.8, Gradle 8.14.8 |

Each figure comes from one run on a shared workstation. Across four post-V7 runs, the 1,003-row p95 ranged from 118.6 to 163.3 ms. The 1,503-row p95 was 132.1 ms in one run and 177.0 ms in another. Read the figures as orders of magnitude, not as a benchmark.

## Latency at 20 concurrent retrievals

### Current schema (V7)

| Corpus | Plan | End-to-end p50 / p95 / p99 (ms) | JDBC service p50 / p95 / p99 (ms) | Throughput |
|---|---|---|---|---|
| Seed, 3 rows | Seq scan | 21.4 / **53.5** / 92.3 | 3.8 / 9.8 / 23.5 | 789/s |
| 1,003 rows | Seq scan | 81.1 / **125.9** / 163.0 | 16.1 / 25.7 / 36.3 | 233/s |
| 1,503 rows | Seq scan | 108.1 / **177.0** / 215.4 | 22.4 / 35.8 / 43.5 | 173/s |
| 1,803 rows | HNSW index | 23.4 / **38.3** / 48.0 | 4.6 / 7.7 / 11.5 | 796/s |
| 2,003 rows | HNSW index | 24.1 / **34.0** / 40.3 | 4.8 / 6.8 / 9.0 | 800/s |
| 10,003 rows | HNSW index | 29.5 / **40.4** / 44.9 | 5.7 / 8.3 / 10.1 | 665/s |
| 10,003 rows, `enable_seqscan=off` (diagnostic) | HNSW index | 28.8 / 40.9 / 46.4 | 5.6 / 7.9 / 12.2 | 674/s |

With 20 retrievals in flight and 4 threads, about 16 retrievals wait in the queue at any moment. End-to-end latency is therefore roughly 5 times the service time.

Concurrency sweep at 10,003 rows on the current schema (not asserted):

| Concurrency | End-to-end p50 / p95 (ms) | JDBC service p50 (ms) |
|---|---|---|
| 4 | 6.6 / 13.1 | 6.2 |
| 20 | 29.5 / 40.4 | 5.7 |
| 50 | 80.1 / 94.8 | 6.2 |
| 100 | 128.7 / 139.0 | 5.3 |

Throughput stays at about 500–700 retrievals/s whatever the concurrency, so extra concurrency only adds queue wait. In an earlier post-V7 run, p95 reached 257.9 ms at concurrency 100. The ceiling is the 4 scheduler threads, not the database.

### Before V7 (2026-11-29, vectors TOASTed)

| Corpus | Plan | End-to-end p50 / p95 / p99 (ms) | JDBC service p50 / p95 / p99 (ms) | Throughput |
|---|---|---|---|---|
| Seed, 3 rows | Seq scan | 29.2 / 47.1 / 54.9 | 5.3 / 10.6 / 16.4 | 666/s |
| 1,003 rows | HNSW index | 25.8 / 41.2 / 53.7 | 4.9 / 8.3 / 12.8 | 737/s |
| 10,003 rows | **Seq scan** | 1,612.3 / **3,482.6** / 4,559.2 | 313.6 / 676.9 / 991.2 | 11/s |
| 10,003 rows, `enable_seqscan=off` (diagnostic) | HNSW index | 30.3 / 40.6 / 47.0 | 6.0 / 8.4 / 10.1 | 636/s |

In the same 10,003-row corpus, the pre-V7 sweep gave these end-to-end p95 values: 612 ms at concurrency 4, 3,483 ms at 20, 4,761 ms at 50 and 7,930 ms at 100.

## Finding F-1: the planner skipped the HNSW index at 10,000 rows (fixed by V7)

Each run records `EXPLAIN (ANALYZE, BUFFERS)` of the exact statement that `VectorRepository.searchSimilarWithScores` sends.

**Before V7, at 10,003 rows:**
- Storage was 525 heap pages (4.2 MB), 43 MB of TOAST and a 39 MB HNSW index.
- A 768-dimension `vector` takes about 3 KB, above the 2 KB TOAST threshold, so the type's default storage kept it out of line.
- The planner costs a sequential scan by heap pages only. It rated the scan at 950, cheaper than the index at 1,098.
- The real scan read 90,552 buffers and took 367.9 ms.
- The query evaluates `embedding` three times per row: the distance, the score and `CAST(embedding AS text)`. In a sequential plan this happens for every row, not only the top 4.

**The fix, `V7__inline_embedding_storage.sql`:**
- `ALTER TABLE evidence_fragments ALTER COLUMN embedding SET STORAGE PLAIN`.
- The existing rows are rewritten through a text round trip, because `SET STORAGE` only affects values written after it.
- A row is about 3 KB of vector plus metadata, and `content` can still be TOASTed, so a row fits an 8 KB page.

**After V7:**
- `embedding` has `attstorage = p`.
- At 10,003 rows the heap is 5,002 pages (39 MB) and TOAST is 3.2 MB.
- The planner sees the real scan cost and picks the index: 3.0 ms to execute.

**Production effect:**
- V7 rewrites every row of `evidence_fragments` once, at deploy time. With the 3 seed rows, or a corpus of a few thousand rows, this is negligible.
- `UPDATE` takes row locks, so ingestion should not run during the migration.

### F-1b: side effect of V7 on small corpora

With the vectors inline, the sequential scan of a small corpus is costed correctly, and for a single query it really is the cheapest plan.

| Corpus | Planner choice | Single query (EXPLAIN ANALYZE) |
|---|---|---|
| 1,003 rows | Seq scan, cost 530 | 10.3 ms |
| 1,503 rows | Seq scan, cost 793 | 13.2 ms |
| 1,803 rows | Index scan, cost 881 | 1.3 ms |
| 2,003 rows | Index scan, cost 892 | 1.9 ms |

The planner switches from the sequential scan to the index between 1,500 and 1,800 rows.

- Just below that point, one query takes 10–13 ms. Under 4-way concurrency the JDBC service time is 16–36 ms.
- With the queue 5 deep, end-to-end p95 measured 118–177 ms across runs.
- That passes, but the margin is thin: **23 ms** in the worst run, at 1,503 rows.
- Before V7, 1,003 rows used the index (41 ms) because TOAST then made the scan look more expensive.

**Query rewrite (candidate fix 2 of the first measurement): not done.** It would compute the cast and the score only for the `LIMIT` rows. In the pre-V7 diagnostic, a `SELECT id` scan took 80 ms against 368 ms for the full select list. Two reasons for not doing it:
- With V7 the 10,000-row case already uses the index, and its select list is evaluated for 4 rows only.
- Its benefit on the small-corpus scan was not measured here.

It remains the first option if the 1,500-row margin needs to grow. Lowering `random_page_cost` for the retrieval role, so the index is chosen earlier, is the alternative. Neither was measured.

## Finding F-2: saturation fails fast, but only after 400 queued tasks

The test occupies all 4 scheduler threads with blocked tasks, then submits 600 retrievals on the 10,003-row corpus.

| Measure | Before V7 | Current |
|---|---|---|
| Accepted (queued) | **400** | **400** |
| Rejected | 200, from submission #401 | 200, from submission #401 |
| Error surfaced by the adapter | raw `RejectedExecutionException` | `RetrievalCapacityExceededException` caused by `RejectedExecutionException: Task capacity of bounded elastic scheduler reached while scheduling 1 tasks (101/100)` |
| Time to reject | p50 0.04 ms, max 25.1 ms (first call) | p50 0.10 ms, max 20.3 ms |
| Wait of the 400 accepted after release | p50 15.7 s, max 30.5 s | p50 0.44 s, max 0.83 s |

Reactor's `queuedTaskCap` is **per backing thread**. The `Schedulers.newBoundedElastic` Javadoc says so, and the measurement confirms it: `101/100` refers to one thread's queue. Production capacity is therefore 4 running plus 4 × 100 queued, **404 retrievals**, not 104.

With V7 and the index in use, a full queue drains in under a second. If the query falls back to a slow plan, the same depth means tens of seconds of waiting. **`queued-task-cap` is deliberately unchanged:** lowering it changes overload behaviour in production, and that decision stays with the owner.

## Finding F-3: saturation visibility (fixed)

**Before.**
- `RAGExceptionHandler` did not map `RejectedExecutionException`, so a rejected retrieval became a generic 500.
- The scheduler exposed no metric.
- `hikaricp_connections_pending` stayed at 0, because the scheduler caps concurrent JDBC calls at 4, below the pool size of 5. The pool cannot show this saturation.

**Now.**

1. **Domain error.**
   - `PgvectorVectorStoreAdapter` translates `RejectedExecutionException` into `RetrievalCapacityExceededException` on the two retrieval methods (`similaritySearch`, `similaritySearchWithScores`).
   - CRUD methods keep the raw exception, but every rejection, on any adapter method, is reported to the rejection listener.
2. **HTTP 503.**
   - `RAGExceptionHandler` (consultation) and `CorpusExceptionHandler` (`/clinical/corpus/retrieve`) answer `503` with the standard error body.
   - Body: `{"code":"RETRIEVAL_SATURATED","message":"El asistente está saturado temporalmente; intente de nuevo","correlationId":"…"}`.
   - The consultation handler also increments `assistant.answers{outcome="retrieval_saturated"}`. That counter is pre-registered at zero like the other outcomes, and it is separate from `outcome="unavailable"`, which means the LLM is down.
   - ADR-09 records that the retrieval error code is undefined (G-05) and must not be conflated with `LLM_UNAVAILABLE`. `RETRIEVAL_SATURATED` is a distinct code that covers only scheduler saturation. Other retrieval failures, such as a database error, are still unmapped. ADR-09 was not edited.
3. **Scheduler metrics** (`PgvectorSchedulerMetrics`, registered for `clinical.vector-store.mode=pgvector`):

   | Meter | Prometheus name | Meaning |
   |---|---|---|
   | `pgvector.jdbc.scheduler.queued` (gauge) | `pgvector_jdbc_scheduler_queued` | Tasks waiting for a thread, summed over the backing threads |
   | `pgvector.jdbc.scheduler.threads` (gauge) | `pgvector_jdbc_scheduler_threads` | Backing threads currently created (≤ 4) |
   | `pgvector.jdbc.scheduler.rejected` (counter) | `pgvector_jdbc_scheduler_rejected_total` | Tasks refused because a thread's queue was full |

   - The gauges read Reactor's public `Scannable` view: `inners()` with `Attr.BUFFERED`, which is each thread's queue size. They are evaluated only on scrape, so the request path pays nothing.
   - The counter is incremented only on rejection.
   - The queue-depth gauge covers the whole scheduler, including `JdbcClinicalDocumentAdapter`. The rejection counter covers the vector store adapter's calls.
   - `reactor-core-micrometer` (`Micrometer.timedScheduler`) is BOM-managed (reactor-bom 2024.0.11, through Spring Boot). It was not used, to avoid a new dependency and a per-task wrapping cost.

**Measured in the saturation scenario**, read while the queue was full:

```
[pgvector-load] saturation metrics pgvector.jdbc.scheduler.queued=400 pgvector.jdbc.scheduler.threads=4 pgvector.jdbc.scheduler.rejected=200
```

The test asserts that `queued` equals the 400 accepted tasks, `threads` equals 4, `rejected` equals the 200 rejections, and `queued` returns to 0 after the queue drains.

**Default-suite tests:**
- `RAGControllerTest.saturatedRetrievalIsA503WithItsOwnCodeCorrelationIdAndCounter`
- `CorpusControllerTest.saturatedRetrievalIsA503WithTheRetrievalSaturatedCode`
- `PgvectorVectorStoreTest.saturatedRetrievalIsReportedAndTranslatedToTheDomainException`
- `PgvectorSchedulerMetricsTest`
- `MicrometerConsultationMetricsTest`, which now covers 5 outcomes

**Not covered:** the metrics were checked through Micrometer in tests, not by scraping `/actuator/prometheus` on a running pod.

## Finding F-4: JDBC pool size

- There is no `spring.datasource.hikari.*` key in `application.yaml`. The pool size is set in code: `JdbcConfiguration.dataSource` calls `setMaximumPoolSize(5)`.
  - The comment there says this leaves one connection for Flyway and bursts above `thread-cap` 4.
  - It is **not** Hikari's default of 10.
- Every run measured a peak of 4 active connections and 0 threads waiting for a connection. The pool never limits throughput; the 4-thread scheduler does.
- ADR-04 says "sized to the scheduler thread count", while the implementation uses thread count + 1. This wording mismatch has no measured effect, and nothing was changed.
- The same scheduler also serves `JdbcClinicalDocumentAdapter` (the document registry), so corpus ingestion competes with retrieval for the 4 threads.

## Why the test is not in the default suite

- A full run takes about 1.5 minutes after V7, and took 4–5 minutes before.
- It seeds six corpus sizes up to 10,000 rows and rebuilds the HNSW index each time, running about 9,000 timed retrievals.
- A latency assertion on shared CI runners would be flaky.
- The `load` tag is therefore excluded from `test` (and so from `build`), and the `loadTest` Gradle task runs it.
- The deterministic parts stay in the default suite: the fail-fast contract, the 503 mapping and the metrics.
