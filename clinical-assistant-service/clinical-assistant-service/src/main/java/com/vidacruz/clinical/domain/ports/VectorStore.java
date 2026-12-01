package com.vidacruz.clinical.domain.ports;

import java.util.List;
import java.util.UUID;

import com.vidacruz.clinical.domain.models.EvidenceChunk;
import com.vidacruz.clinical.domain.models.EvidenceFragment;
import com.vidacruz.clinical.domain.models.ScoredEvidenceFragment;

import reactor.core.publisher.Mono;

/**
 * Evidence storage and similarity search. The signatures are reactive on purpose: implementations backed by blocking
 * JDBC must isolate the call off the event loop (ADR-04, NFR-01).
 */
public interface VectorStore {

	/**
	 * Embeds the chunk text as a document and inserts or updates the row by id. Idempotent: writing the same chunk
	 * again leaves one row.
	 */
	Mono<Void> add(EvidenceChunk chunk);

	/**
	 * Inserts or updates a fragment whose embedding is already computed. For seeding and migration with precomputed
	 * vectors only: it bypasses the store's embedding model, so the vector must come from the same model and task the
	 * store uses. The normal write path is {@link #add(EvidenceChunk)}, where the store embeds the text.
	 */
	Mono<EvidenceFragment> save(EvidenceFragment fragment);

	/** Emits the fragment, or completes empty when it does not exist. */
	Mono<EvidenceFragment> findById(UUID id);

	/** Emits {@code true} when a fragment was deleted, {@code false} when it did not exist. */
	Mono<Boolean> deleteById(UUID id);

	/**
	 * Nearest fragments to the query text, closest first. The store embeds the query itself. Empty list when the
	 * corpus is empty.
	 */
	Mono<List<EvidenceFragment>> similaritySearch(String query, int topK);

	/**
	 * Nearest fragments with relevance scores in [0, 1], closest first.
	 * Default keeps backward compatibility for stores that do not expose scores.
	 */
	default Mono<List<ScoredEvidenceFragment>> similaritySearchWithScores(String query, int topK) {
		return similaritySearch(query, topK)
				.map(results -> results.stream().map(fragment -> new ScoredEvidenceFragment(fragment, 1.0d)).toList());
	}

}
