package com.vidacruz.clinical.infrastructure.adapters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import com.vidacruz.clinical.domain.ports.EmbeddingProvider;
import com.vidacruz.clinical.domain.ports.TaskAwareEmbeddingProvider;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/** Task routing of the Spring AI {@code EmbeddingModel} over the domain embedding port. */
class EmbeddingProviderModelTest {

	private static final float[] QUERY_VECTOR = { 1f, 0f };

	private static final float[] DOCUMENT_VECTOR = { 0f, 1f };

	private static final float[] PLAIN_VECTOR = { 0.6f, 0.8f };

	/** Distinguishes the three entry points of the port by the vector each returns. */
	private static final class RecordingTaskAwareProvider implements TaskAwareEmbeddingProvider {

		final List<String> calls = new ArrayList<>();

		@Override
		public Mono<float[]> embed(String text) {
			calls.add("embed:" + text);
			return Mono.just(PLAIN_VECTOR);
		}

		@Override
		public Mono<float[]> embedQuery(String text) {
			calls.add("embedQuery:" + text);
			return Mono.just(QUERY_VECTOR);
		}

		@Override
		public Mono<float[]> embedDocument(String text) {
			calls.add("embedDocument:" + text);
			return Mono.just(DOCUMENT_VECTOR);
		}

	}

	@Test
	void taskAwareProviderGetsTheQueryTaskForTextAndTheDocumentTaskForDocuments() {
		RecordingTaskAwareProvider provider = new RecordingTaskAwareProvider();
		EmbeddingProviderModel model = new EmbeddingProviderModel(provider, 2);

		assertThat(model.embed("la pregunta")).isEqualTo(QUERY_VECTOR);
		assertThat(model.embed(new Document("el chunk"))).isEqualTo(DOCUMENT_VECTOR);

		assertThat(provider.calls).containsExactly("embedQuery:la pregunta", "embedDocument:el chunk");
	}

	@Test
	void plainProviderUsesItsSingleEmbedForBothSides() {
		List<String> calls = new ArrayList<>();
		EmbeddingProvider provider = text -> {
			calls.add(text);
			return Mono.just(PLAIN_VECTOR);
		};
		EmbeddingProviderModel model = new EmbeddingProviderModel(provider, 2);

		assertThat(model.embed("query")).isEqualTo(PLAIN_VECTOR);
		assertThat(model.embed(new Document("document"))).isEqualTo(PLAIN_VECTOR);

		assertThat(calls).containsExactly("query", "document");
	}

	@Test
	void callEmbedsEveryInstructionInOrderWithoutATask() {
		RecordingTaskAwareProvider provider = new RecordingTaskAwareProvider();
		EmbeddingProviderModel model = new EmbeddingProviderModel(provider, 2);

		EmbeddingResponse response = model.call(new EmbeddingRequest(List.of("uno", "dos"), null));

		assertThat(provider.calls).containsExactly("embed:uno", "embed:dos");
		assertThat(response.getResults()).extracting(result -> result.getIndex()).containsExactly(0, 1);
		assertThat(response.getResults()).extracting(result -> result.getOutput())
				.containsExactly(PLAIN_VECTOR, PLAIN_VECTOR);
	}

	@Test
	void dimensionsComeFromTheConfiguredValue() {
		assertThat(new EmbeddingProviderModel(new RecordingTaskAwareProvider(), 768).dimensions()).isEqualTo(768);
		assertThatThrownBy(() -> new EmbeddingProviderModel(new RecordingTaskAwareProvider(), 0))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void anEmptyProviderIsAnErrorNotANullVector() {
		EmbeddingProviderModel model = new EmbeddingProviderModel(text -> Mono.empty(), 2);

		assertThatThrownBy(() -> model.embed("x")).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void itRefusesToBlockOnAnEventLoopThread() {
		// A provider that really waits, like a WebClient call: a scalar Mono would short-circuit the block() check.
		EmbeddingProviderModel model = new EmbeddingProviderModel(
				text -> Mono.just(PLAIN_VECTOR).delayElement(java.time.Duration.ofMillis(10)), 2);

		Mono<float[]> onEventLoop = Mono.fromSupplier(() -> model.embed("x")).subscribeOn(Schedulers.parallel());

		assertThatThrownBy(onEventLoop::block).hasMessageContaining("not supported");
	}

	@Test
	void aProviderThatNeverAnswersFailsAfterTheConfiguredTimeout() {
		EmbeddingProviderModel model = new EmbeddingProviderModel(text -> Mono.never(), 2,
				java.time.Duration.ofMillis(200));

		long start = System.nanoTime();
		assertThatThrownBy(() -> model.embed("pregunta"))
				.isInstanceOf(EmbeddingProviderModel.EmbeddingTimeoutException.class)
				.hasMessageContaining("PT0.2S").hasMessageNotContaining("pregunta");
		assertThatThrownBy(() -> model.embed(new Document("chunk")))
				.isInstanceOf(EmbeddingProviderModel.EmbeddingTimeoutException.class);
		assertThat((System.nanoTime() - start) / 1_000_000L).isLessThan(5_000L);
	}

	@Test
	void theTimeoutMustBePositive() {
		assertThatThrownBy(() -> new EmbeddingProviderModel(text -> Mono.never(), 2, java.time.Duration.ZERO))
				.isInstanceOf(IllegalArgumentException.class);
	}

}
