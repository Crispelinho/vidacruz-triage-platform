package com.vidacruz.clinical.domain.services;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;

import com.vidacruz.clinical.domain.exceptions.InvalidCorpusRequestException;
import com.vidacruz.clinical.domain.models.EvidenceChunk;
import com.vidacruz.clinical.domain.models.IngestedDocument;
import com.vidacruz.clinical.domain.models.ProtocolSection;
import com.vidacruz.clinical.domain.ports.ClinicalDocumentRepository;
import com.vidacruz.clinical.domain.ports.VectorStore;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * RF-04A: split a protocol document into overlapping chunks, hand each one to the vector store, which embeds and persists it.
 *
 * <p>Idempotent: the document id is derived from title and content, and so is every chunk id. Re-ingesting the same
 * input returns the existing document without calling the embedding model; a run interrupted midway is healed by the
 * next one because chunk writes are upserts and the document row is written last, as the commit marker.
 */
public class CorpusIngestionService {

	public static final int MAX_TITLE_LENGTH = 300;

	/** B-4: longest accepted document, in characters (about 10,000 words, roughly 39 default chunks). */
	public static final int MAX_CONTENT_LENGTH = 64_000;

	/** B-4: most chunks, and so most embedding calls, one document can cause (default chunker: 512 words, 50% overlap). */
	public static final int MAX_CHUNKS_PER_DOCUMENT = 64;

	private final TextChunker chunker;

	private final VectorStore vectorStore;

	private final ClinicalDocumentRepository documents;

	private final CorpusIndex corpusIndex;

	public CorpusIngestionService(TextChunker chunker, VectorStore vectorStore,
			ClinicalDocumentRepository documents) {
		this(chunker, vectorStore, documents, new CorpusIndex());
	}

	public CorpusIngestionService(TextChunker chunker, VectorStore vectorStore,
			ClinicalDocumentRepository documents, CorpusIndex corpusIndex) {
		this.chunker = Objects.requireNonNull(chunker, "chunker");
		this.vectorStore = Objects.requireNonNull(vectorStore, "vectorStore");
		this.documents = Objects.requireNonNull(documents, "documents");
		this.corpusIndex = Objects.requireNonNull(corpusIndex, "corpusIndex");
	}

	public Mono<IngestedDocument> ingestDocument(String title, String content) {
		return Mono.defer(() -> {
			validate(title, content);
			UUID documentId = documentId(title, content);
			return documents.findById(documentId).switchIfEmpty(Mono.defer(() -> ingest(documentId, title, content)));
		});
	}

	private Mono<IngestedDocument> ingest(UUID documentId, String title, String content) {
		List<String> chunks = chunker.split(content);
		if (chunks.size() > MAX_CHUNKS_PER_DOCUMENT) {
			// Checked before the first embedding call, so a rejected document costs nothing.
			return Mono.error(new InvalidCorpusRequestException(
					"document must split into at most " + MAX_CHUNKS_PER_DOCUMENT + " chunks"));
		}
		// G-03: every ingested chunk carries a (protocolo, seccion) key. The current API supplies a single title;
		// it is used as the protocol code and the section is the whole document. Seeded migrations provide finer sections.
		String protocol = title.trim();
		String section = "Documento";
		ProtocolSection pair = ProtocolSection.of(protocol, section);
		return Flux.fromIterable(IntStream.range(0, chunks.size()).boxed().toList())
				// concatMap keeps writes sequential: one chunk (embedding plus insert) at a time, bounded load on the
				// embedding provider and on the retrieval scheduler. The store embeds each chunk as a document.
				.concatMap(index -> vectorStore.add(new EvidenceChunk(chunkId(documentId, index), documentId, index,
						protocol, section, chunks.get(index)))
						.then(Mono.fromRunnable(() -> corpusIndex.add(pair))))
				.then(Mono.defer(() -> documents.saveIfAbsent(new IngestedDocument(documentId, title, chunks.size()),
						content)))
				.doOnSuccess(document -> corpusIndex.add(pair));
	}

	private static void validate(String title, String content) {
		if (title == null || title.isBlank()) {
			throw new InvalidCorpusRequestException("title must not be blank");
		}
		if (title.length() > MAX_TITLE_LENGTH) {
			throw new InvalidCorpusRequestException("title must be at most " + MAX_TITLE_LENGTH + " characters");
		}
		if (content == null || content.isBlank()) {
			throw new InvalidCorpusRequestException("content must not be blank");
		}
		if (content.length() > MAX_CONTENT_LENGTH) {
			throw new InvalidCorpusRequestException("content must be at most " + MAX_CONTENT_LENGTH + " characters");
		}
	}

	/** UUIDv3 over SHA-256(title, NUL, content): equal input, equal id. */
	static UUID documentId(String title, String content) {
		return UUID.nameUUIDFromBytes(sha256(title + "\u0000" + content));
	}

	static UUID chunkId(UUID documentId, int index) {
		return UUID.nameUUIDFromBytes((documentId + ":" + index).getBytes(StandardCharsets.UTF_8));
	}

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is guaranteed by the JDK", ex);
		}
	}

}
