package com.example.ragollama.rag.domain;

import com.example.ragollama.rag.api.dto.StreamingResponsePart;
import com.example.ragollama.rag.domain.generation.NoContextStrategy;
import com.example.ragollama.rag.domain.model.QueryFormationStep;
import com.example.ragollama.rag.domain.model.RagAnswer;
import com.example.ragollama.rag.domain.model.SourceCitation;
import com.example.ragollama.shared.exception.GenerationException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.processing.PiiRedactionService;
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

/**
 * Сервис, отвечающий за этап генерации ответа в RAG-конвейере.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GenerationService {

    private final LlmClient llmClient;
    private final NoContextStrategy noContextStrategy;
    private final PiiRedactionService piiRedactionService;

    /**
     * Асинхронно генерирует полный ответ.
     */
    public Mono<RagAnswer> generate(Prompt prompt, List<Document> documents, List<QueryFormationStep> queryFormationHistory) {
        if (documents == null || documents.isEmpty()) {
            log.warn("На этап Generation не передано документов. Применяется стратегия '{}'.", noContextStrategy.getClass().getSimpleName());
            return noContextStrategy.handle(prompt);
        }

        long startTime = System.currentTimeMillis();

        return llmClient.callChat(prompt, ModelCapability.BALANCED, true, true)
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
                            null, // Tokens пока null для sync
                            duration,
                            "LLM"
                    );
                })
                .onErrorMap(ex -> {
                    log.error("Ошибка на этапе генерации ответа LLM", ex);
                    return new GenerationException("Не удалось сгенерировать ответ от LLM.", ex);
                });
    }

    /**
     * Генерирует ответ в виде структурированного потока.
     */
    public Flux<StreamingResponsePart> generateStructuredStream(Prompt prompt, List<Document> documents, List<QueryFormationStep> queryFormationHistory) {
        if (documents == null || documents.isEmpty()) {
            log.warn("В потоковом запросе на этап Generation не передано документов.");
            return noContextStrategy.handle(prompt)
                    .flatMapMany(answer -> Flux.just(
                            new StreamingResponsePart.Content(answer.answer()),
                            new StreamingResponsePart.Done("Завершено без контекста")
                    ));
        }

        long startTime = System.currentTimeMillis();

        return llmClient.streamChatResponse(prompt, ModelCapability.BALANCED, true)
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
                                "LLM",
                                usage.getTotalTokens().intValue(),
                                duration,
                                tps
                        )));
                    }
                    return parts;
                })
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
