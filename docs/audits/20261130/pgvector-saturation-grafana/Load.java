import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Closed-loop HTTP load against GET /clinical/corpus/retrieve: keeps `concurrency` requests in flight for
 * `seconds`. Prints one JSON line per phase with status counts and client-side latency percentiles.
 * Usage: java Load.java <baseUrl> <phase> <concurrency> <seconds>   (API key from env LOAD_API_KEY)
 */
public class Load {

	private static final String[] QUERIES = { "crisis hipertensiva", "manejo inicial de crisis hipertensiva",
			"primer antibiotico en sepsis", "sepsis qsofa", "deshidratacion pediatrica", "rehidratacion oral nino",
			"lactato y hemocultivos", "presion arterial reposo" };

	public static void main(String[] args) throws Exception {
		String base = args[0];
		String phase = args[1];
		int concurrency = Integer.parseInt(args[2]);
		long seconds = Long.parseLong(args[3]);
		String key = System.getenv("LOAD_API_KEY");
		HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
				.version(HttpClient.Version.HTTP_1_1).build();
		Semaphore permits = new Semaphore(concurrency);
		Map<String, AtomicLong> statuses = new ConcurrentHashMap<>();
		ConcurrentLinkedQueue<Long> latencies = new ConcurrentLinkedQueue<>();
		Instant start = Instant.now();
		Instant end = start.plusSeconds(seconds);
		long sent = 0;
		while (Instant.now().isBefore(end)) {
			permits.acquire();
			String query = QUERIES[(int) (sent % QUERIES.length)];
			HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/clinical/corpus/retrieve?query="
					+ URLEncoder.encode(query, StandardCharsets.UTF_8)))
					.timeout(Duration.ofSeconds(30)).header("X-API-Key", key).GET().build();
			long t0 = System.nanoTime();
			client.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, error) -> {
				latencies.add((System.nanoTime() - t0) / 1_000_000);
				String bucket = error != null ? "error:" + error.getClass().getSimpleName()
						: String.valueOf(response.statusCode());
				statuses.computeIfAbsent(bucket, k -> new AtomicLong()).incrementAndGet();
				permits.release();
			});
			sent++;
		}
		permits.acquire(concurrency);
		List<Long> sorted = new ArrayList<>(latencies);
		Collections.sort(sorted);
		Map<String, Long> counts = new TreeMap<>();
		statuses.forEach((k, v) -> counts.put(k, v.get()));
		System.out.printf("{\"phase\":\"%s\",\"start\":\"%s\",\"end\":\"%s\",\"concurrency\":%d,\"requests\":%d,"
				+ "\"statuses\":%s,\"p50_ms\":%d,\"p95_ms\":%d,\"p99_ms\":%d,\"max_ms\":%d}%n", phase, start,
				Instant.now(), concurrency, sent, json(counts), pct(sorted, 50), pct(sorted, 95), pct(sorted, 99),
				sorted.isEmpty() ? 0 : sorted.get(sorted.size() - 1));
	}

	private static long pct(List<Long> sorted, int p) {
		if (sorted.isEmpty()) {
			return 0;
		}
		int index = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
		return sorted.get(Math.max(0, index));
	}

	private static String json(Map<String, Long> counts) {
		StringBuilder sb = new StringBuilder("{");
		counts.forEach((k, v) -> sb.append(sb.length() > 1 ? "," : "").append('"').append(k).append("\":").append(v));
		return sb.append('}').toString();
	}

}
