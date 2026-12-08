package com.vidacruz.clinical.infrastructure.adapters;

import java.util.concurrent.Callable;
import java.util.concurrent.RejectedExecutionException;

import com.vidacruz.clinical.domain.exceptions.RetrievalCapacityExceededException;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

/**
 * Runs blocking JDBC calls on the shared bounded {@code pgvector-jdbc} scheduler (ADR-04, NFR-01) with one rejection
 * policy for every adapter that uses it. Each rejection is reported to the listener, which feeds
 * {@code pgvector.jdbc.scheduler.rejected}. Calls on the query path are also translated into
 * {@link RetrievalCapacityExceededException}, which the API maps to {@code 503 RETRIEVAL_SATURATED}. Ingestion and
 * CRUD calls keep the raw {@link RejectedExecutionException}.
 */
final class BoundedJdbcCalls {

	static final Runnable NO_LISTENER = () -> {
	};

	private final Scheduler scheduler;

	private final Runnable rejectionListener;

	BoundedJdbcCalls(Scheduler scheduler, Runnable rejectionListener) {
		this.scheduler = scheduler;
		this.rejectionListener = rejectionListener;
	}

	/** A call off the query path: a rejection is counted and surfaces unchanged. */
	<T> Mono<T> call(Callable<T> callable) {
		return Mono.fromCallable(callable)
				.subscribeOn(scheduler)
				.doOnError(RejectedExecutionException.class, rejected -> rejectionListener.run());
	}

	/** A call on the query path: a rejection is counted and becomes {@link RetrievalCapacityExceededException}. */
	<T> Mono<T> retrieval(Callable<T> callable) {
		return call(callable).onErrorMap(RejectedExecutionException.class,
				rejected -> new RetrievalCapacityExceededException("pgvector retrieval scheduler is saturated",
						rejected));
	}

}
