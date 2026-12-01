package com.vidacruz.clinical.domain.models;

import java.util.Objects;
import java.util.UUID;

/**
 * A chunk of protocol text to be stored. It carries no embedding: the {@code VectorStore} embeds it as a document.
 *
 * @param protocol optional protocol code, e.g. {@code PROTO-001}
 * @param section  optional protocol section, e.g. {@code Medidas iniciales}
 */
public record EvidenceChunk(UUID id, UUID documentId, int chunkIndex, String protocol, String section,
		String content) {

	public EvidenceChunk {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(documentId, "documentId");
		if (chunkIndex < 0) {
			throw new IllegalArgumentException("chunkIndex must be >= 0");
		}
		if (content == null || content.isBlank()) {
			throw new IllegalArgumentException("content must not be blank");
		}
	}

}
