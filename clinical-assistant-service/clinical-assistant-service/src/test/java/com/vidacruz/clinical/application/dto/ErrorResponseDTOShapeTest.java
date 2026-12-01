package com.vidacruz.clinical.application.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/** The clinical error body uses the triage ApiError keys: errors always present, field only when set. */
@DisplayName("ErrorResponseDTO: wire shape shared with the triage service")
class ErrorResponseDTOShapeTest {

	private final ObjectMapper mapper = new ObjectMapper();

	@Test
	@DisplayName("without field detail: errors is an empty array and field is omitted")
	void shorthandHasEmptyErrorsAndNoField() throws Exception {
		Map<String, Object> json = mapper.readValue(
				mapper.writeValueAsString(new ErrorResponseDTO("INVALID_REQUEST", "bad", "trace-1")),
				Map.class);

		assertThat(json).containsEntry("code", "INVALID_REQUEST")
				.containsEntry("message", "bad")
				.containsEntry("correlationId", "trace-1")
				.containsEntry("errors", List.of())
				.doesNotContainKey("field");
	}

	@Test
	@DisplayName("with field detail: field and errors carry campo/mensaje entries")
	void fieldDetailIsSerialized() throws Exception {
		ErrorResponseDTO dto = new ErrorResponseDTO("INVALID_REQUEST", "bad", "edad", List.of(
				new FieldErrorDTO("edad", "debe ser positivo")), "trace-2");

		Map<String, Object> json = mapper.readValue(mapper.writeValueAsString(dto), Map.class);

		assertThat(json).containsEntry("field", "edad");
		assertThat((List<Map<String, String>>) json.get("errors"))
				.containsExactly(Map.of("campo", "edad", "mensaje", "debe ser positivo"));
	}

	@Test
	@DisplayName("a null error list becomes an empty list, never null on the wire")
	void nullErrorsBecomeEmpty() {
		assertThat(new ErrorResponseDTO("X", "m", null, null, "c").errors()).isEmpty();
	}
}
