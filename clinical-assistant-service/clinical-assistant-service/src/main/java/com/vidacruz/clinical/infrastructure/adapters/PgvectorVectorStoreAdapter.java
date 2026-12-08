package com.vidacruz.clinical.infrastructure.adapters;

import java.util.List;
import java.util.UUID;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;

import com.vidacruz.clinical.domain.exceptions.RetrievalCapacityExceededException;
import com.vidacruz.clinical.domain.models.EvidenceChunk;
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
 * Reactive facade over the Spring AI {@link org.springframework.ai.vectorstore.VectorStore} (retrieval and document
 * ingestion) and the blocking JDBC {@link VectorRepository} (CRUD and the citation index), ADR-04 option A. Query text
 * and chunk text go to the Spring AI store, which embeds them and runs the SQL; both the embedding and the JDBC call
 * run inside one task on the injected bounded scheduler, so the Netty event loop never blocks (NFR-01). When the scheduler's queue is full, subscription
 * fails fast with a {@code RejectedExecutionException} instead of queueing without limit. Every rejection is reported
 * to the rejection listener; on the two retrieval methods it is also translated to
 * {@link RetrievalCapacityExceededException}, which the API maps to a 503.
 */
public class PgvectorVectorStoreAdapter implements ScoredVectorStore, VectorStore, CorpusIndexSource {

	private final VectorRepository repository;

	private final org.springframework.ai.vectorstore.VectorStore aiStore;

	private final BoundedJdbcCalls jdbc;

	public PgvectorVectorStoreAdapter(VectorRepository repository,
			org.springframework.ai.vectorstore.VectorStore aiStore, Scheduler jdbcScheduler,
			Runnable rejectionListener) {
		this.repository = repository;
		this.aiStore = aiStore;
		this.jdbc = new BoundedJdbcCalls(jdbcScheduler, rejectionListener);
	}

	/** Test factory: wraps the repository in a plain (non-observed) Spring AI store embedding with the given model. */
	public static PgvectorVectorStoreAdapter withPlainStore(VectorRepository repository, EmbeddingModel embeddingModel,
			Scheduler jdbcScheduler) {
		return withPlainStore(repository, embeddingModel, jdbcScheduler, BoundedJdbcCalls.NO_LISTENER);
	}

	public static PgvectorVectorStoreAdapter withPlainStore(VectorRepository repository, EmbeddingModel embeddingModel,
			Scheduler jdbcScheduler, Runnable rejectionListener) {
		return new PgvectorVectorStoreAdapter(repository, SpringAiPgvectorStore.builder(repository, embeddingModel).build(),
				jdbcScheduler, rejectionListener);
	}

	@Override
	public Mono<Void> add(EvidenceChunk chunk) {
		Document document = SpringAiPgvectorStore.toDocument(chunk.id(), chunk.documentId(), chunk.chunkIndex(),
				chunk.protocol(), chunk.section(), chunk.content());
		return jdbc.call(() -> {
			aiStore.add(List.of(document));
			return Boolean.TRUE;
		}).then();
	}

	@Override
	public Mono<EvidenceFragment> save(EvidenceFragment fragment) {
		return jdbc.call(() -> repository.upsert(fragment));
	}

	@Override
	public Mono<EvidenceFragment> findById(UUID id) {
		// A null from the callable completes the Mono empty.
		return jdbc.call(() -> repository.findById(id).orElse(null));
	}

	@Override
	public Mono<Boolean> deleteById(UUID id) {
		return jdbc.call(() -> repository.deleteById(id));
	}

	@Override
	public Mono<List<EvidenceFragment>> similaritySearch(String query, int topK) {
		return similaritySearchWithScores(query, topK)
				.map(results -> results.stream().map(ScoredEvidenceFragment::fragment).toList());
	}

	@Override
	public Mono<List<ScoredEvidenceFragment>> similaritySearchWithScores(String query, int topK) {
		return jdbc.retrieval(() -> {
			if (topK < 1) {
				throw new IllegalArgumentException("topK must be positive");
			}
			// Similarity threshold stays at "accept all": the RN-05 gate is applied by the domain services.
			SearchRequest request = SearchRequest.builder().query(query).topK(topK)
					.similarityThreshold(SearchRequest.SIMILARITY_THRESHOLD_ACCEPT_ALL).build();
			return aiStore.similaritySearch(request).stream().map(SpringAiPgvectorStore::toScoredFragment).toList();
		});
	}

	@Override
	public Mono<List<ProtocolSection>> protocolSections() {
		return jdbc.call(repository::protocolSections);
	}

}
