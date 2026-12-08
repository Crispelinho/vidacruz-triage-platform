package com.vidacruz.clinical.infrastructure.adapters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.vidacruz.clinical.domain.exceptions.RetrievalCapacityExceededException;
import com.vidacruz.clinical.domain.models.IngestedDocument;

import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

/**
 * The document adapter shares the bounded {@code pgvector-jdbc} scheduler, so its rejections must be counted like the
 * vector store's, and the retrieval-path lookup ({@code findTitles}) must surface as the 503 domain error.
 */
class JdbcClinicalDocumentAdapterSaturationTest {

	private final JdbcClient jdbc = mock(JdbcClient.class);

	private final AtomicInteger rejections = new AtomicInteger();

	private final CountDownLatch release = new CountDownLatch(1);

	private Scheduler saturated;

	private JdbcClinicalDocumentAdapter adapter;

	@BeforeEach
	void saturateTheScheduler() throws InterruptedException {
		// One thread and one queue slot: block the thread and fill the slot, so the next task is rejected.
		saturated = Schedulers.newBoundedElastic(1, 1, "pgvector-jdbc-documents-test");
		CountDownLatch started = new CountDownLatch(1);
		saturated.schedule(() -> {
			started.countDown();
			try {
				release.await(5, TimeUnit.SECONDS);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		});
		assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
		saturated.schedule(() -> {
		});
		adapter = new JdbcClinicalDocumentAdapter(jdbc, saturated, rejections::incrementAndGet);
	}

	@AfterEach
	void tearDown() {
		release.countDown();
		saturated.dispose();
	}

	@Test
	void findTitlesOnTheRetrievalPathBecomesTheDomainErrorAndIsCounted() {
		StepVerifier.create(adapter.findTitles(List.of(UUID.randomUUID())))
				.expectErrorSatisfies(error -> assertThat(error)
						.isInstanceOf(RetrievalCapacityExceededException.class)
						.hasCauseInstanceOf(RejectedExecutionException.class))
				.verify();

		assertThat(rejections).hasValue(1);
		verifyNoInteractions(jdbc);
	}

	@Test
	void ingestionCallsKeepTheRawRejectionButAreCounted() {
		StepVerifier.create(adapter.findById(UUID.randomUUID())).expectError(RejectedExecutionException.class)
				.verify();
		StepVerifier.create(adapter.saveIfAbsent(new IngestedDocument(UUID.randomUUID(), "PROTO-001", 1), "texto"))
				.expectError(RejectedExecutionException.class)
				.verify();

		assertThat(rejections).hasValue(2);
		verifyNoInteractions(jdbc);
	}

}
