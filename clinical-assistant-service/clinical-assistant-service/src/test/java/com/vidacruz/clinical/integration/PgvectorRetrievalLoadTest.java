package com.vidacruz.clinical.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.vidacruz.clinical.domain.exceptions.RetrievalCapacityExceededException;
import com.vidacruz.clinical.domain.models.EvidenceFragment;
import com.vidacruz.clinical.domain.models.PromptRequest;
import com.vidacruz.clinical.domain.models.ScoredEvidenceFragment;
import com.vidacruz.clinical.infrastructure.adapters.LexicalEmbeddingAdapter;
import com.vidacruz.clinical.infrastructure.adapters.PgvectorVectorStoreAdapter;
import com.vidacruz.clinical.infrastructure.db.VectorRepository;
import com.vidacruz.clinical.infrastructure.metrics.PgvectorSchedulerMetrics;
import com.zaxxer.hikari.HikariDataSource;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

/**
 * ADR-04 load evidence for the pgvector retrieval path: {@link PgvectorVectorStoreAdapter#similaritySearchWithScores}
 * over the real {@link VectorRepository}, a Hikari pool sized as production ({@code JdbcConfiguration}, 5) and a
 * scheduler built like {@code RAGConfiguration.pgvectorJdbcScheduler} with the production caps (4 threads, 100 queued
 * tasks). Queries are embedded up front with {@link LexicalEmbeddingAdapter}, so only retrieval is timed.
 *
 * <p>Tagged {@code load}: the default {@code test} task excludes it and {@code ./gradlew loadTest} runs it. Seeding
 * 10,000 768-dimension rows, rebuilding the HNSW index and running several thousand timed queries takes minutes, and a
 * latency assertion on a shared CI runner would be flaky. The deterministic fail-fast contract of the scheduler stays
 * in the default suite ({@code PgvectorVectorStoreTest}). Results are printed with the {@code [pgvector-load]} prefix
 * and recorded in {@code docs/audits/20261129/pgvector-load.md}.
 */
@Tag("load")
@Testcontainers(disabledWithoutDocker = true)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PgvectorRetrievalLoadTest {

	private static final int DIMENSIONS = 768;

	/** Production values: application.yaml clinical.vector-store.scheduler and JdbcConfiguration. */
	private static final int THREAD_CAP = 4;

	private static final int QUEUED_TASK_CAP = 25;

	private static final int POOL_SIZE = THREAD_CAP + 1;

	private static final int CONCURRENCY = 20;

	private static final int WARMUP_ITERATIONS = 200;

	private static final int MEASURED_ITERATIONS = 1_000;

	private static final int SWEEP_ITERATIONS = 200;

	private static final int AB_ROUNDS = 2;

	private static final int AB_ITERATIONS = 500;

	/**
	 * The statement {@code VectorRepository} sent before the F-1b rewrite: the vector-to-text cast and the score sit
	 * in the same SELECT as the ORDER BY, so a sequential scan evaluates them for every row. Kept only for the A/B.
	 */
	private static final String LEGACY_NEAREST_SQL = "SELECT id, document_id, chunk_index, protocol, section, "
			+ "content, CAST(embedding AS text) AS embedding_text, "
			+ "GREATEST(0, LEAST(1, 1 - (embedding <=> CAST(:query AS vector)))) AS score "
			+ "FROM evidence_fragments ORDER BY embedding <=> CAST(:query AS vector) LIMIT :limit";

	private static final double P95_TARGET_MS = 200.0;

	private static final int TOP_K = PromptRequest.DEFAULT_TOP_K;

	private static final UUID SYNTHETIC_DOCUMENT = UUID.fromString("00000000-0000-4000-8000-00000000a04a");

	private static final String LOG = "[pgvector-load] ";

	/** Real clinical terms mixed into synthetic fragments so seeded queries also meet some of them. */
	private static final String[] CLINICAL_TERMS = { "presion", "arterial", "hipertensiva", "crisis", "reposo",
			"encefalopatia", "sepsis", "antibiotico", "lactato", "hemocultivos", "espectro", "hora", "monitorizar",
			"signos", "diabetes", "glucosa", "insulina", "dolor", "toracico", "electrocardiograma", "troponina",
			"saturacion", "oxigeno", "frecuencia", "cardiaca", "respiratoria", "temperatura", "fiebre", "triaje",
			"urgencia", "paciente", "dosis", "intravenoso", "control", "evaluacion", "riesgo", "protocolo",
			"tratamiento", "inicial", "medidas" };

	private static final List<String> SPEC_QUESTIONS = List.of(
			"¿Cuáles son las medidas iniciales ante una crisis hipertensiva?",
			"¿Cuándo se administra el primer antibiótico en sepsis?",
			"¿Cuál es el tratamiento de primera línea para la diabetes tipo 2?");

	@Container
	private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
			DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

	private static HikariDataSource dataSource;

	private static Scheduler scheduler;

	private static TimedVectorRepository repository;

	private static PgvectorVectorStoreAdapter store;

	private static SimpleMeterRegistry meters;

	private static JdbcTemplate jdbc;

	private static List<float[]> queries;

	@BeforeAll
	static void setUp() {
		dataSource = new HikariDataSource();
		dataSource.setJdbcUrl(POSTGRES.getJdbcUrl());
		dataSource.setUsername(POSTGRES.getUsername());
		dataSource.setPassword(POSTGRES.getPassword());
		dataSource.setMaximumPoolSize(POOL_SIZE);
		dataSource.setPoolName("pgvector-load-hikari");
		Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
		jdbc = new JdbcTemplate(dataSource);
		scheduler = Schedulers.newBoundedElastic(THREAD_CAP, QUEUED_TASK_CAP, "pgvector-jdbc");
		repository = new TimedVectorRepository(JdbcClient.create(dataSource));
		meters = new SimpleMeterRegistry();
		PgvectorSchedulerMetrics schedulerMetrics = new PgvectorSchedulerMetrics(scheduler, meters);
		store = new PgvectorVectorStoreAdapter(repository, scheduler, schedulerMetrics::rejected);

		LexicalEmbeddingAdapter embeddings = new LexicalEmbeddingAdapter(DIMENSIONS);
		Random random = new Random(7);
		List<String> texts = new ArrayList<>(SPEC_QUESTIONS);
		IntStream.range(0, 47).forEach(i -> texts.add(syntheticText(random, 12)));
		queries = texts.stream().map(text -> embeddings.embed(text).block()).toList();

		System.out.printf(LOG + "env java=%s os=%s/%s cpus=%d image=pgvector/pgvector:pg17 postgres=%s%n",
				System.getProperty("java.version"), System.getProperty("os.name"), System.getProperty("os.arch"),
				Runtime.getRuntime().availableProcessors(), jdbc.queryForObject("SHOW server_version", String.class));
		System.out.printf(LOG + "config threadCap=%d queuedTaskCap=%d hikariMax=%d concurrency=%d warmup=%d "
				+ "measured=%d topK=%d queries=%d%n", THREAD_CAP, QUEUED_TASK_CAP, POOL_SIZE, CONCURRENCY,
				WARMUP_ITERATIONS, MEASURED_ITERATIONS, TOP_K, queries.size());
	}

	@AfterAll
	static void tearDown() {
		if (scheduler != null) {
			scheduler.dispose();
		}
		if (dataSource != null) {
			dataSource.close();
		}
	}

	@Test
	@Order(1)
	void seedCorpusMeetsTheP95Target() {
		assertThat(measureCorpus("seed (V4/V6)", 0).p95Ms()).isLessThan(P95_TARGET_MS);
	}

	@Test
	@Order(2)
	void thousandFragmentCorpusMeetsTheP95Target() {
		assertThat(measureCorpus("synthetic 1000", 1_000).p95Ms()).isLessThan(P95_TARGET_MS);
	}

	/**
	 * With inline vectors (V7) the planner prefers a sequential scan on small corpora and switches to the HNSW index
	 * once the scan estimate exceeds the index estimate. The sizes just below that crossover are the slowest
	 * sequential scans the planner still picks, so each is measured on its own.
	 */
	@Test
	@Order(3)
	void corporaNearThePlannerCrossoverMeetTheP95Target() {
		for (int rows : new int[] { 1_500, 1_800, 2_000 }) {
			assertThat(measureCorpus("synthetic " + rows, rows).p95Ms()).as("p95 at %d rows", rows)
				.isLessThan(P95_TARGET_MS);
		}
	}

	@Test
	@Order(4)
	void tenThousandFragmentCorpusMeetsTheP95Target() {
		Stats stats = measureCorpus("synthetic 10000", 10_000);
		// Not asserted: shows how queueing on the 4-thread scheduler grows the end-to-end latency.
		// Not asserted: near the 104-task capacity some retrievals are refused; the result line reports how many.
		for (int concurrency : new int[] { 4, 50, 75, 100 }) {
			report("synthetic 10000", concurrency, run(concurrency, SWEEP_ITERATIONS));
		}
		diagnoseWithIndexForced();
		assertThat(stats.p95Ms()).isLessThan(P95_TARGET_MS);
	}

	/**
	 * Diagnostic only, not a production setting: the same retrievals on connections with {@code enable_seqscan=off},
	 * which isolates what the HNSW index path costs when the planner does not choose it on its own.
	 */
	private static void diagnoseWithIndexForced() {
		try (HikariDataSource forced = new HikariDataSource()) {
			forced.setJdbcUrl(POSTGRES.getJdbcUrl());
			forced.setUsername(POSTGRES.getUsername());
			forced.setPassword(POSTGRES.getPassword());
			forced.setMaximumPoolSize(POOL_SIZE);
			forced.setPoolName("pgvector-load-forced-index");
			forced.setConnectionInitSql("SET enable_seqscan = off");
			JdbcTemplate forcedJdbc = new JdbcTemplate(forced);
			explain("synthetic 10000, enable_seqscan=off", forcedJdbc);
			TimedVectorRepository forcedRepository = new TimedVectorRepository(JdbcClient.create(forced));
			PgvectorVectorStoreAdapter forcedStore = new PgvectorVectorStoreAdapter(forcedRepository, scheduler);
			run(forcedStore, forcedRepository, forced, CONCURRENCY, WARMUP_ITERATIONS);
			report("synthetic 10000, enable_seqscan=off", CONCURRENCY,
					run(forcedStore, forcedRepository, forced, CONCURRENCY, MEASURED_ITERATIONS));
		}
	}

	/**
	 * Past the scheduler's capacity, subscription fails fast: the adapter translates the
	 * {@link RejectedExecutionException} to {@link RetrievalCapacityExceededException} (503 at the API) and the
	 * scheduler metrics count it. Reactor's {@code queuedTaskCap} is per backing thread, so the measured capacity is
	 * reported rather than assumed.
	 */
	@Test
	@Order(5)
	void overloadPastTheSchedulerCapacityFailsFast() throws InterruptedException {
		CountDownLatch started = new CountDownLatch(THREAD_CAP);
		CountDownLatch release = new CountDownLatch(1);
		for (int i = 0; i < THREAD_CAP; i++) {
			scheduler.schedule(() -> {
				started.countDown();
				awaitQuietly(release);
			});
		}
		assertThat(started.await(10, TimeUnit.SECONDS)).as("all scheduler threads busy").isTrue();

		int submitted = THREAD_CAP * QUEUED_TASK_CAP + 200;
		// The counter is cumulative for the class (earlier sweeps may have been refused): compare the increment.
		double rejectedBefore = meters.get("pgvector.jdbc.scheduler.rejected").counter().count();
		AtomicInteger rejected = new AtomicInteger();
		AtomicInteger firstRejectedAt = new AtomicInteger(-1);
		AtomicReference<String> rejectionMessage = new AtomicReference<>();
		ConcurrentLinkedQueue<Long> rejectNanos = new ConcurrentLinkedQueue<>();
		ConcurrentLinkedQueue<Long> acceptedLatency = new ConcurrentLinkedQueue<>();
		CountDownLatch acceptedDone = new CountDownLatch(submitted);
		for (int i = 0; i < submitted; i++) {
			int index = i;
			long t0 = System.nanoTime();
			store.similaritySearchWithScores(queries.get(i % queries.size()), TOP_K).subscribe(
					result -> acceptedLatency.add(System.nanoTime() - t0), error -> {
						if (error instanceof RetrievalCapacityExceededException
								&& error.getCause() instanceof RejectedExecutionException cause) {
							rejectNanos.add(System.nanoTime() - t0);
							rejected.incrementAndGet();
							firstRejectedAt.compareAndSet(-1, index);
							rejectionMessage.compareAndSet(null, cause.getMessage());
						}
						acceptedDone.countDown();
					}, acceptedDone::countDown);
		}
		int accepted = submitted - rejected.get();
		// F-3: the saturation is now visible in the scheduler metrics while the queue is full.
		double queuedGauge = meters.get("pgvector.jdbc.scheduler.queued").gauge().value();
		double threadsGauge = meters.get("pgvector.jdbc.scheduler.threads").gauge().value();
		double rejectedCounter = meters.get("pgvector.jdbc.scheduler.rejected").counter().count() - rejectedBefore;
		System.out.printf(LOG + "saturation metrics pgvector.jdbc.scheduler.queued=%.0f "
				+ "pgvector.jdbc.scheduler.threads=%.0f pgvector.jdbc.scheduler.rejected(increment)=%.0f%n", queuedGauge,
				threadsGauge, rejectedCounter);
		release.countDown();
		assertThat(acceptedDone.await(5, TimeUnit.MINUTES)).as("queued retrievals drain").isTrue();

		Percentiles rejectStats = Stats.of(new ArrayList<>(rejectNanos));
		Percentiles acceptedStats = Stats.of(new ArrayList<>(acceptedLatency));
		System.out.printf(LOG + "saturation submitted=%d accepted=%d rejected=%d firstRejectedIndex=%d "
				+ "rejectLatency p50=%.3fms max=%.3fms acceptedCompleted=%d acceptedLatency p50=%.1fms p95=%.1fms "
				+ "max=%.1fms%n", submitted, accepted, rejected.get(), firstRejectedAt.get(), rejectStats.p50Ms(),
				rejectStats.maxMs(), acceptedLatency.size(), acceptedStats.p50Ms(), acceptedStats.p95Ms(),
				acceptedStats.maxMs());
		System.out.printf(LOG + "saturation message=%s%n", rejectionMessage.get());

		assertThat(rejected.get()).as("overload is rejected, not queued without limit").isPositive();
		assertThat(accepted).as("queued retrievals bounded by the scheduler capacity")
				.isLessThanOrEqualTo(THREAD_CAP * QUEUED_TASK_CAP);
		assertThat(acceptedLatency).as("accepted retrievals still complete").hasSize(accepted);
		assertThat(rejectStats.maxMs()).as("rejection is immediate").isLessThan(50.0);
		assertThat(queuedGauge).as("queue-depth gauge shows the accepted backlog").isEqualTo(accepted);
		assertThat(threadsGauge).as("all scheduler threads created").isEqualTo(THREAD_CAP);
		assertThat(rejectedCounter).as("every rejection is counted").isEqualTo(rejected.get());
		assertThat(meters.get("pgvector.jdbc.scheduler.queued").gauge().value()).as("queue drained").isZero();
	}

	private Stats measureCorpus(String label, int syntheticRows) {
		loadSyntheticCorpus(syntheticRows);
		long rows = jdbc.queryForObject("SELECT count(*) FROM evidence_fragments", Long.class);
		explain(label, jdbc);
		run(CONCURRENCY, WARMUP_ITERATIONS);
		Stats stats = run(CONCURRENCY, MEASURED_ITERATIONS);
		System.out.printf(LOG + "corpus label=%s rows=%d%n", label, rows);
		report(label, CONCURRENCY, stats);
		assertThat(stats.rejected()).as("no retrieval refused at %d concurrent", CONCURRENCY).isZero();
		if (syntheticRows == 1_000 || syntheticRows == 1_500 || syntheticRows == 10_000) {
			compareWithLegacyQuery(label);
		}
		return stats;
	}

	/**
	 * F-1b A/B: the pre-rewrite statement against the production one on the same corpus, in alternating rounds
	 * (legacy, rewritten, legacy, rewritten), so workstation drift affects both shapes alike. Not asserted.
	 */
	private static void compareWithLegacyQuery(String label) {
		explain(label + ", legacy query", jdbc, LEGACY_NEAREST_SQL);
		try {
			for (int round = 1; round <= AB_ROUNDS; round++) {
				for (boolean legacy : new boolean[] { true, false }) {
					repository.useLegacyQuery(legacy);
					report(label + ", A/B round " + round + (legacy ? ", legacy query" : ", rewritten query"),
							CONCURRENCY, run(CONCURRENCY, AB_ITERATIONS));
				}
			}
		}
		finally {
			repository.useLegacyQuery(false);
		}
	}

	/**
	 * Replaces the synthetic rows with {@code count} fresh ones. The HNSW index from V3 is dropped for the bulk insert
	 * and recreated with the same DDL, which is the usual bulk-load procedure and keeps setup time reasonable.
	 */
	private static void loadSyntheticCorpus(int count) {
		jdbc.update("DELETE FROM evidence_fragments WHERE document_id = ?", SYNTHETIC_DOCUMENT);
		// Dead tuples of the previous size would inflate relpages and with it the planner's sequential-scan estimate.
		jdbc.execute("VACUUM FULL evidence_fragments");
		if (count == 0) {
			jdbc.execute("ANALYZE evidence_fragments");
			return;
		}
		long t0 = System.nanoTime();
		jdbc.execute("DROP INDEX idx_evidence_fragments_embedding");
		LexicalEmbeddingAdapter embeddings = new LexicalEmbeddingAdapter(DIMENSIONS);
		Random random = new Random(42);
		List<Object[]> batch = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			String content = syntheticText(random, 40);
			batch.add(new Object[] { UUID.randomUUID(), SYNTHETIC_DOCUMENT, i, "SYN-" + (i % 50), "S" + (i % 7),
					content, vectorLiteral(embeddings.embed(content).block()) });
			if (batch.size() == 500) {
				insert(batch);
			}
		}
		insert(batch);
		long inserted = System.nanoTime();
		jdbc.execute("CREATE INDEX idx_evidence_fragments_embedding "
				+ "ON evidence_fragments USING hnsw (embedding vector_cosine_ops)");
		jdbc.execute("ANALYZE evidence_fragments");
		System.out.printf(LOG + "seeded rows=%d insert=%.1fs hnswBuild=%.1fs%n", count,
				(inserted - t0) / 1e9, (System.nanoTime() - inserted) / 1e9);
		// The planner costs a sequential scan by heap pages; out-of-line (TOAST) vector data is not in that estimate.
		System.out.println(LOG + "storage " + jdbc.queryForObject("SELECT 'heapPages=' || c.relpages "
				+ "|| ' heap=' || pg_size_pretty(pg_relation_size(c.oid)) "
				+ "|| ' toast=' || pg_size_pretty(pg_relation_size(c.reltoastrelid)) "
				+ "|| ' hnsw=' || pg_size_pretty(pg_relation_size('idx_evidence_fragments_embedding')) "
				+ "|| ' embeddingStorage=' || (SELECT CAST(a.attstorage AS text) FROM pg_attribute a "
				+ "WHERE a.attrelid = c.oid AND a.attname = 'embedding') "
				+ "FROM pg_class c WHERE c.relname = 'evidence_fragments'", String.class));
	}

	private static void insert(List<Object[]> batch) {
		if (!batch.isEmpty()) {
			jdbc.batchUpdate("INSERT INTO evidence_fragments "
					+ "(id, document_id, chunk_index, protocol, section, content, embedding) "
					+ "VALUES (?, ?, ?, ?, ?, ?, CAST(? AS vector))", batch);
			batch.clear();
		}
	}

	/** Plan of the exact statement {@link VectorRepository#searchSimilarWithScores} sends. */
	private static void explain(String label, JdbcTemplate template) {
		explain(label, template, VectorRepository.NEAREST_SQL);
	}

	private static void explain(String label, JdbcTemplate template, String sql) {
		List<String> plan = new NamedParameterJdbcTemplate(template).queryForList("EXPLAIN (ANALYZE, BUFFERS) " + sql,
				Map.of("query", vectorLiteral(queries.get(0)), "limit", TOP_K), String.class);
		boolean usesHnsw = plan.stream().anyMatch(line -> line.contains("idx_evidence_fragments_embedding"));
		System.out.printf(LOG + "plan label=%s hnswIndexUsed=%s%n", label, usesHnsw);
		plan.forEach(line -> System.out.println(LOG + "plan   " + line));
	}

	/** Runs {@code iterations} retrievals with at most {@code concurrency} in flight; times subscribe to result. */
	private static Stats run(int concurrency, int iterations) {
		return run(store, repository, dataSource, concurrency, iterations);
	}

	private static Stats run(PgvectorVectorStoreAdapter store, TimedVectorRepository repository,
			HikariDataSource dataSource, int concurrency, int iterations) {
		repository.reset();
		PoolSampler sampler = PoolSampler.start(dataSource);
		ConcurrentLinkedQueue<Long> endToEnd = new ConcurrentLinkedQueue<>();
		AtomicInteger rejected = new AtomicInteger();
		long t0 = System.nanoTime();
		List<ScoredEvidenceFragment> last = Flux.range(0, iterations)
				.flatMap(i -> Mono.defer(() -> {
					long start = System.nanoTime();
					return store.similaritySearchWithScores(queries.get(i % queries.size()), TOP_K)
							.doOnNext(result -> endToEnd.add(System.nanoTime() - start))
							// Counted, not fatal: near the scheduler capacity some retrievals are refused (F-2).
							.onErrorResume(RetrievalCapacityExceededException.class, error -> {
								rejected.incrementAndGet();
								return Mono.empty();
							});
				}), concurrency)
				.blockLast(Duration.ofMinutes(10));
		double seconds = (System.nanoTime() - t0) / 1e9;
		sampler.stop();
		// The seed corpus has only 3 fragments, fewer than topK.
		assertThat(last).isNotNull().isNotEmpty().hasSizeLessThanOrEqualTo(TOP_K);
		return new Stats(Stats.of(new ArrayList<>(endToEnd)), Stats.of(repository.snapshot()), iterations / seconds,
				sampler.maxActive.get(), sampler.maxPending.get(), rejected.get());
	}

	private static void report(String label, int concurrency, Stats stats) {
		System.out.printf(LOG + "result label=%s concurrency=%d n=%d throughput=%.0f/s endToEnd p50=%.2fms "
				+ "p95=%.2fms p99=%.2fms max=%.2fms | jdbcService p50=%.2fms p95=%.2fms p99=%.2fms | "
				+ "hikari maxActive=%d maxPending=%d | rejected=%d%n", label, concurrency, stats.endToEnd.count(),
				stats.throughput, stats.endToEnd.p50Ms(), stats.endToEnd.p95Ms(), stats.endToEnd.p99Ms(),
				stats.endToEnd.maxMs(), stats.service.p50Ms(), stats.service.p95Ms(), stats.service.p99Ms(),
				stats.maxActive, stats.maxPending, stats.rejected);
	}

	private static String syntheticText(Random random, int words) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < words; i++) {
			if (i > 0) {
				text.append(' ');
			}
			// Five-character synthetic tokens are unique stems (the lexical adapter keeps the first six characters).
			text.append(random.nextInt(4) == 0 ? CLINICAL_TERMS[random.nextInt(CLINICAL_TERMS.length)]
					: String.format("x%04d", random.nextInt(2_000)));
		}
		return text.toString();
	}

	private static String vectorLiteral(float[] vector) {
		StringBuilder literal = new StringBuilder(vector.length * 8).append('[');
		for (int i = 0; i < vector.length; i++) {
			if (i > 0) {
				literal.append(',');
			}
			literal.append(vector[i]);
		}
		return literal.append(']').toString();
	}

	private static void awaitQuietly(CountDownLatch latch) {
		try {
			latch.await(5, TimeUnit.MINUTES);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Times only the blocking JDBC call, so queue wait = end-to-end minus service time. For the F-1b A/B it can also
	 * send the pre-rewrite statement ({@link #LEGACY_NEAREST_SQL}) with the same parameters and row mapping.
	 */
	private static final class TimedVectorRepository extends VectorRepository {

		private final ConcurrentLinkedQueue<Long> nanos = new ConcurrentLinkedQueue<>();

		private final JdbcClient jdbc;

		private volatile boolean legacyQuery;

		TimedVectorRepository(JdbcClient jdbc) {
			super(jdbc, DIMENSIONS);
			this.jdbc = jdbc;
		}

		void useLegacyQuery(boolean legacy) {
			this.legacyQuery = legacy;
		}

		@Override
		public List<ScoredEvidenceFragment> searchSimilarWithScores(float[] queryEmbedding, int topK) {
			long start = System.nanoTime();
			try {
				return legacyQuery ? legacySearch(queryEmbedding, topK)
						: super.searchSimilarWithScores(queryEmbedding, topK);
			}
			finally {
				nanos.add(System.nanoTime() - start);
			}
		}

		private List<ScoredEvidenceFragment> legacySearch(float[] queryEmbedding, int topK) {
			return jdbc.sql(LEGACY_NEAREST_SQL)
					.param("query", vectorLiteral(queryEmbedding))
					.param("limit", topK)
					.query((rs, rowNum) -> new ScoredEvidenceFragment(new EvidenceFragment(
							rs.getObject("id", UUID.class), rs.getObject("document_id", UUID.class),
							rs.getInt("chunk_index"), rs.getString("protocol"), rs.getString("section"),
							rs.getString("content"), parseVector(rs.getString("embedding_text"))),
							rs.getDouble("score")))
					.list();
		}

		private static float[] parseVector(String text) {
			String[] parts = text.substring(1, text.length() - 1).split(",");
			float[] vector = new float[parts.length];
			for (int i = 0; i < parts.length; i++) {
				vector[i] = Float.parseFloat(parts[i]);
			}
			return vector;
		}

		void reset() {
			nanos.clear();
		}

		List<Long> snapshot() {
			return new ArrayList<>(nanos);
		}

	}

	/** Samples the Hikari pool every millisecond to record peak active and waiting connections. */
	private static final class PoolSampler {

		private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();

		private final AtomicInteger maxActive = new AtomicInteger();

		private final AtomicInteger maxPending = new AtomicInteger();

		static PoolSampler start(HikariDataSource dataSource) {
			PoolSampler sampler = new PoolSampler();
			sampler.executor.scheduleAtFixedRate(() -> {
				var pool = dataSource.getHikariPoolMXBean();
				sampler.maxActive.accumulateAndGet(pool.getActiveConnections(), Math::max);
				sampler.maxPending.accumulateAndGet(pool.getThreadsAwaitingConnection(), Math::max);
			}, 0, 1, TimeUnit.MILLISECONDS);
			return sampler;
		}

		void stop() {
			executor.shutdownNow();
		}

	}

	private record Stats(Percentiles endToEnd, Percentiles service, double throughput, int maxActive,
			int maxPending, int rejected) {

		double p95Ms() {
			return endToEnd.p95Ms();
		}

		static Percentiles of(List<Long> nanos) {
			Collections.sort(nanos);
			return new Percentiles(nanos);
		}

	}

	private record Percentiles(List<Long> sorted) {

		int count() {
			return sorted.size();
		}

		double p50Ms() {
			return at(0.50);
		}

		double p95Ms() {
			return at(0.95);
		}

		double p99Ms() {
			return at(0.99);
		}

		double maxMs() {
			return sorted.isEmpty() ? 0 : sorted.get(sorted.size() - 1) / 1e6;
		}

		/** Nearest-rank percentile. */
		private double at(double quantile) {
			if (sorted.isEmpty()) {
				return 0;
			}
			int rank = (int) Math.ceil(quantile * sorted.size());
			return sorted.get(Math.max(0, rank - 1)) / 1e6;
		}

	}

}
