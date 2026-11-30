package com.vidacruz.clinical.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * B-4: documents one API key may ingest per hour. Set with {@code CLINICAL_CORPUS_INGESTION_QUOTA_MAX_PER_HOUR}; the
 * value applies per replica (see {@code CorpusIngestionQuota}).
 */
@ConfigurationProperties(prefix = "clinical.corpus.ingestion-quota")
public record CorpusIngestionQuotaProperties(@DefaultValue("60") int maxPerHour) {
}
