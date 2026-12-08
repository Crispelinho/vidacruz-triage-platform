package com.vidacruz.clinical.application.controller;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import reactor.core.publisher.Mono;

/** Malformed JSON raises ServerWebInputException; it must get the service's error body, not the framework default. */
@DisplayName("Malformed request body: error body (ServerWebInputException)")
class MalformedRequestExceptionHandlerTest {

	private final WebTestClient client = WebTestClient
			.bindToController(new ProbeController())
			.controllerAdvice(new MalformedRequestExceptionHandler())
			.build();

	@Test
	@DisplayName("truncated JSON returns 400 with code INVALID_REQUEST and a correlationId")
	void malformedJsonGetsTheErrorBody() {
		client.post().uri("/probe")
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue("{\"title\":")
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.code").isEqualTo("INVALID_REQUEST")
				.jsonPath("$.message").isNotEmpty()
				.jsonPath("$.correlationId").isNotEmpty();
	}

	@Test
	@DisplayName("an unsafe incoming correlation id is replaced, not echoed")
	void unsafeCorrelationIdIsNotEchoed() {
		client.post().uri("/probe")
				.contentType(MediaType.APPLICATION_JSON)
				.header("X-Correlation-Id", "forged;<script>")
				.bodyValue("{\"title\":")
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.correlationId").value(id -> org.assertj.core.api.Assertions.assertThat(id)
						.isNotEqualTo("forged;<script>"));
	}

	@RestController
	@RequestMapping("/probe")
	static class ProbeController {

		@PostMapping
		Mono<String> accept(@RequestBody Map<String, Object> body) {
			return Mono.just("ok");
		}
	}
}
