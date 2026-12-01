package com.vidacruz.clinical.application.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Error body (API-04, NFR-20). Same wire shape as the triage service's {@code ApiError}: {@code code},
 * {@code message}, {@code correlationId}, {@code errors} (always present, empty when there are no field errors) and
 * {@code field} (omitted when null). Codes are the clinical service's own and do not change.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponseDTO(String code, String message, String field, List<FieldErrorDTO> errors,
		String correlationId) {

	public ErrorResponseDTO {
		errors = errors == null ? List.of() : List.copyOf(errors);
	}

	/** Shorthand for errors that have no field-level detail. */
	public ErrorResponseDTO(String code, String message, String correlationId) {
		this(code, message, null, List.of(), correlationId);
	}
}
