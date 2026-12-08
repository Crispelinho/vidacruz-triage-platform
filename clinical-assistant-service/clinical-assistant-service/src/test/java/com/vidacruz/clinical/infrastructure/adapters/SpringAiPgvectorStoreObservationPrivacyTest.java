package com.vidacruz.clinical.infrastructure.adapters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.observation.DefaultVectorStoreObservationConvention;

import com.vidacruz.clinical.contract.AxisTextEmbeddings;
import com.vidacruz.clinical.domain.models.EvidenceFragment;
import com.vidacruz.clinical.domain.models.ScoredEvidenceFragment;
import com.vidacruz.clinical.infrastructure.db.VectorRepository;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;

/**
 * Privacy: the clinical question and the retrieved text must never reach an observation key, because the OTel bridge
 * exports keys as span tags. Docker-free: the repository is mocked.
 */
class SpringAiPgvectorStoreObservationPrivacyTest {

	private static final String QUERY = "axis 0 lean 1 0.5 paciente Juan Perez DNI 12345678 dolor toracico";

	private static final String CONTENT = "contenido clinico confidencial del protocolo";

	private record Seen(String name, String contextualName, List<KeyValue> keyValues) {
	}

	private final List<Seen> seen = new ArrayList<>();

	private ObservationRegistry registry() {
		ObservationRegistry registry = ObservationRegistry.create();
		registry.observationConfig().observationHandler(new ObservationHandler<Observation.Context>() {

			@Override
			public boolean supportsContext(Observation.Context context) {
				return true;
			}

			@Override
			public void onStop(Observation.Context context) {
				List<KeyValue> all = new ArrayList<>();
				context.getAllKeyValues().forEach(all::add);
				seen.add(new Seen(context.getName(), context.getContextualName(), all));
			}

		});
		return registry;
	}

	private SpringAiPgvectorStore store(boolean redacting) {
		VectorRepository repository = mock(VectorRepository.class);
		EvidenceFragment fragment = EvidenceFragment.create(UUID.randomUUID(), 0, "PROTO-001", "Seccion", CONTENT,
				new float[] { 1f, 0f });
		when(repository.searchSimilarWithScores(any(), anyInt()))
				.thenReturn(List.of(new ScoredEvidenceFragment(fragment, 0.9d)));
		var builder = SpringAiPgvectorStore.builder(repository,
				new EmbeddingProviderModel(new AxisTextEmbeddings(2), 2)).observationRegistry(registry());
		if (!redacting) {
			builder.customObservationConvention(new DefaultVectorStoreObservationConvention());
		}
		return builder.build();
	}

	@Test
	void noObservationKeyCarriesTheQueryTheContentOrTheMetadata() {
		SpringAiPgvectorStore store = store(true);

		List<Document> hits = store.similaritySearch(SearchRequest.builder().query(QUERY).topK(3).build());
		store.add(List.of(SpringAiPgvectorStore.toDocument(UUID.randomUUID(), UUID.randomUUID(), 0, "PROTO-001",
				"Seccion", CONTENT)));

		assertThat(hits).hasSize(1);
		assertThat(seen).as("the observations are still emitted").hasSize(2);
		assertThat(seen).allSatisfy(observation -> {
			assertThat(observation.name()).isEqualTo("db.vector.client.operation");
			assertThat(observation.keyValues()).isNotEmpty();
			assertThat(observation.contextualName()).doesNotContain("Juan").doesNotContain("DNI");
			for (KeyValue keyValue : observation.keyValues()) {
				assertThat(keyValue.getKey()).isNotEqualTo("db.vector.query.content");
				assertThat(keyValue.getValue()).doesNotContain("Juan").doesNotContain("12345678")
						.doesNotContain("toracico").doesNotContain("confidencial").doesNotContain("PROTO-001");
			}
		});
	}

	/** Guards the guard: Spring AI's own convention does export the query, so the redaction is what protects us. */
	@Test
	void theDefaultConventionWouldHaveLeakedTheQuery() {
		store(false).similaritySearch(SearchRequest.builder().query(QUERY).topK(3).build());

		assertThat(seen).anySatisfy(observation -> assertThat(observation.keyValues())
				.anyMatch(keyValue -> keyValue.getValue().contains("Juan Perez")));
	}

	@Test
	void aSearchHitWithoutItsVectorFailsWithAClearMessage() {
		Document noVector = Document.builder().id(UUID.randomUUID().toString()).text("x")
				.metadata(SpringAiPgvectorStore.DOCUMENT_ID, UUID.randomUUID().toString())
				.metadata(SpringAiPgvectorStore.CHUNK_INDEX, 0).score(0.5d).build();

		assertThatThrownBy(() -> SpringAiPgvectorStore.toScoredFragment(noVector))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("float[]")
				.hasMessageContaining("embedding");
	}

}
