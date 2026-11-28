package com.vidacruz.clinical.application.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebInputException;

import com.vidacruz.clinical.application.dto.ErrorResponseDTO;
import com.vidacruz.clinical.application.filter.CorrelationId;

/**
 * Malformed JSON or unreadable parameters on any endpoint. The framework message can expose parser internals, so it is
 * replaced with a fixed text; the correlation id is validated like every other error body.
 */
@RestControllerAdvice
public class MalformedRequestExceptionHandler {

	@ExceptionHandler(ServerWebInputException.class)
	ResponseEntity<ErrorResponseDTO> malformedRequest(ServerWebInputException ex, ServerWebExchange exchange) {
		String correlationId = CorrelationId.fromHeader(
				exchange.getRequest().getHeaders().getFirst(CorrelationId.HEADER));
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ErrorResponseDTO("INVALID_REQUEST",
				"Malformed request: the body or a parameter could not be read", correlationId));
	}
}
