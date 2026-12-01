package com.vidacruz.clinical.application.controller;

import com.vidacruz.clinical.application.filter.CorrelationId;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ServerWebExchange;

import com.vidacruz.clinical.application.dto.ErrorResponseDTO;
import com.vidacruz.clinical.domain.exceptions.CorpusIngestionQuotaExceededException;
import com.vidacruz.clinical.domain.exceptions.InvalidCorpusRequestException;
import com.vidacruz.clinical.domain.exceptions.RetrievalCapacityExceededException;

/** Maps corpus validation failures to the standard error body. Messages never include document or query text. */
@RestControllerAdvice(assignableTypes = CorpusController.class)
public class CorpusExceptionHandler {

	@ExceptionHandler(InvalidCorpusRequestException.class)
	ResponseEntity<ErrorResponseDTO> invalidRequest(InvalidCorpusRequestException ex, ServerWebExchange exchange) {
		String correlationId = CorrelationId.fromHeader(exchange.getRequest().getHeaders().getFirst(RAGExceptionHandler.CORRELATION_HEADER));
		return ResponseEntity.status(HttpStatus.BAD_REQUEST)
				.body(new ErrorResponseDTO("INVALID_REQUEST", ex.getMessage(), correlationId));
	}

	/** B-4: the API key has used its ingestion quota for this window. The message names no document or key. */
	@ExceptionHandler(CorpusIngestionQuotaExceededException.class)
	ResponseEntity<ErrorResponseDTO> ingestionQuotaExceeded(CorpusIngestionQuotaExceededException ex,
			ServerWebExchange exchange) {
		String correlationId = CorrelationId.fromHeader(exchange.getRequest().getHeaders().getFirst(RAGExceptionHandler.CORRELATION_HEADER));
		return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
				.body(new ErrorResponseDTO("INGESTION_QUOTA_EXCEEDED", ex.getMessage(), correlationId));
	}

	/**
	 * ADR-04: same 503 as the consultation endpoint. Not a consultation outcome, so only the scheduler's own
	 * {@code pgvector.jdbc.scheduler.rejected} counter records it.
	 */
	@ExceptionHandler(RetrievalCapacityExceededException.class)
	ResponseEntity<ErrorResponseDTO> retrievalSaturated(RetrievalCapacityExceededException ex,
			ServerWebExchange exchange) {
		String correlationId = CorrelationId.fromHeader(exchange.getRequest().getHeaders().getFirst(RAGExceptionHandler.CORRELATION_HEADER));
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
				.body(new ErrorResponseDTO(RAGExceptionHandler.RETRIEVAL_SATURATED_CODE,
						RAGExceptionHandler.RETRIEVAL_SATURATED_MESSAGE, correlationId));
	}

}
