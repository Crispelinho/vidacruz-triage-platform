package com.vidacruz.clinical.domain.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** B-4: fixed-window quota per API key. */
@DisplayName("CorpusIngestionQuota: per-key fixed window (B-4)")
class CorpusIngestionQuotaTest {

	private static final Instant START = Instant.parse("2026-11-30T12:00:00Z");

	private static Clock movableClock(AtomicReference<Instant> now) {
		return new Clock() {
			@Override
			public java.time.ZoneId getZone() {
				return ZoneOffset.UTC;
			}

			@Override
			public Clock withZone(java.time.ZoneId zone) {
				return this;
			}

			@Override
			public Instant instant() {
				return now.get();
			}
		};
	}

	@Test
	@DisplayName("a key may ingest up to the limit, then is refused until the window resets")
	void refusesAfterTheLimitUntilTheWindowResets() {
		AtomicReference<Instant> now = new AtomicReference<>(START);
		CorpusIngestionQuota quota = new CorpusIngestionQuota(2, Duration.ofHours(1), movableClock(now));

		assertThat(quota.tryAcquire("key-a")).isTrue();
		assertThat(quota.tryAcquire("key-a")).isTrue();
		assertThat(quota.tryAcquire("key-a")).isFalse();

		now.set(START.plus(Duration.ofMinutes(59)));
		assertThat(quota.tryAcquire("key-a")).isFalse();

		now.set(START.plus(Duration.ofHours(1)));
		assertThat(quota.tryAcquire("key-a")).isTrue();
	}

	@Test
	@DisplayName("one key exhausting its quota does not affect another key")
	void keysAreIndependent() {
		AtomicReference<Instant> now = new AtomicReference<>(START);
		CorpusIngestionQuota quota = new CorpusIngestionQuota(1, Duration.ofHours(1), movableClock(now));

		assertThat(quota.tryAcquire("key-a")).isTrue();
		assertThat(quota.tryAcquire("key-a")).isFalse();
		assertThat(quota.tryAcquire("key-b")).isTrue();
	}

	@Test
	@DisplayName("a rejected attempt does not consume quota")
	void rejectedAttemptsDoNotCount() {
		AtomicReference<Instant> now = new AtomicReference<>(START);
		CorpusIngestionQuota quota = new CorpusIngestionQuota(1, Duration.ofHours(1), movableClock(now));

		assertThat(quota.tryAcquire("key-a")).isTrue();
		assertThat(quota.tryAcquire("key-a")).isFalse();
		assertThat(quota.tryAcquire("key-a")).isFalse();

		now.set(START.plus(Duration.ofHours(1)));
		assertThat(quota.tryAcquire("key-a")).isTrue();
		assertThat(quota.tryAcquire("key-a")).isFalse();
	}

	@Test
	@DisplayName("a non-positive limit or window is rejected at construction")
	void rejectsInvalidConfiguration() {
		Clock clock = movableClock(new AtomicReference<>(START));

		assertThatThrownBy(() -> new CorpusIngestionQuota(0, Duration.ofHours(1), clock))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new CorpusIngestionQuota(1, Duration.ZERO, clock))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
