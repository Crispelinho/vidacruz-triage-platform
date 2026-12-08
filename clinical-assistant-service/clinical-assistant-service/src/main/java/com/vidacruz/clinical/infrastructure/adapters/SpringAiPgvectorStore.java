package com.vidacruz.clinical.infrastructure.adapters;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.AbstractVectorStoreBuilder;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.observation.AbstractObservationVectorStore;
import org.springframework.ai.vectorstore.observation.VectorStoreObservationContext;

import com.vidacruz.clinical.domain.models.EvidenceFragment;
import com.vidacruz.clinical.domain.models.ScoredEvidenceFragment;
import com.vidacruz.clinical.infrastructure.db.VectorRepository;

/**
 * Spring AI {@link org.springframework.ai.vectorstore.VectorStore} over the existing {@link VectorRepository}: the
 * retrieval path of the RAG pipeline. Search embeds the query text with the {@link EmbeddingModel} and runs the
 * repository's {@code NEAREST_SQL} (HNSW-friendly subquery with {@code LIMIT}; schema and migrations untouched).
 * Spring AI's own pgvector store is not used: it would bring a second schema contract and bypass the measured SQL
 * (ADR-04). {@link AbstractObservationVectorStore} supplies the Micrometer observations of the vector store
 * operations.
 *
 * <p><strong>Blocking.</strong> Embedding and JDBC both block. Callers go through {@code BoundedJdbcCalls} on the
 * {@code pgvector-jdbc} scheduler; never call this store from an event-loop thread.
 *
 * <p>Document mapping. Id is the chunk id (UUID text), text is the chunk content, metadata carries
 * {@value #DOCUMENT_ID}, {@value #CHUNK_INDEX}, {@value #PROTOCOL} and {@value #SECTION} (the last two only when
 * present). Search results add the {@code score} and the stored vector under {@value #EMBEDDING} (a {@code float[]},
 * so the domain fragment can be rebuilt unchanged). Filter expressions are not supported.
 */
public class SpringAiPgvectorStore extends AbstractObservationVectorStore {

	public static final String DOCUMENT_ID = "document_id";

	public static final String CHUNK_INDEX = "chunk_index";

	public static final String PROTOCOL = "protocol";

	public static final String SECTION = "section";

	/** Search results only: the stored embedding as a {@code float[]}. */
	public static final String EMBEDDING = "embedding";

	private final VectorRepository repository;

	private final int dimensions;

	protected SpringAiPgvectorStore(Builder builder) {
		super(builder);
		this.repository = Objects.requireNonNull(builder.repository, "repository");
		this.dimensions = builder.getEmbeddingModel().dimensions();
	}

	public static Builder builder(VectorRepository repository, EmbeddingModel embeddingModel) {
		// Redacting convention by default: the raw query must never become a span tag (see its javadoc).
		return new Builder(repository, embeddingModel).customObservationConvention(
				new QueryRedactingVectorStoreObservationConvention());
	}

	@Override
	public void doAdd(List<Document> documents) {
		for (Document document : documents) {
			repository.upsert(toFragment(document, embeddingModel.embed(document)));
		}
	}

	@Override
	public void doDelete(List<String> idList) {
		for (String id : idList) {
			repository.deleteById(UUID.fromString(id));
		}
	}

	@Override
	protected void doDelete(Filter.Expression filterExpression) {
		throw new UnsupportedOperationException("delete by filter expression is not supported");
	}

	@Override
	public List<Document> doSimilaritySearch(SearchRequest request) {
		if (request.hasFilterExpression()) {
			throw new UnsupportedOperationException("filter expressions are not supported");
		}
		List<ScoredEvidenceFragment> nearest = repository
				.searchSimilarWithScores(embeddingModel.embed(request.getQuery()), request.getTopK());
		double threshold = request.getSimilarityThreshold();
		List<Document> documents = new ArrayList<>(nearest.size());
		for (ScoredEvidenceFragment scored : nearest) {
			if (scored.score() >= threshold) {
				documents.add(toDocument(scored));
			}
		}
		return documents;
	}

	@Override
	public VectorStoreObservationContext.Builder createObservationContextBuilder(String operationName) {
		return VectorStoreObservationContext.builder("pgvector", operationName)
				.collectionName("evidence_fragments")
				.dimensions(dimensions)
				.fieldName("embedding")
				.similarityMetric("cosine");
	}

	/** Chunk to Spring AI document (no embedding: the store computes it). */
	public static Document toDocument(UUID id, UUID documentId, int chunkIndex, String protocol, String section,
			String content) {
		return Document.builder().id(id.toString()).text(content)
				.metadata(metadata(documentId, chunkIndex, protocol, section)).build();
	}

	/** Search hit to Spring AI document, with score and the stored vector. */
	static Document toDocument(ScoredEvidenceFragment scored) {
		EvidenceFragment fragment = scored.fragment();
		Map<String, Object> metadata = metadata(fragment.documentId(), fragment.chunkIndex(), fragment.protocol(),
				fragment.section());
		metadata.put(EMBEDDING, fragment.embedding());
		return Document.builder().id(fragment.id().toString()).text(fragment.content()).metadata(metadata)
				.score(scored.score()).build();
	}

	/** Search hit back to the domain fragment and its score. */
	public static ScoredEvidenceFragment toScoredFragment(Document document) {
		Map<String, Object> metadata = document.getMetadata();
		EvidenceFragment fragment = new EvidenceFragment(UUID.fromString(document.getId()),
				UUID.fromString((String) metadata.get(DOCUMENT_ID)), ((Number) metadata.get(CHUNK_INDEX)).intValue(),
				(String) metadata.get(PROTOCOL), (String) metadata.get(SECTION), document.getText(),
				embeddingOf(document));
		Double score = document.getScore();
		return new ScoredEvidenceFragment(fragment, score == null ? 0.0d : score);
	}

	private static float[] embeddingOf(Document document) {
		Object embedding = document.getMetadata().get(EMBEDDING);
		if (embedding instanceof float[] vector) {
			return vector;
		}
		throw new IllegalArgumentException("document " + document.getId() + " has no float[] '" + EMBEDDING
				+ "' metadata (found " + (embedding == null ? "none" : embedding.getClass().getName()) + ")");
	}

	private static Map<String, Object> metadata(UUID documentId, int chunkIndex, String protocol, String section) {
		Map<String, Object> metadata = new HashMap<>();
		metadata.put(DOCUMENT_ID, documentId.toString());
		metadata.put(CHUNK_INDEX, chunkIndex);
		if (protocol != null) {
			metadata.put(PROTOCOL, protocol);
		}
		if (section != null) {
			metadata.put(SECTION, section);
		}
		return metadata;
	}

	private static EvidenceFragment toFragment(Document document, float[] embedding) {
		Map<String, Object> metadata = document.getMetadata();
		Object documentId = metadata.get(DOCUMENT_ID);
		Object chunkIndex = metadata.get(CHUNK_INDEX);
		if (documentId == null || chunkIndex == null) {
			throw new IllegalArgumentException(
					"document " + document.getId() + " needs " + DOCUMENT_ID + " and " + CHUNK_INDEX + " metadata");
		}
		return new EvidenceFragment(UUID.fromString(document.getId()), UUID.fromString(documentId.toString()),
				((Number) chunkIndex).intValue(), (String) metadata.get(PROTOCOL), (String) metadata.get(SECTION),
				document.getText(), embedding);
	}

	public static final class Builder extends AbstractVectorStoreBuilder<Builder> {

		private final VectorRepository repository;

		private Builder(VectorRepository repository, EmbeddingModel embeddingModel) {
			super(embeddingModel);
			this.repository = repository;
		}

		@Override
		public SpringAiPgvectorStore build() {
			return new SpringAiPgvectorStore(this);
		}

	}

}
