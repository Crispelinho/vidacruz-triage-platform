package com.vidacruz.clinical.application.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import com.vidacruz.clinical.application.dto.ErrorResponseDTO;
import com.vidacruz.clinical.domain.exceptions.InvalidCorpusRequestException;
import com.vidacruz.clinical.domain.exceptions.InvalidPromptException;
import com.vidacruz.clinical.infrastructure.metrics.MicrometerConsultationMetrics;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/** B-3: the error handlers echo only a validated X-Correlation-Id in their bodies. */
@DisplayName("Error handlers: X-Correlation-Id validation (B-3)")
class CorrelationHeaderHandlingTest {

	private static final String FORGED = "forged;<script>";
	private static final String UUID_FORMAT = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

	private static MockServerWebExchange exchangeWithCorrelation(String value) {
		return MockServerWebExchange.from(MockServerHttpRequest.post("/probe")
				.header("X-Correlation-Id", value).build());
	}

	@Test
	@DisplayName("corpus error body replaces an unsafe correlation id with a generated UUID")
	void corpusErrorReplacesUnsafeId() {
		ResponseEntity<ErrorResponseDTO> response = new CorpusExceptionHandler()
				.invalidRequest(new InvalidCorpusRequestException("bad"), exchangeWithCorrelation(FORGED));

		assertThat(response.getBody().correlationId()).isNotEqualTo(FORGED).matches(UUID_FORMAT);
	}

	@Test
	@DisplayName("corpus error body keeps a safe caller correlation id")
	void corpusErrorKeepsSafeId() {
		ResponseEntity<ErrorResponseDTO> response = new CorpusExceptionHandler()
				.invalidRequest(new InvalidCorpusRequestException("bad"), exchangeWithCorrelation("trace-01.A_b"));

		assertThat(response.getBody().correlationId()).isEqualTo("trace-01.A_b");
	}

	@Test
	@DisplayName("RAG error body replaces an oversized correlation id with a generated UUID")
	void ragErrorReplacesOversizedId() {
		RAGExceptionHandler handler = new RAGExceptionHandler(
				new MicrometerConsultationMetrics(new SimpleMeterRegistry()));
		ResponseEntity<ErrorResponseDTO> response = handler.invalidPrompt(
				new InvalidPromptException("bad"), exchangeWithCorrelation("a".repeat(129)));

		assertThat(response.getBody().correlationId()).isNotEqualTo("a".repeat(129)).matches(UUID_FORMAT);
	}
}
