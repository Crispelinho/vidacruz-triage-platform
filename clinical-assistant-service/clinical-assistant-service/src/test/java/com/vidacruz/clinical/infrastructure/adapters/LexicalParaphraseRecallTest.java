package com.vidacruz.clinical.infrastructure.adapters;

import static com.vidacruz.clinical.infrastructure.adapters.LexicalParaphraseRecallTest.Outcome.MISSED;
import static com.vidacruz.clinical.infrastructure.adapters.LexicalParaphraseRecallTest.Outcome.RETRIEVED;
import static com.vidacruz.clinical.infrastructure.adapters.LexicalParaphraseRecallTest.Outcome.WRONG_PROTOCOL;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.vidacruz.clinical.infrastructure.config.VectorStoreProperties;

/**
 * Measures how the production lexical retrieval behaves with paraphrases (ADR-16, "Known limitation").
 *
 * <p>The corpus is read from the V4 seed migration, and each fragment is embedded with {@link LexicalEmbeddingAdapter}
 * exactly as V6 does. The score is cosine similarity, which is what {@code VectorRepository} returns
 * ({@code 1 - (embedding <=> query)}), so no database is needed. The top fragment decides the outcome:
 * <ul>
 * <li>{@link Outcome#RETRIEVED}: expected protocol, score at or above the production threshold;</li>
 * <li>{@link Outcome#MISSED}: score below the threshold, so the assistant returns the fixed no-evidence notice;</li>
 * <li>{@link Outcome#WRONG_PROTOCOL}: another protocol reaches the threshold, so the assistant would answer from
 * unrelated evidence. RN-05 cannot catch this, because the citation is valid for the retrieved fragment.</li>
 * </ul>
 *
 * <p>This is a characterization test: every case records the outcome measured on 2026-11-29. If the adapter, the
 * stopwords, the stem length, the threshold or the corpus change, the test fails and the figures in ADR-16 must be
 * updated together with it.
 */
class LexicalParaphraseRecallTest {

	enum Outcome {
		RETRIEVED, MISSED, WRONG_PROTOCOL
	}

	private static final int DIMENSIONS = 768;

	private static final double THRESHOLD = VectorStoreProperties.CALIBRATED_RELEVANCE_THRESHOLD;

	private static final String SEED = "db/migration/V4__seed_protocol_corpus_768.sql";

	private static final Pattern FRAGMENT = Pattern.compile("'(PROTO-\\d{3})', '([^']*)', '([^']*)'");

	private static final LexicalEmbeddingAdapter ADAPTER = new LexicalEmbeddingAdapter(DIMENSIONS);

	private static final List<Fragment> CORPUS = new ArrayList<>();

	/** Phrasings close to the protocol text. They guard the calibrated baseline. */
	private static final List<Probe> CANONICAL = List.of(
			new Probe("¿Cuál es el manejo inicial de una crisis hipertensiva?", "PROTO-001", RETRIEVED),
			new Probe("¿Cuándo se administra el primer antibiótico en sepsis?", "PROTO-002", RETRIEVED),
			new Probe("¿Cómo se clasifica la deshidratación pediátrica?", "PROTO-003", RETRIEVED));

	/** Same clinical intent, different wording. The outcome is what was measured, not a target. */
	private static final List<Probe> PARAPHRASES = List.of(
			// PROTO-001: hypertensive crisis
			new Probe("Paciente con la presión arterial muy alta, ¿qué hago?", "PROTO-001", MISSED),
			new Probe("Tensión de 190 sobre 125 en urgencias", "PROTO-001", MISSED),
			new Probe("Hipertensión severa con daño de órgano", "PROTO-001", RETRIEVED),
			new Probe("Emergencia hipertensiva, cuánto bajar la tensión", "PROTO-001", MISSED),
			new Probe("Subida brusca de la tensión con dolor de cabeza", "PROTO-001", MISSED),
			// PROTO-002: sepsis
			new Probe("Infección generalizada con fiebre e hipotensión", "PROTO-002", MISSED),
			new Probe("Septicemia: en qué momento dar antibióticos", "PROTO-002", MISSED),
			new Probe("Choque séptico, primeras medidas", "PROTO-002", MISSED),
			new Probe("qSOFA positivo, ¿qué acciones se toman?", "PROTO-002", MISSED),
			new Probe("Infección grave en la sangre con confusión", "PROTO-002", MISSED),
			// PROTO-003: paediatric dehydration
			// Answered from the sepsis protocol: see hashCollisionsMakeUnrelatedStemsMatch.
			new Probe("Niño con diarrea y vómitos que perdió peso", "PROTO-003", WRONG_PROTOCOL),
			new Probe("Bebé deshidratado, ¿cuánto suero le doy?", "PROTO-003", MISSED),
			new Probe("Suero oral para un menor con gastroenteritis", "PROTO-003", MISSED),
			new Probe("Rehidratación de un niño con pérdida de peso moderada", "PROTO-003", RETRIEVED),
			new Probe("Niño decaído que no orina y tiene la boca seca", "PROTO-003", MISSED));

	/** No protocol covers these; the expected outcome is that no fragment reaches the threshold. */
	private static final List<Probe> OUT_OF_CORPUS = List.of(
			new Probe("Tratamiento de la diabetes tipo 2", null, MISSED),
			new Probe("Dosis de insulina en un adulto", null, MISSED),
			new Probe("Fractura de cadera en un anciano", null, MISSED),
			new Probe("Migraña con aura, ¿qué analgésico?", null, MISSED));

	@BeforeAll
	static void loadSeededCorpus() throws IOException {
		try (InputStream seed = LexicalParaphraseRecallTest.class.getClassLoader().getResourceAsStream(SEED)) {
			assertThat(seed).as("seed migration %s on the classpath", SEED).isNotNull();
			Matcher matcher = FRAGMENT.matcher(new String(seed.readAllBytes(), StandardCharsets.UTF_8));
			while (matcher.find()) {
				CORPUS.add(new Fragment(matcher.group(1), matcher.group(2), embed(matcher.group(3))));
			}
		}
		assertThat(CORPUS).extracting(Fragment::protocol).containsExactly("PROTO-001", "PROTO-002", "PROTO-003");
	}

	@Test
	void canonicalPhrasingsAreRetrieved() {
		assertMeasured("canonical", CANONICAL);
	}

	@Test
	void paraphraseOutcomesMatchTheRecordedMeasurement() {
		Map<Outcome, Long> counts = assertMeasured("paraphrase", PARAPHRASES);
		// Recorded in ADR-16: recall 2/15, 12 fixed notices, 1 answer from the wrong protocol.
		assertThat(counts.getOrDefault(RETRIEVED, 0L)).isEqualTo(2L);
		assertThat(counts.getOrDefault(MISSED, 0L)).isEqualTo(12L);
		assertThat(counts.getOrDefault(WRONG_PROTOCOL, 0L)).isEqualTo(1L);
	}

	/**
	 * Explains the wrong-protocol case. Stems are hashed into {@value #DIMENSIONS} buckets, so unrelated stems can
	 * share one: {@code diarre} lands with {@code antibi} and {@code peso} with {@code hemocu}, both from PROTO-002.
	 * To the adapter these words are identical.
	 */
	@Test
	void hashCollisionsMakeUnrelatedStemsMatch() {
		assertThat(cosine(embed("diarrea"), embed("antibiotico"))).isCloseTo(1d, Offset.offset(1e-6));
		assertThat(cosine(embed("peso"), embed("hemocultivos"))).isCloseTo(1d, Offset.offset(1e-6));
	}

	@Test
	void outOfCorpusQueriesStayBelowTheThreshold() {
		assertMeasured("out-of-corpus", OUT_OF_CORPUS);
	}

	/** Prints every case first, then compares, so one run shows the full measurement. */
	private static Map<Outcome, Long> assertMeasured(String label, List<Probe> probes) {
		List<Measurement> measured = probes.stream().map(LexicalParaphraseRecallTest::measure).toList();
		measured.forEach(measurement -> System.out.println(label + " " + measurement));
		Map<Outcome, Long> counts = measured.stream()
				.collect(Collectors.groupingBy(Measurement::outcome, Collectors.counting()));
		System.out.printf(Locale.ROOT, "%s summary at threshold %.2f: %s of %d%n", label, THRESHOLD, counts,
				probes.size());
		measured.forEach(measurement -> assertThat(measurement.outcome())
				.as("measured outcome changed, update the case and ADR-16: %s", measurement)
				.isEqualTo(measurement.probe().recorded()));
		return counts;
	}

	private static Measurement measure(Probe probe) {
		float[] query = embed(probe.question());
		Fragment best = CORPUS.stream()
				.max(Comparator.comparingDouble(fragment -> cosine(query, fragment.embedding())))
				.orElseThrow();
		double score = cosine(query, best.embedding());
		Outcome outcome;
		if (score < THRESHOLD) {
			outcome = MISSED;
		}
		else if (best.protocol().equals(probe.expectedProtocol())) {
			outcome = RETRIEVED;
		}
		else {
			outcome = WRONG_PROTOCOL;
		}
		return new Measurement(probe, best.protocol(), score, outcome);
	}

	private static float[] embed(String text) {
		return ADAPTER.embed(text).block();
	}

	/** Same formula as pgvector's {@code 1 - cosine_distance}, clamped like {@code VectorRepository}. */
	private static double cosine(float[] left, float[] right) {
		double dot = 0d;
		double normLeft = 0d;
		double normRight = 0d;
		for (int i = 0; i < left.length; i++) {
			dot += (double) left[i] * right[i];
			normLeft += (double) left[i] * left[i];
			normRight += (double) right[i] * right[i];
		}
		if (normLeft == 0d || normRight == 0d) {
			return 0d;
		}
		return Math.max(0d, Math.min(1d, dot / (Math.sqrt(normLeft) * Math.sqrt(normRight))));
	}

	private record Fragment(String protocol, String section, float[] embedding) {
	}

	private record Probe(String question, String expectedProtocol, Outcome recorded) {
	}

	private record Measurement(Probe probe, String topProtocol, double score, Outcome outcome) {

		@Override
		public String toString() {
			return String.format(Locale.ROOT, "%-14s top=%s score=%.3f expected=%s :: %s", outcome, topProtocol,
					score, probe.expectedProtocol() == null ? "none" : probe.expectedProtocol(), probe.question());
		}

	}

}
