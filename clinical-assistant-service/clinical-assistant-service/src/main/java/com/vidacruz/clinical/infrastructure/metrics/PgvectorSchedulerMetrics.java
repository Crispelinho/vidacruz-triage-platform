package com.vidacruz.clinical.infrastructure.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import reactor.core.Scannable;
import reactor.core.scheduler.Scheduler;

/**
 * Saturation metrics of the bounded {@code pgvector-jdbc} scheduler (ADR-04, F-3 of the 2026-11-29 load audit).
 *
 * <ul>
 * <li>{@code pgvector.jdbc.scheduler.queued}: tasks waiting for a thread, summed over the backing threads.</li>
 * <li>{@code pgvector.jdbc.scheduler.threads}: backing threads currently created (at most the thread cap).</li>
 * <li>{@code pgvector.jdbc.scheduler.rejected}: tasks refused because a thread's queue was full.</li>
 * </ul>
 *
 * <p>The gauges read Reactor's public {@link Scannable} view only when the registry is scraped, so the request path
 * pays nothing. The Hikari pool cannot show this saturation: the scheduler caps concurrent JDBC calls below the pool
 * size, so {@code hikaricp_connections_pending} stays at zero while the scheduler queue grows.
 */
public class PgvectorSchedulerMetrics {

	static final String QUEUED = "pgvector.jdbc.scheduler.queued";

	static final String THREADS = "pgvector.jdbc.scheduler.threads";

	static final String REJECTED = "pgvector.jdbc.scheduler.rejected";

	private final Counter rejected;

	public PgvectorSchedulerMetrics(Scheduler scheduler, MeterRegistry registry) {
		Gauge.builder(QUEUED, scheduler, PgvectorSchedulerMetrics::queuedTasks)
				.description("Tasks waiting for a pgvector JDBC scheduler thread")
				.register(registry);
		Gauge.builder(THREADS, scheduler, PgvectorSchedulerMetrics::threads)
				.description("Backing threads currently created by the pgvector JDBC scheduler")
				.register(registry);
		rejected = Counter.builder(REJECTED)
				.description("Tasks the pgvector JDBC scheduler refused because its bounded queue was full")
				.register(registry);
	}

	/** Records one task refused by the scheduler. */
	public void rejected() {
		rejected.increment();
	}

	static double queuedTasks(Scheduler scheduler) {
		// Each inner is one backing thread; BUFFERED is the size of that thread's task queue.
		return Scannable.from(scheduler).inners()
				.mapToInt(inner -> inner.scanOrDefault(Scannable.Attr.BUFFERED, 0))
				.sum();
	}

	static double threads(Scheduler scheduler) {
		return Scannable.from(scheduler).scanOrDefault(Scannable.Attr.BUFFERED, 0);
	}

}
