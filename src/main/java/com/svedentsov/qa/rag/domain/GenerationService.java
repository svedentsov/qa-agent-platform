package com.svedentsov.qa.rag.domain;

import com.svedentsov.qa.rag.api.dto.StreamingResponsePart;
import com.svedentsov.qa.rag.domain.generation.NoContextStrategy;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.shared.exception.GenerationException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.processing.PiiRedactionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class GenerationService {

    private final LlmClient llmClient;
    private final LlmRouterService llmRouterService;
    private final NoContextStrategy noContextStrategy;
    private final PiiRedactionService piiRedactionService;

    public Mono<RagAnswer> generate(Prompt prompt, List<Document> documents, List<QueryFormationStep> queryFormationHistory) {
        return generate(prompt, documents, queryFormationHistory, null);
    }

    public Mono<RagAnswer> generate(Prompt prompt, List<Document> documents, List<QueryFormationStep> queryFormationHistory, String modelName) {
        if (documents == null || documents.isEmpty()) {
            log.warn("На этап Generation не передано документов. Применяется стратегия '{}'.", noContextStrategy.getClass().getSimpleName());
            return noContextStrategy.handle(prompt, modelName);
        }

        long startTime = System.currentTimeMillis();

        return llmRouterService.getModelFor(ModelCapability.BALANCED, modelName)
                .flatMap(resolvedModelName -> llmClient.callChat(prompt, ModelCapability.BALANCED, true, true, resolvedModelName)
                .map(tuple -> {
                    String generatedAnswer = tuple.getT1();
                    long duration = System.currentTimeMillis() - startTime;
                    List<SourceCitation> sourceCitations = extractCitations(documents);
                    return new RagAnswer(
                            generatedAnswer,
                            sourceCitations,
                            queryFormationHistory,
                            prompt.getContents(),
                            null, null,
                            null,
                            duration,
                            resolvedModelName
                    );
                }))
                .onErrorMap(ex -> {
                    log.error("Ошибка на этапе генерации ответа LLM", ex);
                    return new GenerationException("Не удалось сгенерировать ответ от LLM.", ex);
                });
    }

    public Flux<StreamingResponsePart> generateStructuredStream(Prompt prompt, List<Document> documents, List<QueryFormationStep> queryFormationHistory) {
        return generateStructuredStream(prompt, documents, queryFormationHistory, null);
    }

    public Flux<StreamingResponsePart> generateStructuredStream(Prompt prompt, List<Document> documents, List<QueryFormationStep> queryFormationHistory, String modelName) {
        if (documents == null || documents.isEmpty()) {
            log.warn("В потоковом запросе на этап Generation не передано документов.");
            return noContextStrategy.handle(prompt, modelName)
                    .flatMapMany(answer -> {
                        Flux<StreamingResponsePart> parts = Flux.just(new StreamingResponsePart.Content(answer.answer()));
                        if (answer.modelName() != null) {
                            parts = Flux.concat(parts, Flux.just(new StreamingResponsePart.Statistics(
                                    answer.modelName(),
                                    answer.totalTokens(),
                                    answer.durationMs(),
                                    0.0,
                                    answer.totalTokens() != null && answer.totalTokens() > 0
                            )));
                        }
                        return Flux.concat(parts, Flux.just(new StreamingResponsePart.Done("Завершено без контекста")));
                    });
        }

        long startTime = System.currentTimeMillis();

        return llmRouterService.getModelFor(ModelCapability.BALANCED, modelName)
                .flatMapMany(resolvedModelName -> llmClient.streamChatResponse(prompt, ModelCapability.BALANCED, true, resolvedModelName)
                .flatMap(chatResponse -> {
                    Flux<StreamingResponsePart> parts = Flux.empty();
                    if (chatResponse.getResult() != null && chatResponse.getResult().getOutput().getText() != null) {
                        parts = Flux.concat(parts, Flux.just(new StreamingResponsePart.Content(chatResponse.getResult().getOutput().getText())));
                    }
                    if (chatResponse.getMetadata() != null && chatResponse.getMetadata().getUsage() != null) {
                        Usage usage = chatResponse.getMetadata().getUsage();
                        long duration = System.currentTimeMillis() - startTime;
                        double tps = duration > 0 ? (double) usage.getCompletionTokens() / (duration / 1000.0) : 0;

                        parts = Flux.concat(parts, Flux.just(new StreamingResponsePart.Statistics(
                                resolvedModelName,
                                usage.getTotalTokens().intValue(),
                                duration,
                                tps,
                                true
                        )));
                    }
                    return parts;
                }))
                .concatWith(Flux.just(
                        new StreamingResponsePart.Sources(extractCitations(documents), queryFormationHistory, prompt.getContents()),
                        new StreamingResponsePart.Done("Успешно завершено")
                ))
                .doOnError(ex -> log.error("Ошибка в потоке генерации ответа LLM", ex))
                .onErrorResume(ex -> {
                    String errorMessage = "Ошибка при генерации ответа: " + ex.getMessage();
                    return Flux.just(new StreamingResponsePart.Error(errorMessage));
                });
    }

    private List<SourceCitation> extractCitations(List<Document> documents) {
        if (documents == null) {
            return Collections.emptyList();
        }
        return documents.stream()
                .map(doc -> new SourceCitation(
                        (String) doc.getMetadata().get("source"),
                        piiRedactionService.redact(doc.getText()),
                        doc.getMetadata(),
                        (String) doc.getMetadata().get("chunkId"),
                        (Float) doc.getMetadata().get("rerankedSimilarity")
                ))
                .distinct()
                .collect(Collectors.toList());
    }
}
