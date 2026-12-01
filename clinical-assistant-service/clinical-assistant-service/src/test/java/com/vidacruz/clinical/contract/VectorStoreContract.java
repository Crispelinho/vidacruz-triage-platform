package com.vidacruz.clinical.contract;

import static com.vidacruz.clinical.contract.AxisTextEmbeddings.axis;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vidacruz.clinical.domain.models.EvidenceChunk;
import com.vidacruz.clinical.domain.models.EvidenceFragment;
import com.vidacruz.clinical.domain.models.ScoredEvidenceFragment;
import com.vidacruz.clinical.domain.ports.ScoredVectorStore;
import com.vidacruz.clinical.domain.ports.VectorStore;

/**
 * Behavior every {@link VectorStore} implementation must honor. Run against the in-memory fixture and the real
 * pgvector adapter, so the fixture cannot drift from the port's semantics. The stores embed with
 * {@link AxisTextEmbeddings}, so a query or chunk text selects an exact vector.
 */
public abstract class VectorStoreContract {

	protected static final int DIMENSIONS = 768;

	protected abstract VectorStore store();

	/** Unit vector along one axis, leaning toward another; never the zero vector. */
	protected static float[] vector(int axis, int leanAxis, float lean) {
		float[] vector = new float[DIMENSIONS];
		vector[axis] = 1f;
		if (leanAxis >= 0) {
			vector[leanAxis] = lean;
		}
		return vector;
	}

	protected static EvidenceFragment fragment(String protocol, float[] embedding) {
		return EvidenceFragment.create(UUID.randomUUID(), 0, protocol, "Seccion", "texto " + protocol, embedding);
	}

	@Test
	void saveThenFindByIdRoundTrips() {
		EvidenceFragment saved = fragment("PROTO-001", vector(0, -1, 0));

		assertThat(store().save(saved).block()).isEqualTo(saved);
		assertThat(store().findById(saved.id()).block()).isEqualTo(saved);
	}

	@Test
	void findByIdOfUnknownIdCompletesEmpty() {
		assertThat(store().findById(UUID.randomUUID()).blockOptional()).isEmpty();
	}

	@Test
	void deleteByIdReportsWhetherSomethingWasDeleted() {
		EvidenceFragment saved = fragment("PROTO-001", vector(0, -1, 0));
		store().save(saved).block();

		assertThat(store().deleteById(saved.id()).block()).isTrue();
		assertThat(store().deleteById(saved.id()).block()).isFalse();
		assertThat(store().findById(saved.id()).blockOptional()).isEmpty();
	}

	@Test
	void similaritySearchOnAnEmptyCorpusIsAnEmptyList() {
		assertThat(store().similaritySearch(axis(0), 4).block()).isEmpty();
	}

	@Test
	void similaritySearchReturnsClosestFirstAndHonorsTopK() {
		EvidenceFragment exact = fragment("EXACT", vector(0, -1, 0));
		EvidenceFragment near = fragment("NEAR", vector(0, 1, 0.3f));
		EvidenceFragment far = fragment("FAR", vector(0, 1, 2f));
		EvidenceFragment orthogonal = fragment("ORTHOGONAL", vector(5, -1, 0));
		for (EvidenceFragment fragment : List.of(orthogonal, far, exact, near)) {
			store().save(fragment).block();
		}

		List<EvidenceFragment> top3 = store().similaritySearch(axis(0), 3).block();

		assertThat(top3).extracting(EvidenceFragment::protocol).containsExactly("EXACT", "NEAR", "FAR");
		assertThat(store().similaritySearch(axis(0), 1).block()).extracting(EvidenceFragment::protocol)
				.containsExactly("EXACT");
	}

	@Test
	void topKLargerThanTheCorpusReturnsEverything() {
		store().save(fragment("A", vector(0, -1, 0))).block();
		store().save(fragment("B", vector(1, -1, 0))).block();

		assertThat(store().similaritySearch(axis(0), 20).block()).hasSize(2);
	}

	@Test
	void addEmbedsTheChunkTextAsADocumentAndIsIdempotent() {
		EvidenceChunk chunk = new EvidenceChunk(UUID.randomUUID(), UUID.randomUUID(), 3, "PROTO-ADD", "Seccion",
				axis(2));

		store().add(chunk).block();
		store().add(chunk).block();

		EvidenceFragment stored = store().findById(chunk.id()).block();
		assertThat(stored).isNotNull();
		assertThat(stored.embedding()).isEqualTo(vector(2, -1, 0));
		assertThat(stored.documentId()).isEqualTo(chunk.documentId());
		assertThat(stored.chunkIndex()).isEqualTo(3);
		assertThat(stored.protocol()).isEqualTo("PROTO-ADD");
		assertThat(stored.section()).isEqualTo("Seccion");
		assertThat(stored.content()).isEqualTo(axis(2));
		assertThat(store().similaritySearch(axis(2), 5).block()).hasSize(1);
	}

	@Test
	void similaritySearchWithScoresReturnsCosineSimilarityClosestFirst() {
		store().save(fragment("EXACT", vector(0, -1, 0))).block();
		store().save(fragment("NEAR", vector(0, 1, 0.3f))).block();
		store().save(fragment("ORTHOGONAL", vector(5, -1, 0))).block();

		List<ScoredEvidenceFragment> scored = ((ScoredVectorStore) store()).similaritySearchWithScores(axis(0), 3)
				.block();

		assertThat(scored).extracting(result -> result.fragment().protocol()).containsExactly("EXACT", "NEAR",
				"ORTHOGONAL");
		assertThat(scored.get(0).score()).isCloseTo(1.0d, within(1e-6));
		assertThat(scored.get(1).score()).isCloseTo(1d / Math.sqrt(1.09d), within(1e-6));
		assertThat(scored.get(2).score()).isCloseTo(0.0d, within(1e-6));
	}

}
