package com.vidacruz.clinical.domain.services;

import java.util.List;
import java.util.Objects;

import com.vidacruz.clinical.domain.models.Citation;
import com.vidacruz.clinical.domain.models.EvidenceFragment;
import com.vidacruz.clinical.domain.models.LLMCompletion;
import com.vidacruz.clinical.domain.models.PromptRequest;
import com.vidacruz.clinical.domain.models.RAGResponse;
import com.vidacruz.clinical.domain.models.ScoredEvidenceFragment;
import com.vidacruz.clinical.domain.ports.GroundedAnswerDecoder;
import com.vidacruz.clinical.domain.ports.LLMProvider;
import com.vidacruz.clinical.domain.ports.LLMRouter;
import com.vidacruz.clinical.domain.ports.VectorStore;

import reactor.core.publisher.Mono;

/**
 * RAG use case: retrieve evidence for the question (the store embeds it), generate a grounded answer.
 *
 * <p>Pipeline: validate -> retrieve top-K -> relevance gate -> generate -> parse G-04 JSON -> validate citations
 * against the corpus index and the retrieved set -> grounding post-check on the answer text (M-1). The LLM is called only when at least one fragment passes the gate.
 */
public class RAGService {

	/** Base threshold decided under D-RN05-01; production overrides it with the calibrated vector-store value. */
	public static final double DEFAULT_RELEVANCE_THRESHOLD = 0.65d;

	private final VectorStore vectorStore;

	private final LLMRouter llmRouter;

	private final GroundedAnswerDecoder answerDecoder;

	private final CorpusIndex corpusIndex;

	private final double relevanceThreshold;

	private final GroundingCheck groundingCheck;

	public RAGService(VectorStore vectorStore, LLMRouter llmRouter,
			GroundedAnswerDecoder answerDecoder) {
		this(vectorStore, llmRouter, answerDecoder, new CorpusIndex(), DEFAULT_RELEVANCE_THRESHOLD);
	}

	public RAGService(VectorStore vectorStore, LLMRouter llmRouter,
			GroundedAnswerDecoder answerDecoder, double relevanceThreshold) {
		this(vectorStore, llmRouter, answerDecoder, new CorpusIndex(), relevanceThreshold);
	}

	public RAGService(VectorStore vectorStore, LLMRouter llmRouter,
			GroundedAnswerDecoder answerDecoder, CorpusIndex corpusIndex, double relevanceThreshold) {
		this(vectorStore, llmRouter, answerDecoder, corpusIndex, relevanceThreshold,
				new GroundingCheck(GroundingCheck.Policy.defaults()));
	}

	public RAGService(VectorStore vectorStore, LLMRouter llmRouter,
			GroundedAnswerDecoder answerDecoder, CorpusIndex corpusIndex, double relevanceThreshold,
			GroundingCheck groundingCheck) {
		this.groundingCheck = Objects.requireNonNull(groundingCheck, "groundingCheck");
		this.vectorStore = Objects.requireNonNull(vectorStore, "vectorStore");
		this.llmRouter = Objects.requireNonNull(llmRouter, "llmRouter");
		this.answerDecoder = Objects.requireNonNull(answerDecoder, "answerDecoder");
		this.corpusIndex = Objects.requireNonNull(corpusIndex, "corpusIndex");
		if (!Double.isFinite(relevanceThreshold) || relevanceThreshold < 0.0d || relevanceThreshold > 1.0d) {
			throw new IllegalArgumentException("relevanceThreshold must be between 0 and 1");
		}
		this.relevanceThreshold = relevanceThreshold;
	}

	/** Compatibility constructor for a single provider; production wiring uses the resilient router. */
	public RAGService(VectorStore vectorStore, LLMProvider llmProvider,
			GroundedAnswerDecoder answerDecoder) {
		this(vectorStore, llmProvider, answerDecoder, new CorpusIndex(),
				DEFAULT_RELEVANCE_THRESHOLD);
	}

	public RAGService(VectorStore vectorStore, LLMProvider llmProvider,
			GroundedAnswerDecoder answerDecoder, CorpusIndex corpusIndex) {
		this(vectorStore, llmProvider, answerDecoder, corpusIndex, DEFAULT_RELEVANCE_THRESHOLD);
	}

	public RAGService(VectorStore vectorStore, LLMProvider llmProvider,
			GroundedAnswerDecoder answerDecoder, CorpusIndex corpusIndex, double relevanceThreshold) {
		this(vectorStore, singleProviderRouter(llmProvider), answerDecoder, corpusIndex,
				relevanceThreshold);
	}

	private static LLMRouter singleProviderRouter(LLMProvider llmProvider) {
		Objects.requireNonNull(llmProvider, "llmProvider");
		return (question, evidence) -> llmProvider.generate(question, evidence)
				.map(answer -> new LLMCompletion("single", "unknown", answer));
	}

	public Mono<RAGResponse> answer(PromptRequest request) {
		double threshold = request.relevanceThreshold() != null ? request.relevanceThreshold() : relevanceThreshold;
		// The store embeds the query text itself (query-side embedding), on its bounded retrieval scheduler.
		return vectorStore.similaritySearchWithScores(request.question(), request.topK())
				.flatMap(scored -> {
					// RN-05.3-A: no results retrieved.
					if (scored.isEmpty()) {
						return Mono.just(RAGResponse.noEvidence());
					}
					List<EvidenceFragment> relevant = scored.stream()
							.filter(fragment -> fragment.score() >= threshold)
							.map(ScoredEvidenceFragment::fragment)
							.toList();
					// RN-05.3-B: results exist but none pass relevance threshold.
					if (relevant.isEmpty()) {
						return Mono.just(RAGResponse.noEvidence());
					}
					return llmRouter.generate(request.question(), relevant)
							.map(completion -> {
								// G-04: strict JSON; a parse error is a direct rejection, never a regeneration.
								var answer = answerDecoder.decode(completion.answer());
								// G-03: corpus index AND retrieved set; no DocumentoClinico read per request.
								List<Citation> citations = CitationValidator.resolve(answer, relevant, corpusIndex);
								// M-1: the answer text must be tied to the cited evidence, not only cite a real source.
								groundingCheck.verify(answer, citations, relevant);
								List<EvidenceFragment> cited = citations.stream()
										.map(citation -> relevant.get(citation.position() - 1))
										.toList();
								return new RAGResponse(answer.respuesta(), cited, completion.usedModel());
							});
				});
	}

}
