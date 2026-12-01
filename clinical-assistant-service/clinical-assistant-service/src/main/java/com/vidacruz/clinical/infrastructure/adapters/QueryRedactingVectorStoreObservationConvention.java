package com.vidacruz.clinical.infrastructure.adapters;

import org.springframework.ai.vectorstore.observation.DefaultVectorStoreObservationConvention;
import org.springframework.ai.vectorstore.observation.VectorStoreObservationContext;

import io.micrometer.common.KeyValues;

/**
 * Spring AI's default convention adds the raw search query as the high-cardinality key {@code db.vector.query.content};
 * with the OTel bridge that becomes a span tag exported over OTLP. The query is the clinician's question and may carry
 * PII, so this convention drops it and keeps every other key (operation, collection, dimensions, topK, threshold).
 * The default convention adds no response content or document metadata, and the store rejects filter expressions, so
 * nothing else can carry clinical text.
 */
public class QueryRedactingVectorStoreObservationConvention extends DefaultVectorStoreObservationConvention {

	@Override
	protected KeyValues queryContent(KeyValues keyValues, VectorStoreObservationContext context) {
		return keyValues;
	}

}
