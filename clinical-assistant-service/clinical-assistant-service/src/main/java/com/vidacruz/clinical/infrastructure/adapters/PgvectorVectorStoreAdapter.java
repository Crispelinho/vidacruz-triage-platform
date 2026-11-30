package com.vidacruz.clinical.infrastructure.adapters;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.RejectedExecutionException;

import com.vidacruz.clinical.domain.exceptions.RetrievalCapacityExceededException;
import com.vidacruz.clinical.domain.models.EvidenceFragment;
import com.vidacruz.clinical.domain.models.ProtocolSection;
import com.vidacruz.clinical.domain.models.ScoredEvidenceFragment;
import com.vidacruz.clinical.domain.ports.CorpusIndexSource;
import com.vidacruz.clinical.domain.ports.ScoredVectorStore;
import com.vidacruz.clinical.domain.ports.VectorStore;
import com.vidacruz.clinical.infrastructure.db.VectorRepository;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

/**
 * Reactive facade over the blocking JDBC {@link VectorRepository} (ADR-04, option A). Every call runs on the injected
 * bounded scheduler, so the Netty event loop never blocks (NFR-01). When the scheduler's queue is full, subscription
 * fails fast with a {@code RejectedExecutionException} instead of queueing without limit. Every rejection is reported
 * to the rejection listener; on the two retrieval methods it is also translated to
 * {@link RetrievalCapacityExceededException}, which the API maps to a 503.
 */
public class PgvectorVectorStoreAdapter implements ScoredVectorStore, VectorStore, CorpusIndexSource {

	private final VectorRepository repository;

	private final Scheduler jdbcScheduler;

	private final Runnable rejectionListener;

	public PgvectorVectorStoreAdapter(VectorRepository repository, Scheduler jdbcScheduler) {
		this(repository, jdbcScheduler, () -> {
		});
	}

	public PgvectorVectorStoreAdapter(VectorRepository repository, Scheduler jdbcScheduler,
			Runnable rejectionListener) {
		this.repository = repository;
		this.jdbcScheduler = jdbcScheduler;
		this.rejectionListener = rejectionListener;
	}

	@Override
	public Mono<EvidenceFragment> save(EvidenceFragment fragment) {
		return onJdbcScheduler(() -> repository.upsert(fragment));
	}

	@Override
	public Mono<EvidenceFragment> findById(UUID id) {
		// A null from the callable completes the Mono empty.
		return onJdbcScheduler(() -> repository.findById(id).orElse(null));
	}

	@Override
	public Mono<Boolean> deleteById(UUID id) {
		return onJdbcScheduler(() -> repository.deleteById(id));
	}

	@Override
	public Mono<List<EvidenceFragment>> similaritySearch(float[] queryEmbedding, int topK) {
		return retrieval(() -> repository.searchSimilar(queryEmbedding, topK));
	}

	@Override
	public Mono<List<ScoredEvidenceFragment>> similaritySearchWithScores(float[] queryEmbedding, int topK) {
		return retrieval(() -> repository.searchSimilarWithScores(queryEmbedding, topK));
	}

	@Override
	public Mono<List<ProtocolSection>> protocolSections() {
		return onJdbcScheduler(repository::protocolSections);
	}

	private <T> Mono<T> onJdbcScheduler(Callable<T> call) {
		return Mono.fromCallable(call)
				.subscribeOn(jdbcScheduler)
				.doOnError(RejectedExecutionException.class, rejected -> rejectionListener.run());
	}

	private <T> Mono<T> retrieval(Callable<T> call) {
		return onJdbcScheduler(call).onErrorMap(RejectedExecutionException.class,
				rejected -> new RetrievalCapacityExceededException("pgvector retrieval scheduler is saturated",
						rejected));
	}

}
