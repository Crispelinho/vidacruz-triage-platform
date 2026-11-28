package com.vidacruz.clinical.domain.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.vidacruz.clinical.domain.exceptions.InvalidCorpusRequestException;
import com.vidacruz.clinical.domain.ports.EmbeddingProvider;
import com.vidacruz.clinical.infrastructure.adapters.FixtureEmbeddingAdapter;
import com.vidacruz.clinical.infrastructure.adapters.FixtureVectorStoreAdapter;
import com.vidacruz.clinical.infrastructure.adapters.InMemoryClinicalDocumentAdapter;

import reactor.test.StepVerifier;

/** B-4: ingestion is capped in size and in chunks, and a rejected document never reaches the embedding model. */
@DisplayName("CorpusIngestionService: size and embedding cost limits (B-4)")
class CorpusIngestionLimitsTest {

	private final AtomicInteger embeddingCalls = new AtomicInteger();

	private final CorpusIngestionService ingestion = new CorpusIngestionService(
			new TextChunker(), counting(new FixtureEmbeddingAdapter(16)), new FixtureVectorStoreAdapter(),
			new InMemoryClinicalDocumentAdapter());

	private EmbeddingProvider counting(EmbeddingProvider delegate) {
		return text -> {
			embeddingCalls.incrementAndGet();
			return delegate.embed(text);
		};
	}

	@Test
	@DisplayName("content longer than MAX_CONTENT_LENGTH is rejected before any embedding call")
	void contentAboveTheLimitIsRejected() {
		String tooLong = "x".repeat(CorpusIngestionService.MAX_CONTENT_LENGTH + 1);

		StepVerifier.create(ingestion.ingestDocument("PROTO-BIG", tooLong))
				.expectError(InvalidCorpusRequestException.class)
				.verify();
		assertThat(embeddingCalls).hasValue(0);
	}

	@Test
	@DisplayName("content exactly at MAX_CONTENT_LENGTH is accepted")
	void contentAtTheLimitIsAccepted() {
		String atLimit = "x".repeat(CorpusIngestionService.MAX_CONTENT_LENGTH);

		StepVerifier.create(ingestion.ingestDocument("PROTO-EDGE", atLimit))
				.assertNext(doc -> assertThat(doc.chunksCount()).isEqualTo(1))
				.verifyComplete();
	}

	@Test
	@DisplayName("a document that splits into more than MAX_CHUNKS_PER_DOCUMENT chunks is rejected before embedding")
	void tooManyChunksAreRejectedBeforeEmbedding() {
		// Two-character words keep the text under MAX_CONTENT_LENGTH while producing about 78 default chunks.
		String manyChunks = "a ".repeat(20_000);
		assertThat(manyChunks.length()).isLessThanOrEqualTo(CorpusIngestionService.MAX_CONTENT_LENGTH);

		StepVerifier.create(ingestion.ingestDocument("PROTO-MANY", manyChunks))
				.expectErrorSatisfies(error -> assertThat(error)
						.isInstanceOf(InvalidCorpusRequestException.class)
						.hasMessageContaining("chunks"))
				.verify();
		assertThat(embeddingCalls).hasValue(0);
	}
}
