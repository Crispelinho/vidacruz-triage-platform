package com.vidacruz.clinical.infrastructure.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Vector store settings.
 *
 * @param dimensions         embedding size; must match {@code vector(N)} in the Flyway migration.
 * @param relevanceThreshold minimum relevance [0,1] required before calling LLM (RN-05.3/G-02); calibrated with the
 *                           seeded corpus and the lexical adapter (ADR-05)
 * @param scheduler          bounded scheduler isolating blocking JDBC calls from the event loop (ADR-04, NFR-01)
 * @param embeddingTimeout   longest one embedding call may block a {@code pgvector-jdbc} thread; must be positive
 */
@ConfigurationProperties(prefix = "clinical.vector-store")
public record VectorStoreProperties(@DefaultValue("768") int dimensions,
		@DefaultValue("0.20") double relevanceThreshold, @DefaultValue Scheduler scheduler,
		@DefaultValue("10s") Duration embeddingTimeout) {

	public static final double CALIBRATED_RELEVANCE_THRESHOLD = 0.20d;

	public VectorStoreProperties {
		if (embeddingTimeout == null || embeddingTimeout.isZero() || embeddingTimeout.isNegative()) {
			throw new IllegalArgumentException("clinical.vector-store.embedding-timeout must be positive");
		}
		if (dimensions < 1) {
			throw new IllegalArgumentException("clinical.vector-store.dimensions must be positive");
		}
		if (!Double.isFinite(relevanceThreshold) || relevanceThreshold < 0.0d || relevanceThreshold > 1.0d) {
			throw new IllegalArgumentException("clinical.vector-store.relevance-threshold must be between 0 and 1");
		}
	}

	/**
	 * @param threadCap     maximum JDBC threads; size the JDBC pool to match
	 * @param queuedTaskCap maximum queued tasks <em>per backing thread</em> (Reactor semantics), so the total queue is
	 *                      {@code threadCap * queuedTaskCap}; beyond it calls fail fast instead of queueing without limit
	 */
	public record Scheduler(@DefaultValue("4") int threadCap, @DefaultValue("25") int queuedTaskCap) {

		public Scheduler {
			if (threadCap < 1 || queuedTaskCap < 0) {
				throw new IllegalArgumentException("scheduler thread-cap must be >= 1 and queued-task-cap >= 0");
			}
		}

	}

}
