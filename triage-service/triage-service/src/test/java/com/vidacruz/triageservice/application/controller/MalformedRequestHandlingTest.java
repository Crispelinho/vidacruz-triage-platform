package com.vidacruz.triageservice.application.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.annotation.JsonProperty;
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

	@Test
	@DisplayName("a value of the wrong type names the offending field in errors[].campo")
	void wrongTypeNamesTheField() {
		client.post().uri("/probe")
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue("{\"nombre\":\"Ana\",\"edad\":\"treinta\"}")
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.code").isEqualTo("VALIDATION_ERROR")
				.jsonPath("$.errors[0].campo").isEqualTo("edad")
				.jsonPath("$.errors[0].mensaje").isNotEmpty();
	}

	@Test
	@DisplayName("truncated JSON has no path, so errors stays empty and no field is invented")
	void truncatedJsonInventsNoField() {
		client.post().uri("/probe")
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue("{\"nombre\":")
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.errors").isEmpty();
	}

	@RestController
	@RequestMapping("/probe")
	static class ProbeController {

		@PostMapping
		Mono<String> accept(@RequestBody ProbePatient body) {
			return Mono.just("ok");
		}
	}

	record ProbePatient(@JsonProperty("nombre") String name, @JsonProperty("edad") int age) {
	}
}
