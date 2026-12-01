package com.vidacruz.clinical.domain.exceptions;

/** An API key has used its corpus ingestion quota for the current window. Carries no document or key material. */
public class CorpusIngestionQuotaExceededException extends RuntimeException {

	public CorpusIngestionQuotaExceededException(String message) {
		super(message);
	}

}
