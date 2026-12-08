package com.vidacruz.clinical.domain.services;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * B-4: fixed-window quota of documents per API key. Each key gets {@code maxPerWindow} accepted ingestions per window;
 * the window starts at the key's first accepted request and resets once it has elapsed.
 *
 * <p>State is in this process only. With several replicas each pod enforces the quota on its own, so the effective
 * limit is up to {@code replicas x maxPerWindow}. A shared counter (Redis) is the follow-up if that matters.
 */
public class CorpusIngestionQuota {

	private final int maxPerWindow;

	private final Duration window;

	private final Clock clock;

	private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

	public CorpusIngestionQuota(int maxPerWindow, Duration window, Clock clock) {
		if (maxPerWindow < 1) {
			throw new IllegalArgumentException("maxPerWindow must be at least 1");
		}
		if (window == null || window.isZero() || window.isNegative()) {
			throw new IllegalArgumentException("window must be positive");
		}
		this.maxPerWindow = maxPerWindow;
		this.window = Objects.requireNonNull(window, "window");
		this.clock = Objects.requireNonNull(clock, "clock");
	}

	/** Takes one unit from the key's window. Returns {@code false} when the window is already full. */
	public boolean tryAcquire(String keyId) {
		Objects.requireNonNull(keyId, "keyId");
		Instant now = clock.instant();
		boolean[] granted = { false };
		buckets.compute(keyId, (id, bucket) -> {
			Bucket current = (bucket == null || !now.isBefore(bucket.windowStart().plus(window)))
					? new Bucket(now, 0) : bucket;
			if (current.used() < maxPerWindow) {
				granted[0] = true;
				return new Bucket(current.windowStart(), current.used() + 1);
			}
			return current;
		});
		return granted[0];
	}

	private record Bucket(Instant windowStart, int used) {
	}

}
