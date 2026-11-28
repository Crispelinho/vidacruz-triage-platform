package com.vidacruz.triageservice.application.controller;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.web.reactive.server.WebTestClient;

import reactor.core.publisher.Mono;

/** Malformed JSON raises ServerWebInputException; it must get the NFR-20 error body, not the framework default. */
@DisplayName("Malformed request body: NFR-20 error body (ServerWebInputException)")
class MalformedRequestHandlingTest {

	private final WebTestClient client = WebTestClient
			.bindToController(new ProbeController())
			.controllerAdvice(new ApiExceptionHandler())
			.build();

	@Test
	@DisplayName("truncated JSON returns 400 with code VALIDATION_ERROR and a correlationId")
	void malformedJsonGetsTheErrorBody() {
		client.post().uri("/probe")
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue("{\"nombre\":")
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.code").isEqualTo("VALIDATION_ERROR")
				.jsonPath("$.message").isNotEmpty()
				.jsonPath("$.correlationId").isNotEmpty();
	}

	@Test
	@DisplayName("the error body does not echo the parser's internal message")
	void errorBodyDoesNotLeakParserDetails() {
		client.post().uri("/probe")
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue("{\"nombre\":")
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody()
				.consumeWith(result -> {
					String body = new String(result.getResponseBody());
					org.assertj.core.api.Assertions.assertThat(body)
							.doesNotContain("Jackson")
							.doesNotContain("JsonParseException")
							.doesNotContain("Unexpected end");
				});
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
