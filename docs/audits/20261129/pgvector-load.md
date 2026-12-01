# pgvector retrieval load evidence (ADR-04, 2026-11-29/30)

> Local measurements on a developer workstation with Testcontainers. Synthetic corpus only: no patient data, no prompts, no credentials, no environment variables.
>
> Raw output:
> - Before V7: [`pgvector-load-raw-before-v7.txt`](pgvector-load-raw-before-v7.txt)
> - V7 + F-3 metrics, cap 100 per thread (all tests passed): [`pgvector-load-raw-v7-cap100.txt`](pgvector-load-raw-v7-cap100.txt)
> - Cap 25 per thread, before the query rewrite (failed at 1,500 rows): [`pgvector-load-raw-cap25-before-rewrite.txt`](pgvector-load-raw-cap25-before-rewrite.txt)
> - Cap 25 + query rewrite, `VectorRepository` path (all tests passed): [`pgvector-load-raw.txt`](pgvector-load-raw.txt)
> - Current, Spring AI retrieval path (2026-12-01, all tests passed): [`pgvector-load-raw-spring-ai.txt`](pgvector-load-raw-spring-ai.txt). See [Re-measurement on the Spring AI path](#re-measurement-on-the-spring-ai-retrieval-path-2026-12-01).

## Summary

- **F-1, fixed by V7.** The first measurement (2026-11-29) failed the p95 gate at 10,000 fragments. The planner chose a sequential scan over out-of-line (TOAST) vectors instead of the HNSW index. Migration `V7__inline_embedding_storage.sql` stores the vectors inline, and the index is now used from about 1,800 rows.
- **F-1b, fixed by the query rewrite.** Below about 1,800 rows the planner still uses a sequential scan.
  - The old statement cast every row's vector to text and computed its score before keeping the top 4. At 1,503 rows, p95 measured 132 to 229 ms in four runs, so the gate was not reliably met.
  - `VectorRepository.NEAREST_SQL` now orders and limits in a subquery and projects only the 4 rows kept.
  - Same-run A/B at 1,503 rows: p95 drops from 210 / 254 ms to **66 / 60 ms**, and the single-query EXPLAIN from 30.1 to 3.5 ms.
- **F-2.** `queued-task-cap` is now 25 per thread, approved by the owner: at most 104 tasks, down from 404.
- **F-3.** Saturation now returns `503 RETRIEVAL_SATURATED` and shows in scheduler gauges and rejection counters.

| ADR-04 load gate | Before V7 | Current: V7 + F-3 + cap 25 + rewrite |
|---|---|---|
| p95 < 200 ms at 20 concurrent, seed corpus (3 rows) | 47.1 ms | 70.2 ms |
| Same, 1,003 rows | 41.2 ms (index) | 83.3 ms (seq scan) |
| Same, 1,503 rows | not measured | **62.9 ms** (seq scan; 228.6 ms before the rewrite) |
| Same, 1,803 rows | not measured | 43.0 ms (index) |
| Same, 2,003 rows | not measured | 42.9 ms (index) |
| Same, 10,003 rows | **3,482.6 ms (seq scan), FAIL** | 48.2 ms (index) |
| Saturation fails fast | Yes, with a raw `RejectedExecutionException` (generic 500), after **400** queued tasks | Yes: HTTP **503 `RETRIEVAL_SATURATED`** after **100** queued tasks, rejection in 0.04 ms (F-2) |
| Saturation visible in metrics | **Not met** | **Met**: `pgvector.jdbc.scheduler.{queued,threads,rejected}` and `assistant.answers{outcome="retrieval_saturated"}` |
| JDBC pool sized to the scheduler | Pool 5, 4 threads; peak 4 active, 0 waiting (F-4) | Unchanged |

At 20 concurrent the cap does not change latency, because no retrieval is refused (`rejected=0` in every 20-concurrent run).

The seed corpus p95 (70.2 ms) is higher than in earlier runs (33–54 ms) although its plan is unchanged. It is the first measurement after JVM start, and its JDBC service p99 (29.7 ms) shows a noisy start. It is well under the target.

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

Each figure comes from one run on a shared workstation, and the same size can vary by tens of milliseconds between runs. For example, the 1,503-row p95 before the rewrite ranged from 132 to 229 ms over four runs. Read the figures as orders of magnitude, not as a benchmark. The F-1b comparison is therefore an alternating A/B inside one run (see F-1b), not a comparison across runs.

## Latency at 20 concurrent retrievals

### Current: V7, cap 25 per thread, query rewrite

All 5 tests passed:

| Corpus | Plan | End-to-end p50 / p95 / p99 (ms) | JDBC service p50 / p95 / p99 (ms) | Rejected |
|---|---|---|---|---|
| Seed, 3 rows | Seq scan | 23.6 / **70.2** / 107.3 | 4.6 / 14.4 / 29.7 | 0 |
| 1,003 rows | Seq scan | 52.5 / **83.3** / 100.9 | 9.8 / 19.1 / 26.0 | 0 |
| 1,503 rows | Seq scan | 40.9 / **62.9** / 72.6 | 7.8 / 13.9 / 16.8 | 0 |
| 1,803 rows | HNSW index | 26.1 / **43.0** / 60.5 | 5.1 / 8.7 / 12.1 | 0 |
| 2,003 rows | HNSW index | 27.8 / **42.9** / 63.6 | 5.3 / 8.8 / 16.6 | 0 |
| 10,003 rows | HNSW index | 33.7 / **48.2** / 56.2 | 6.6 / 9.9 / 14.6 | 0 |
| 10,003 rows, `enable_seqscan=off` (diagnostic) | HNSW index | 39.4 / 69.4 / 80.7 | 7.4 / 15.5 / 23.0 | 0 |

10,003-row concurrency sweep (not asserted), all with 0 rejected:

| Concurrency | p95 |
|---|---|
| 4 | 16.7 ms |
| 50 | 125.6 ms |
| 75 | 222.6 ms |
| 100 | 438.3 ms |

Above about 50 concurrent, the 4 scheduler threads, not the query, set the latency.

### Cap 25 per thread, before the query rewrite

In this run the crossover test stopped at 1,503 rows:

| Corpus | Plan | End-to-end p50 / p95 / p99 (ms) | JDBC service p50 / p95 / p99 (ms) | Rejected |
|---|---|---|---|---|
| Seed, 3 rows | Seq scan | 21.1 / **33.5** / 40.5 | 4.0 / 6.7 / 9.9 | 0 |
| 1,003 rows | Seq scan | 79.0 / **139.3** / 163.8 | 16.0 / 28.1 / 35.4 | 0 |
| 1,503 rows | Seq scan | 135.5 / **228.6** / 279.7 | 26.7 / 47.9 / 68.6 | 0 |
| 10,003 rows | HNSW index | 35.5 / **48.6** / 54.8 | 6.7 / 10.5 / 15.5 | 0 |
| 10,003 rows, `enable_seqscan=off` (diagnostic) | HNSW index | 33.8 / 51.6 / 60.2 | 6.5 / 11.0 / 15.1 | 0 |

10,003-row concurrency sweep, cap 25 (not asserted): concurrency 4 gives p95 12.9 ms, 50 gives 120.5 ms, 75 gives 275.0 ms and 100 gives 162.6 ms, all with 0 rejected. In the first cap-25 run, one retrieval was rejected at concurrency 100 (see F-2).

Previous full run (V7 + F-3, cap 100), in which every test passed:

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

Concurrency sweep at 10,003 rows, cap 100 run (not asserted):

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

### F-1b: small corpora after V7 (fixed by the query rewrite)

**The problem.** With the vectors inline, the sequential scan of a small corpus is costed correctly, and for a single query it really is the cheapest plan. The planner switches from the scan to the index between 1,500 and 1,800 rows.

The old statement put `CAST(embedding AS text)` and the score in the same `SELECT` as the `ORDER BY … LIMIT`. A sequential scan therefore evaluated them for **every** row, then sorted and kept 4.

| Corpus | Planner choice | Single query, old statement |
|---|---|---|
| 1,003 rows | Seq scan, cost 530 | 10.3–23.5 ms |
| 1,503 rows | Seq scan, cost 793 | 13.2–30.1 ms |
| 1,803 rows | Index scan, cost 881 | 1.3 ms |
| 2,003 rows | Index scan, cost 892 | 1.9 ms |

The end-to-end p95 at 1,503 rows measured 132.1, 177.0, 180.6 and 228.6 ms in four runs. The gate failed in one of them.

**The fix: `VectorRepository.NEAREST_SQL`.** The inner subquery orders by the same `embedding <=> :query` expression the HNSW index serves, computes the distance once and applies `LIMIT`. The outer query casts the vector to text and computes the score only for the rows kept:

```sql
SELECT id, document_id, chunk_index, protocol, section, content,
       CAST(embedding AS text) AS embedding_text,
       GREATEST(0, LEAST(1, 1 - distance)) AS score
FROM (SELECT id, document_id, chunk_index, protocol, section, content, embedding,
             embedding <=> CAST(:query AS vector) AS distance
      FROM evidence_fragments
      ORDER BY embedding <=> CAST(:query AS vector)
      LIMIT :limit) nearest
ORDER BY distance
```

**Measured as an alternating A/B in one run.** The test switches the same repository between the old statement (kept in the test as `LEGACY_NEAREST_SQL`) and the production one. It runs legacy, rewritten, legacy, rewritten, 500 retrievals each, at 20 concurrent, on the same corpus:

| Corpus | Old statement p95, rounds 1 / 2 | Rewritten p95, rounds 1 / 2 | Single query (EXPLAIN ANALYZE), old → new |
|---|---|---|---|
| 1,003 rows (seq scan) | 184.4 / 160.2 ms | **83.4 / 52.8 ms** | 23.5 → **3.4 ms** |
| 1,503 rows (seq scan) | 209.6 / 253.9 ms | **66.4 / 59.7 ms** | 30.1 → **3.5 ms** |
| 10,003 rows (index) | 44.5 / 197.6 ms | **38.8 / 109.3 ms** | 2.4 → 2.8 ms |

- On the sequential-scan sizes, JDBC service p95 falls from 33–51 ms to 12–20 ms, and the single query is about 8 times faster. The old statement failed the gate in that same run (253.9 ms); the rewrite stays under 85 ms.
- On the index path there is no regression. The plan is the same index scan with a 4-row projection on top. Round 2 was noisy for both statements alike.
- The planner's choice is unchanged: still a seq scan at 1,503 rows and the index from 1,803. The rewrite makes the scan cheap; it does not change which plan is picked.
- Results are the same: `VectorRepositoryTest` (order and topK on a real pgvector) and `SeededCorpusRn05Test` (scores against the calibrated threshold) pass unchanged.

Lowering `random_page_cost`, the other candidate, was not needed and was not measured.

## Finding F-2: saturation fails fast; queue now bounded at 25 per thread

The test occupies all 4 scheduler threads with blocked tasks, then submits `4 × cap + 200` retrievals on the 10,003-row corpus.

| Measure | Before V7 (cap 100) | V7 + F-3 (cap 100) | **Current (cap 25)** |
|---|---|---|---|
| Submitted | 600 | 600 | 300 |
| Accepted (queued) | 400 | 400 | **100** |
| Rejected | 200, from submission #401 | 200, from submission #401 | **200, from submission #101** |
| Error surfaced by the adapter | raw `RejectedExecutionException` | `RetrievalCapacityExceededException` (`… (101/100)`) | `RetrievalCapacityExceededException` caused by `Task capacity of bounded elastic scheduler reached while scheduling 1 tasks (26/25)` |
| Time to reject | p50 0.04 ms, max 25.1 ms | p50 0.10 ms, max 20.3 ms | **p50 0.04 ms, max 16.8 ms** (first call) |
| Wait of the accepted tasks after release | p50 15.7 s, max 30.5 s | p50 0.44 s, max 0.83 s | **p50 128 ms, p95 200 ms, max 207 ms** |
| Metrics while full | none | queued=400, threads=4, rejected=200 | **queued=100, threads=4, rejected=+200** |

Reactor's `queuedTaskCap` applies **per backing thread**. The `Schedulers.newBoundedElastic` Javadoc says so, and the measurement confirms it: `(26/25)` refers to one thread's queue.

**Change (owner-approved 2026-11-30): `clinical.vector-store.scheduler.queued-task-cap: 25`** in `application.yaml`, and the `VectorStoreProperties` default set to match. Total capacity is 4 running + 4 × 25 queued = **104 tasks**, the depth ADR-04 originally intended. No k8s configmap, compose file or environment variable overrides the value. A full queue now drains in about 0.2 s.

**Ingestion check (done before the change).**
- `CorpusIngestionService` walks the chunks with `concatMap`, and each step is one `vectorStore.save`.
- `documents.findById` and `saveIfAbsent` run before and after that loop, one at a time.
- So one ingest request holds at most 1 scheduler task at a time, and `MAX_CHUNKS_PER_DOCUMENT = 64` bounds the total.
- Ingestion is `corpus:admin`-scoped. The lower cap therefore does not constrain it.

**Near the capacity, rejection depends on balancing.** Reactor assigns each task to the least busy thread on a best-effort basis, so one thread's queue can fill while another still has room.
- In the first cap-25 run, the 100-concurrent sweep got 1 rejection, although 100 is below the 104-task capacity.
- In the latest run, the same sweep had 0 rejections. So did the 75-concurrent sweep.
- Plan for the effective capacity being somewhat below 104 under bursts.
- The sweep now counts these rejections instead of aborting, and the 20-concurrent runs assert there are none.

**Shared-scheduler gap (fixed).** `JdbcClinicalDocumentAdapter` uses the same `pgvector-jdbc` scheduler, but it called `subscribeOn` directly, so its rejections were neither counted nor mapped.
- Both adapters now go through one helper, `BoundedJdbcCalls`, and every rejection increments `pgvector.jdbc.scheduler.rejected`.
- `findTitles` is on the retrieval path: `RagRetrievalService` calls it after the vector search, behind `/clinical/corpus/retrieve`. Its rejection therefore becomes `RetrievalCapacityExceededException`, which is a 503.
- `findById` and `saveIfAbsent` (ingestion) keep the raw exception.
- Test: `JdbcClinicalDocumentAdapterSaturationTest`.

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
   - The queue-depth gauge and the rejection counter both cover the whole scheduler: the vector store adapter and `JdbcClinicalDocumentAdapter`, which share it through `BoundedJdbcCalls` (see F-2).
   - `reactor-core-micrometer` (`Micrometer.timedScheduler`) is BOM-managed (reactor-bom 2024.0.11, through Spring Boot). It was not used, to avoid a new dependency and a per-task wrapping cost.

**Measured in the saturation scenario**, read while the queue was full.

With cap 100:

```
[pgvector-load] saturation metrics pgvector.jdbc.scheduler.queued=400 pgvector.jdbc.scheduler.threads=4 pgvector.jdbc.scheduler.rejected=200
```

With cap 25 (current):

```
[pgvector-load] saturation metrics pgvector.jdbc.scheduler.queued=100 pgvector.jdbc.scheduler.threads=4 pgvector.jdbc.scheduler.rejected(increment)=200
```

The test checks four things:
- `queued` equals the number of accepted tasks.
- `threads` equals 4.
- The **increment** of `rejected` during the scenario equals the number of rejections. The counter is cumulative across the test class, so an earlier near-capacity sweep can add to it.
- `queued` returns to 0 after the queue drains.

**Default-suite tests:**
- `RAGControllerTest.saturatedRetrievalIsA503WithItsOwnCodeCorrelationIdAndCounter`
- `CorpusControllerTest.saturatedRetrievalIsA503WithTheRetrievalSaturatedCode`
- `PgvectorVectorStoreTest.saturatedRetrievalIsReportedAndTranslatedToTheDomainException`
- `JdbcClinicalDocumentAdapterSaturationTest`
- `PgvectorSchedulerMetricsTest`
- `MicrometerConsultationMetricsTest`, which now covers 5 outcomes

**Live verification:** the scraped metrics, the dashboard panels and the two alerts were verified live in [pgvector-saturation-grafana.md](../20261130/pgvector-saturation-grafana.md) (PR #264). That run is a Compose deployment with real HTTP load on `/clinical/corpus/retrieve`.

## Finding F-4: JDBC pool size

- There is no `spring.datasource.hikari.*` key in `application.yaml`. The pool size is set in code: `JdbcConfiguration.dataSource` calls `setMaximumPoolSize(5)`.
  - The comment there says this leaves one connection for Flyway and bursts above `thread-cap` 4.
  - It is **not** Hikari's default of 10.
- Every run measured a peak of 4 active connections and 0 threads waiting for a connection. The pool never limits throughput; the 4-thread scheduler does.
- ADR-04 says "sized to the scheduler thread count", while the implementation uses thread count + 1. This wording mismatch has no measured effect.
- **Coupling fixed (owner-approved, 2026-11-30).** The literal 5 was not tied to `clinical.vector-store.scheduler.thread-cap`. If only `thread-cap` had been raised, scheduler threads would have waited for a connection, and that wait shows only in `hikaricp_connections_pending`, not in the scheduler metrics.
  - `JdbcConfiguration` now derives the pool as `thread-cap + 1` from `VectorStoreProperties`. With the default `thread-cap` of 4 the pool is still 5, so every measurement above is unchanged.
  - `JdbcConfigurationTest` checks the default (5) and a configured `thread-cap` of 8 (pool 9).
- The same scheduler also serves `JdbcClinicalDocumentAdapter` (the document registry), so corpus ingestion competes with retrieval for the 4 threads.

## Re-measurement on the Spring AI retrieval path (2026-12-01)

Retrieval and ingestion now go through Spring AI's abstractions (ADR-04 Option D):
- `SpringAiPgvectorStore` extends `AbstractObservationVectorStore` and sits over the same `VectorRepository.NEAREST_SQL`.
- `EmbeddingProviderModel` is a Spring AI `EmbeddingModel` over the `EmbeddingProvider` port.

The domain ports now take the query text. The query is embedded inside the same bounded `pgvector-jdbc` task as the SQL. `PgvectorRetrievalLoadTest` drives that path, with Micrometer observations enabled, and keeps every earlier scenario. The legacy-query A/B harness was removed; it is in `develop` at `f1f9acd` (PR #263).

| Corpus, 20 concurrent | p95, `VectorRepository` path (2026-11-30) | p95, Spring AI path (2026-12-01) |
|---|---|---|
| Seed (3 rows) | 70.2 ms | 26.1 ms |
| 1,003 rows | 83.3 ms | 29.8 ms |
| 1,503 rows | 62.9 ms | 37.3 ms |
| 1,803 rows | 43.0 ms | 26.4 ms |
| 2,003 rows | 42.9 ms | 27.5 ms |
| 10,003 rows | 48.2 ms | 32.0 ms |

- **Noise, not a speedup.** The Spring AI run was on a quieter workstation. Two earlier runs of the same path, before the review fixes, gave p95 between 41.0 and 146.6 ms across all sizes. All were under 200 ms and had 0 rejections at 20 concurrent.
- **Direct store call.** Calling the Spring AI store directly at 1,003 rows took p95 8.8 ms.
- **Saturation is unchanged.**
  - 100 tasks accepted and 200 rejected from submission #101.
  - Metrics: queued=100, threads=4, rejected +200.
  - Rejection took p50 0.07 ms and at most 0.4 ms.
- **Lexical only.** The load test uses the lexical embedding provider, which is CPU-only. With Gemini, every retrieval holds a scheduler thread for the whole HTTP round trip, bounded by `clinical.vector-store.embedding-timeout` (default 10 s). That throughput was not measured, because it needs a live key.
- **Query text in traces.** Spring AI's default observation convention exports the raw query as `db.vector.query.content`. The service installs `QueryRedactingVectorStoreObservationConvention`, so clinical questions do not reach OTLP spans. `SpringAiPgvectorStoreObservationPrivacyTest` asserts this.

## Why the test is not in the default suite

- A full run takes about 1.5 minutes after V7, and took 4–5 minutes before.
- It seeds six corpus sizes up to 10,000 rows and rebuilds the HNSW index each time, running about 9,000 timed retrievals.
- A latency assertion on shared CI runners would be flaky.
- The `load` tag is therefore excluded from `test` (and so from `build`), and the `loadTest` Gradle task runs it.
- The deterministic parts stay in the default suite: the fail-fast contract, the 503 mapping and the metrics.
