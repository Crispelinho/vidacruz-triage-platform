package com.vidacruz.clinical.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

class PgvectorSchedulerMetricsTest {

	@Test
	void gaugesReportQueuedTasksAndThreadsAndTheCounterRecordsRejections() throws InterruptedException {
		Scheduler scheduler = Schedulers.newBoundedElastic(1, 5, "pgvector-jdbc-metrics-test");
		SimpleMeterRegistry registry = new SimpleMeterRegistry();
		PgvectorSchedulerMetrics metrics = new PgvectorSchedulerMetrics(scheduler, registry);
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		try {
			assertThat(gauge(registry, PgvectorSchedulerMetrics.QUEUED)).isZero();

			scheduler.schedule(() -> {
				started.countDown();
				try {
					release.await(5, TimeUnit.SECONDS);
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
			});
			assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
			for (int i = 0; i < 3; i++) {
				scheduler.schedule(() -> {
				});
			}

			assertThat(gauge(registry, PgvectorSchedulerMetrics.QUEUED)).isEqualTo(3.0d);
			assertThat(gauge(registry, PgvectorSchedulerMetrics.THREADS)).isEqualTo(1.0d);

			metrics.rejected();
			assertThat(registry.get(PgvectorSchedulerMetrics.REJECTED).counter().count()).isEqualTo(1.0d);
		}
		finally {
			release.countDown();
			scheduler.dispose();
		}
	}

	private static double gauge(SimpleMeterRegistry registry, String name) {
		return registry.get(name).gauge().value();
	}

}
