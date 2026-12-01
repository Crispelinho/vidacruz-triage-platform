package com.vidacruz.clinical.infrastructure.adapters;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import com.vidacruz.clinical.domain.ports.EmbeddingProvider;
import com.vidacruz.clinical.domain.ports.TaskAwareEmbeddingProvider;

import reactor.core.publisher.Mono;

/**
 * Spring AI {@link EmbeddingModel} over the domain {@link EmbeddingProvider} port (lexical by default, Gemini when
 * selected, fixture in tests). It lets Spring AI's retrieval abstractions use the embedding model chosen under ADR-05
 * without a second model configuration.
 *
 * <p>Task routing follows the port: {@link #embed(String)} is the query side and {@link #embed(Document)} the document
 * side. A {@link TaskAwareEmbeddingProvider} gets {@code embedQuery} / {@code embedDocument}; any other provider uses
 * its single {@code embed}. {@link #call(EmbeddingRequest)} is the generic entry point (used by
 * {@code embed(List<String>)} and {@code embedForResponse}); it carries no task, so it uses the provider's plain
 * {@code embed}.
 *
 * <p><strong>Blocking.</strong> Every method blocks on the reactive provider, for at most the configured timeout
 * ({@code clinical.vector-store.embedding-timeout}); past it the call fails with {@link EmbeddingTimeoutException}. It may only run on a thread where
 * blocking is allowed, in practice the bounded {@code pgvector-jdbc} scheduler (see {@code BoundedJdbcCalls}).
 * BlockHound fails any call on an event-loop thread.
 */
public class EmbeddingProviderModel implements EmbeddingModel {

	/** Upper bound for one embedding call when none is configured. */
	public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);

	private final EmbeddingProvider provider;

	private final int dimensions;

	private final Duration timeout;

	public EmbeddingProviderModel(EmbeddingProvider provider, int dimensions) {
		this(provider, dimensions, DEFAULT_TIMEOUT);
	}

	/**
	 * @param timeout longest a single embedding call may hold the calling thread; the calling thread is one of the few
	 *                {@code pgvector-jdbc} threads, so a hung provider must not pin it
	 */
	public EmbeddingProviderModel(EmbeddingProvider provider, int dimensions, Duration timeout) {
		this.provider = Objects.requireNonNull(provider, "provider");
		if (dimensions < 1) {
			throw new IllegalArgumentException("dimensions must be positive");
		}
		this.dimensions = dimensions;
		Objects.requireNonNull(timeout, "timeout");
		if (timeout.isZero() || timeout.isNegative()) {
			throw new IllegalArgumentException("timeout must be positive");
		}
		this.timeout = timeout;
	}

	/** The provider did not answer within the configured bound. Carries no text. */
	public static class EmbeddingTimeoutException extends IllegalStateException {

		EmbeddingTimeoutException(Duration timeout) {
			super("embedding provider did not answer within " + timeout);
		}

	}

	/** Query-side embedding. */
	@Override
	public float[] embed(String text) {
		return await(provider instanceof TaskAwareEmbeddingProvider aware ? aware.embedQuery(text)
				: provider.embed(text));
	}

	/** Document-side embedding of the document text. */
	@Override
	public float[] embed(Document document) {
		String text = document.getText();
		return await(provider instanceof TaskAwareEmbeddingProvider aware ? aware.embedDocument(text)
				: provider.embed(text));
	}

	@Override
	public EmbeddingResponse call(EmbeddingRequest request) {
		List<Embedding> embeddings = new ArrayList<>();
		List<String> instructions = request.getInstructions();
		for (int i = 0; i < instructions.size(); i++) {
			embeddings.add(new Embedding(await(provider.embed(instructions.get(i))), i));
		}
		return new EmbeddingResponse(embeddings);
	}

	@Override
	public int dimensions() {
		return dimensions;
	}

	private float[] await(Mono<float[]> embedding) {
		return require(embedding.timeout(timeout, Mono.error(() -> new EmbeddingTimeoutException(timeout))).block());
	}

	private static float[] require(float[] embedding) {
		if (embedding == null) {
			throw new IllegalStateException("embedding provider completed without a vector");
		}
		return embedding;
	}

}
