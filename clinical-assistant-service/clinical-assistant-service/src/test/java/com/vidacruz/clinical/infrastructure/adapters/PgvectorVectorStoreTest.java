package com.vidacruz.clinical.infrastructure.adapters;

import static com.vidacruz.clinical.contract.AxisTextEmbeddings.axis;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.vidacruz.clinical.domain.exceptions.RetrievalCapacityExceededException;
import com.vidacruz.clinical.contract.AxisTextEmbeddings;
import com.vidacruz.clinical.domain.models.EvidenceChunk;
import com.vidacruz.clinical.domain.models.EvidenceFragment;
import com.vidacruz.clinical.domain.models.ScoredEvidenceFragment;
import com.vidacruz.clinical.infrastructure.db.VectorRepository;

import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

/**
 * CRUD and search through the adapter, with the repository mocked: no database. The SQL itself is covered against a
 * real pgvector by {@code VectorRepositoryTest} when Docker is available.
 */
class PgvectorVectorStoreTest {

	private final VectorRepository repository = mock(VectorRepository.class);

	private final AtomicReference<String> embeddingThread = new AtomicReference<>();

	/** Axis embeddings in two dimensions, recording the thread each call runs on. */
	private final EmbeddingModel embeddings = new EmbeddingProviderModel(new AxisTextEmbeddings(2), 2) {

		@Override
		public float[] embed(String text) {
			embeddingThread.set(Thread.currentThread().getName());
			return super.embed(text);
		}

		@Override
		public float[] embed(Document document) {
			embeddingThread.set(Thread.currentThread().getName());
			return super.embed(document);
		}

	};

	private Scheduler scheduler;

	private PgvectorVectorStoreAdapter adapter;

	private final EvidenceFragment fragment = EvidenceFragment.create(UUID.randomUUID(), 0, "PROTO-001",
			"Medidas iniciales", "texto", new float[] { 0.1f, 0.2f });

	@BeforeEach
	void setUp() {
		scheduler = Schedulers.newBoundedElastic(2, 10, "pgvector-jdbc-test");
		adapter = PgvectorVectorStoreAdapter.withPlainStore(repository, embeddings, scheduler);
	}

	@AfterEach
	void tearDown() {
		scheduler.dispose();
	}

	@Test
	void saveDelegatesToUpsertAndEmitsTheFragment() {
		when(repository.upsert(fragment)).thenReturn(fragment);

		StepVerifier.create(adapter.save(fragment)).expectNext(fragment).verifyComplete();

		verify(repository).upsert(fragment);
	}

	@Test
	void findByIdEmitsTheFragmentWhenPresent() {
		when(repository.findById(fragment.id())).thenReturn(Optional.of(fragment));

		StepVerifier.create(adapter.findById(fragment.id())).expectNext(fragment).verifyComplete();
	}

	@Test
	void findByIdCompletesEmptyWhenAbsent() {
		when(repository.findById(any(UUID.class))).thenReturn(Optional.empty());

		StepVerifier.create(adapter.findById(UUID.randomUUID())).verifyComplete();
	}

	@Test
	void deleteByIdReportsWhetherARowWasDeleted() {
		UUID missing = UUID.randomUUID();
		when(repository.deleteById(fragment.id())).thenReturn(true);
		when(repository.deleteById(missing)).thenReturn(false);

		StepVerifier.create(adapter.deleteById(fragment.id())).expectNext(true).verifyComplete();
		StepVerifier.create(adapter.deleteById(missing)).expectNext(false).verifyComplete();
	}

	@Test
	void similaritySearchEmbedsTheQueryTextAndReturnsTheRepositoryOrder() {
		EvidenceFragment second = EvidenceFragment.create(UUID.randomUUID(), 1, "PROTO-001", "Seguimiento", "otro",
				new float[] { 0.3f, 0.4f });
		when(repository.searchSimilarWithScores(new float[] { 1f, 0f }, 2))
				.thenReturn(List.of(new ScoredEvidenceFragment(fragment, 0.9d), new ScoredEvidenceFragment(second, 0.4d)));

		StepVerifier.create(adapter.similaritySearch(axis(0), 2)).expectNext(List.of(fragment, second))
				.verifyComplete();
		StepVerifier.create(adapter.similaritySearchWithScores(axis(0), 2))
				.assertNext(results -> assertThat(results).extracting(ScoredEvidenceFragment::score)
						.containsExactly(0.9d, 0.4d))
				.verifyComplete();
	}

	@Test
	void embeddingAndSearchRunOnTheBoundedSchedulerNotOnTheCallerThread() {
		when(repository.searchSimilarWithScores(any(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of());

		StepVerifier.create(adapter.similaritySearch(axis(0), 1)).expectNext(List.of()).verifyComplete();

		assertThat(embeddingThread.get()).startsWith("pgvector-jdbc-test").isNotEqualTo(Thread.currentThread().getName());
	}

	@Test
	void addEmbedsTheChunkAsADocumentAndUpsertsIt() {
		EvidenceChunk chunk = new EvidenceChunk(UUID.randomUUID(), UUID.randomUUID(), 2, "PROTO-001", "Seccion",
				axis(1));

		StepVerifier.create(adapter.add(chunk)).verifyComplete();

		ArgumentCaptor<EvidenceFragment> written = ArgumentCaptor.forClass(EvidenceFragment.class);
		verify(repository).upsert(written.capture());
		assertThat(written.getValue().id()).isEqualTo(chunk.id());
		assertThat(written.getValue().documentId()).isEqualTo(chunk.documentId());
		assertThat(written.getValue().chunkIndex()).isEqualTo(2);
		assertThat(written.getValue().content()).isEqualTo(axis(1));
		assertThat(written.getValue().embedding()).containsExactly(0f, 1f);
		assertThat(embeddingThread.get()).startsWith("pgvector-jdbc-test");
	}

	@Test
	void repositoryErrorsSurfaceAsErrorSignals() {
		when(repository.searchSimilarWithScores(any(), org.mockito.ArgumentMatchers.anyInt()))
				.thenThrow(new IllegalStateException("db down"));

		StepVerifier.create(adapter.similaritySearch(axis(0), 1)).expectError(IllegalStateException.class)
				.verify();
	}

	@Test
	void blockingCallRunsOnTheBoundedSchedulerNotOnTheCallerThread() {
		AtomicReference<String> repositoryThread = new AtomicReference<>();
		when(repository.findById(any(UUID.class))).thenAnswer(invocation -> {
			repositoryThread.set(Thread.currentThread().getName());
			return Optional.of(fragment);
		});

		StepVerifier.create(adapter.findById(fragment.id())).expectNext(fragment).verifyComplete();

		assertThat(repositoryThread.get()).startsWith("pgvector-jdbc-test").isNotEqualTo(Thread.currentThread().getName());
	}

	@Test
	void saturatedSchedulerFailsFastInsteadOfQueueingWithoutLimit() throws InterruptedException {
		// One thread and one queue slot: the first call runs, the second queues, the third must be rejected.
		Scheduler tiny = Schedulers.newBoundedElastic(1, 1, "pgvector-jdbc-tiny");
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		when(repository.findById(any(UUID.class))).thenAnswer(invocation -> {
			started.countDown();
			release.await(5, TimeUnit.SECONDS);
			return Optional.of(fragment);
		});
		PgvectorVectorStoreAdapter saturable = PgvectorVectorStoreAdapter.withPlainStore(repository, embeddings, tiny);
		try {
			saturable.findById(fragment.id()).subscribe();
			assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
			saturable.findById(fragment.id()).subscribe();

			StepVerifier.create(saturable.findById(fragment.id())).expectError(RejectedExecutionException.class)
					.verify();
		}
		finally {
			release.countDown();
			tiny.dispose();
		}
	}

	@Test
	void saturatedRetrievalIsReportedAndTranslatedToTheDomainException() throws InterruptedException {
		// One thread and one queue slot: block the thread, fill the slot, then the retrieval must be rejected.
		Scheduler tiny = Schedulers.newBoundedElastic(1, 1, "pgvector-jdbc-tiny");
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		AtomicInteger rejections = new AtomicInteger();
		PgvectorVectorStoreAdapter saturable = PgvectorVectorStoreAdapter.withPlainStore(repository, embeddings, tiny,
				rejections::incrementAndGet);
		try {
			tiny.schedule(() -> {
				started.countDown();
				awaitQuietly(release);
			});
			assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
			tiny.schedule(() -> {
			});

			StepVerifier.create(saturable.similaritySearchWithScores(axis(0), 4))
					.expectErrorSatisfies(error -> assertThat(error)
							.isInstanceOf(RetrievalCapacityExceededException.class)
							.hasCauseInstanceOf(RejectedExecutionException.class))
					.verify();
			StepVerifier.create(saturable.similaritySearch(axis(0), 4))
					.expectError(RetrievalCapacityExceededException.class)
					.verify();
			assertThat(rejections).hasValue(2);
		}
		finally {
			release.countDown();
			tiny.dispose();
		}
	}

	private static void awaitQuietly(CountDownLatch latch) {
		try {
			latch.await(5, TimeUnit.SECONDS);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

}
