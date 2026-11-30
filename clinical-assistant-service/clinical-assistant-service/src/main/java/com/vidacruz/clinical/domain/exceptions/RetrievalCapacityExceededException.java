package com.vidacruz.clinical.domain.exceptions;

/**
 * The vector store refused a retrieval because its bounded scheduler is full (ADR-04: overload fails fast instead of
 * queueing without limit). Transient: the caller may retry later. The message carries no question text.
 */
public class RetrievalCapacityExceededException extends RuntimeException {

	public RetrievalCapacityExceededException(String message, Throwable cause) {
		super(message, cause);
	}

}
