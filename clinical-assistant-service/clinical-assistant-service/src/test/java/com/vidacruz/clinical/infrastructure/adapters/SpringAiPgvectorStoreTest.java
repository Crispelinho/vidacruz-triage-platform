package com.vidacruz.clinical.infrastructure.adapters;

import static com.vidacruz.clinical.contract.AxisTextEmbeddings.axis;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.vidacruz.clinical.contract.AxisTextEmbeddings;
import com.vidacruz.clinical.domain.models.EvidenceFragment;
import com.vidacruz.clinical.domain.models.ScoredEvidenceFragment;
import com.vidacruz.clinical.infrastructure.db.VectorRepository;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;

/**
 * The Spring AI vector store over a real pgvector: ordering, topK, threshold, metadata mapping, scores identical to
 * the repository's, idempotent add, delete and the observations. Skipped, not failed, without Docker.
 */
@Testcontainers(disabledWithoutDocker = true)
class SpringAiPgvectorStoreTest {

	private static final int DIMENSIONS = 768;

	@Container
	private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
			DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

	private static JdbcClient jdbc;

	private static VectorRepository repository;

	private static SpringAiPgvectorStore store;

	private static final List<String> observed = new ArrayList<>();

	private static final UUID DOCUMENT = UUID.randomUUID();

	@BeforeAll
	static void migrate() {
		DriverManagerDataSource dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(),
				POSTGRES.getUsername(), POSTGRES.getPassword());
		Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
		jdbc = JdbcClient.create(dataSource);
		repository = new VectorRepository(jdbc, DIMENSIONS);
		ObservationRegistry observations = ObservationRegistry.create();
		observations.observationConfig().observationHandler(new ObservationHandler<Observation.Context>() {

			@Override
			public boolean supportsContext(Observation.Context context) {
				return true;
			}

			@Override
			public void onStop(Observation.Context context) {
				observed.add(context.getName());
			}

		});
		store = SpringAiPgvectorStore.builder(repository,
				new EmbeddingProviderModel(new AxisTextEmbeddings(DIMENSIONS), DIMENSIONS))
				.observationRegistry(observations)
				.build();
	}

	@BeforeEach
	void clean() {
		jdbc.sql("TRUNCATE evidence_fragments").update();
		observed.clear();
	}

	private static Document chunk(int chunkIndex, String protocol, String section, String text) {
		return SpringAiPgvectorStore.toDocument(UUID.randomUUID(), DOCUMENT, chunkIndex, protocol, section, text);
	}

	private static SearchRequest search(String query, int topK, double threshold) {
		return SearchRequest.builder().query(query).topK(topK).similarityThreshold(threshold).build();
	}

	private void seedThreeChunks() {
		store.add(List.of(chunk(0, "EXACT", "Seccion A", axis(0)), chunk(1, "NEAR", "Seccion B", axis(0, 1, 0.3f)),
				chunk(2, "FAR", null, axis(7))));
	}

	@Test
	void searchEmbedsTheQueryAndReturnsClosestFirstHonoringTopK() {
		seedThreeChunks();

		List<Document> top2 = store.similaritySearch(search(axis(0), 2, 0.0));

		assertThat(top2).extracting(document -> document.getMetadata().get(SpringAiPgvectorStore.PROTOCOL))
				.containsExactly("EXACT", "NEAR");
		assertThat(store.similaritySearch(search(axis(0), 10, 0.0))).hasSize(3);
	}

	@Test
	void thresholdDropsHitsBelowIt() {
		seedThreeChunks();

		// EXACT scores 1.0, NEAR 1/sqrt(1.09) = 0.958, FAR 0.0.
		assertThat(store.similaritySearch(search(axis(0), 10, 0.5))).extracting(Document::getText)
				.containsExactly(axis(0), axis(0, 1, 0.3f));
		assertThat(store.similaritySearch(search(axis(0), 10, 0.99))).extracting(Document::getText)
				.containsExactly(axis(0));
	}

	@Test
	void hitsCarryMetadataTextAndTheSameScoresAsTheRepository() {
		seedThreeChunks();

		List<Document> documents = store.similaritySearch(search(axis(0), 3, 0.0));
		List<ScoredEvidenceFragment> direct = repository.searchSimilarWithScores(
				new AxisTextEmbeddings(DIMENSIONS).vector(axis(0)), 3);

		assertThat(documents).hasSameSizeAs(direct);
		for (int i = 0; i < documents.size(); i++) {
			Document document = documents.get(i);
			EvidenceFragment fragment = direct.get(i).fragment();
			assertThat(document.getScore()).isEqualTo(direct.get(i).score());
			assertThat(document.getId()).isEqualTo(fragment.id().toString());
			assertThat(document.getText()).isEqualTo(fragment.content());
			assertThat(document.getMetadata()).containsEntry(SpringAiPgvectorStore.DOCUMENT_ID, DOCUMENT.toString())
					.containsEntry(SpringAiPgvectorStore.CHUNK_INDEX, fragment.chunkIndex());
			assertThat(SpringAiPgvectorStore.toScoredFragment(document)).isEqualTo(direct.get(i));
		}
		assertThat(documents.get(0).getScore()).isCloseTo(1.0d, within(1e-6));
		assertThat(documents.get(1).getScore()).isCloseTo(1d / Math.sqrt(1.09d), within(1e-6));
		assertThat(documents.get(0).getMetadata()).containsEntry(SpringAiPgvectorStore.PROTOCOL, "EXACT")
				.containsEntry(SpringAiPgvectorStore.SECTION, "Seccion A");
		// A chunk without a section keeps no section key.
		assertThat(documents.get(2).getMetadata()).doesNotContainKey(SpringAiPgvectorStore.SECTION);
	}

	@Test
	void addIsIdempotentAndEmbedsTheDocument() {
		Document document = chunk(0, "PROTO-001", "Medidas", axis(3));

		store.add(List.of(document));
		store.add(List.of(document));

		assertThat(jdbc.sql("SELECT count(*) FROM evidence_fragments").query(Long.class).single()).isEqualTo(1L);
		EvidenceFragment stored = repository.findById(UUID.fromString(document.getId())).orElseThrow();
		assertThat(stored.embedding()).isEqualTo(new AxisTextEmbeddings(DIMENSIONS).vector(axis(3)));
		assertThat(stored.protocol()).isEqualTo("PROTO-001");
	}

	@Test
	void addRejectsADocumentWithoutItsChunkMetadata() {
		assertThatThrownBy(() -> store.add(List.of(new Document("sin metadatos"))))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void deleteByIdRemovesTheRow() {
		Document document = chunk(0, "PROTO-001", "Medidas", axis(3));
		store.add(List.of(document));

		store.delete(List.of(document.getId()));

		assertThat(repository.findById(UUID.fromString(document.getId()))).isEmpty();
	}

	@Test
	void filterExpressionsAreRejectedClearly() {
		var filter = new FilterExpressionBuilder().eq("protocol", "PROTO-001").build();

		assertThatThrownBy(() -> store.similaritySearch(
				SearchRequest.builder().query(axis(0)).topK(3).filterExpression(filter).build()))
				.isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("filter");
		assertThatThrownBy(() -> store.delete(filter)).isInstanceOf(UnsupportedOperationException.class)
				.hasMessageContaining("filter");
	}

	@Test
	void everyOperationIsObserved() {
		store.add(List.of(chunk(0, "PROTO-001", "Medidas", axis(3))));
		store.similaritySearch(search(axis(3), 1, 0.0));

		assertThat(observed).contains("db.vector.client.operation");
		assertThat(observed).hasSize(2);
	}

}
