package com.vidacruz.triageservice.application.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import com.vidacruz.triageservice.application.dto.ApiError;
import com.vidacruz.triageservice.domain.exception.InvalidPatientDataException;

/** B-3: the error body echoes only a validated X-Correlation-Id. */
@DisplayName("ApiExceptionHandler: X-Correlation-Id validation (B-3)")
class ApiExceptionHandlerCorrelationTest {

	private static final String FORGED = "forged;<script>";
	private static final String UUID_FORMAT = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

	private static MockServerWebExchange exchangeWithCorrelation(String value) {
		return MockServerWebExchange.from(MockServerHttpRequest.post("/probe")
				.header("X-Correlation-Id", value).build());
	}

	@Test
	@DisplayName("an unsafe correlation id is replaced by a generated UUID in the error body")
	void unsafeIdIsReplaced() {
		ApiError error = new ApiExceptionHandler()
				.handleInvalidPatientData(new InvalidPatientDataException("bad"), exchangeWithCorrelation(FORGED))
				.block();

		assertThat(error.correlationId()).isNotEqualTo(FORGED).matches(UUID_FORMAT);
	}

	@Test
	@DisplayName("a safe caller correlation id is kept in the error body")
	void safeIdIsKept() {
		ApiError error = new ApiExceptionHandler()
				.handleInvalidPatientData(new InvalidPatientDataException("bad"),
						exchangeWithCorrelation("trace-01.A_b"))
				.block();

		assertThat(error.correlationId()).isEqualTo("trace-01.A_b");
	}
}
