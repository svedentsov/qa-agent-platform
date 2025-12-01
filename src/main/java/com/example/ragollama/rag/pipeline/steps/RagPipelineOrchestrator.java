package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.monitoring.AuditLoggingService.AuditLoggingService;
import com.example.ragollama.rag.api.dto.StreamingResponsePart;
import com.example.ragollama.rag.domain.model.QueryFormationStep;
import com.example.ragollama.rag.domain.model.RagAnswer;
import com.example.ragollama.rag.domain.model.SourceCitation;
import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import com.example.ragollama.rag.postprocessing.RagPostProcessingOrchestrator;
import com.example.ragollama.rag.postprocessing.RagProcessingContext;
import com.example.ragollama.shared.metrics.MetricService;
import com.example.ragollama.shared.task.TaskLifecycleService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Главный сервис-оркестратор, управляющий выполнением RAG-конвейера.
 * Включает логику очистки JSON-ответов от LLM перед отправкой клиенту.
 */
@Slf4j
@Service
public class RagPipelineOrchestrator {

    private final RagPostProcessingOrchestrator postProcessingOrchestrator;
    private final List<RagPipelineStep> preGenerationSteps;
    private final GenerationStep generationStep;
    private final AuditLoggingService auditLoggingService;
    private final TaskLifecycleService taskLifecycleService;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final ObjectMapper objectMapper;
    private final MetricService metricService;

    public RagPipelineOrchestrator(List<RagPipelineStep> allPipelineSteps,
                                   RagPostProcessingOrchestrator postProcessingOrchestrator,
                                   AuditLoggingService auditLoggingService,
                                   TaskLifecycleService taskLifecycleService,
                                   JsonExtractorUtil jsonExtractorUtil,
                                   ObjectMapper objectMapper,
                                   MetricService metricService) {
        this.postProcessingOrchestrator = postProcessingOrchestrator;
        this.auditLoggingService = auditLoggingService;
        this.taskLifecycleService = taskLifecycleService;
        this.jsonExtractorUtil = jsonExtractorUtil;
        this.objectMapper = objectMapper;
        this.metricService = metricService;

        this.generationStep = allPipelineSteps.stream()
                .filter(GenerationStep.class::isInstance)
                .map(GenerationStep.class::cast)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Не найден GenerationStep в конфигурации бинов."));

        this.preGenerationSteps = allPipelineSteps.stream()
                .filter(step -> !(step instanceof GenerationStep))
                .toList();
    }

    public Mono<RagAnswer> queryAsync(String query, List<Message> history, int topK, double similarityThreshold, UUID sessionId, UUID taskId) {
        return Mono.deferContextual(ctx -> {
            String requestId = ctx.getOrDefault("requestId", UUID.randomUUID().toString());
            RagFlowContext initialContext = new RagFlowContext(query, history, topK, similarityThreshold, sessionId);

            return executePreGenerationPipeline(initialContext)
                    .flatMap(context -> metricService.recordTimer(
                            "rag.step.generation",
                            () -> generationStep.process(context)
                    ))
                    .map(finalContext -> {
                        RagAnswer originalAnswer = finalContext.finalAnswer();

                        // !!! ВАЖНО: Извлекаем чистый текст из JSON !!!
                        String cleanText = extractFinalAnswerText(originalAnswer.answer());

                        RagAnswer cleanedAnswer = new RagAnswer(
                                cleanText,
                                originalAnswer.sourceCitations(),
                                originalAnswer.queryFormationHistory(),
                                originalAnswer.finalPrompt(),
                                originalAnswer.trustScoreReport(),
                                originalAnswer.validationReport()
                        );
                        return finalContext.withFinalAnswer(cleanedAnswer);
                    })
                    .doOnNext(finalContext -> triggerPostProcessing(requestId, taskId, sessionId, finalContext.originalQuery(),
                            finalContext.finalAnswer(), finalContext.rerankedDocuments(), finalContext.finalPrompt().getContents()))
                    .map(RagFlowContext::finalAnswer);
        });
    }

    /**
     * Выполняет полный RAG-конвейер для потокового (stream) запроса.
     */
    public Flux<StreamingResponsePart> queryStream(String query, List<Message> history, int topK, double similarityThreshold, UUID sessionId, UUID taskId) {
        return Flux.deferContextual(ctx -> {
            String requestId = ctx.getOrDefault("requestId", UUID.randomUUID().toString());
            RagFlowContext initialContext = new RagFlowContext(query, history, topK, similarityThreshold, sessionId);

            return executePreGenerationPipeline(initialContext).flatMapMany(context -> {
                // Аккумулятор состояния для конкретного запроса.
                // Создается внутри замыкания flatMapMany, что обеспечивает изоляцию данных между запросами.
                ResponseAccumulator accumulator = new ResponseAccumulator();

                return generationStep.generateStructuredStream(
                                context.finalPrompt(),
                                context.rerankedDocuments(),
                                extractQueryHistory(context)
                        )
                        .doOnNext(accumulator::append)
                        .map(part -> {
                            // В потоковом режиме мы не можем парсить JSON на лету, так как он приходит по частям.
                            // Поэтому мы транслируем части как есть.
                            // !!! ОДНАКО: Если клиент ожидает чистый текст, а мы шлем куски JSON, это проблема.
                            // Для стриминга лучше НЕ использовать JSON-режим в промпте, если мы хотим стримить по токенам.
                            // Либо клиент (фронтенд) должен уметь парсить стрим JSON, что сложно.

                            // РЕШЕНИЕ: Для потокового режима мы будем отправлять сырые данные,
                            // а "чистку" делать только в finalizeStream для логов.
                            // Фронтенд должен быть готов к тому, что придет JSON, и уметь извлекать из него текст.
                            // См. обновление MessageContent.tsx на фронтенде.
                            return part;
                        })
                        .doFinally(signal -> finalizeStream(signal, accumulator, context, query, requestId, taskId, sessionId));
            });
        });
    }

    private Mono<RagFlowContext> executePreGenerationPipeline(RagFlowContext initialContext) {
        return Flux.fromIterable(preGenerationSteps)
                .reduce(Mono.just(initialContext), (contextMono, step) ->
                        contextMono.flatMap(ctx ->
                                metricService.recordTimer(
                                        "rag.step." + step.getClass().getSimpleName(),
                                        () -> step.process(ctx)
                                )
                        )
                )
                .flatMap(mono -> mono);
    }

    /**
     * Логика завершения потока: очистка ответа, сборка финального объекта и запуск постобработки.
     */
    private void finalizeStream(SignalType signal, ResponseAccumulator accumulator, RagFlowContext context,
                                String query, String requestId, UUID taskId, UUID sessionId) {
        if (signal == SignalType.CANCEL) {
            log.warn("Поток RAG для задачи {} был отменен клиентом.", taskId);
        }
        // Формируем финальный ответ для аудита
        String rawAnswer = accumulator.getFullText();
        String cleanAnswer = extractFinalAnswerText(rawAnswer);
        // Если в потоке не пришел промпт (ошибка до генерации), берем из контекста
        String finalPrompt = accumulator.getFinalPrompt() != null ? accumulator.getFinalPrompt() :
                (context.finalPrompt() != null ? context.finalPrompt().getContents() : "");
        RagAnswer finalAnswer = new RagAnswer(
                cleanAnswer,
                accumulator.getCitations(),
                extractQueryHistory(context),
                finalPrompt
        );
        // Запускаем постобработку (асинхронно, fire-and-forget)
        triggerPostProcessing(requestId, taskId, sessionId, query, finalAnswer, context.rerankedDocuments(), finalPrompt);
    }

    private void triggerPostProcessing(String requestId, UUID taskId, UUID sessionId, String query,
                                       RagAnswer answer, List<org.springframework.ai.document.Document> documents, String promptContent) {
        auditLoggingService.logInteraction(
                requestId, taskId, sessionId, query, answer.sourceCitations(),
                promptContent, answer.answer(), answer.queryFormationHistory()
        ).subscribe();

        var processingContext = new RagProcessingContext(requestId, query, documents,
                new org.springframework.ai.chat.prompt.Prompt(promptContent), answer, sessionId);

        postProcessingOrchestrator.process(processingContext);
    }

    private List<QueryFormationStep> extractQueryHistory(RagFlowContext context) {
        return context.processedQueries() != null ? context.processedQueries().formationHistory() : List.of();
    }

    /**
     * Парсит "грязный" ответ от LLM (который может содержать JSON) и извлекает чистый текст из поля finalAnswer.
     */
    private String extractFinalAnswerText(String rawText) {
        if (rawText == null || rawText.isBlank()) return "";

        // Используем JsonExtractorUtil для надежного поиска JSON-блока
        String jsonBlock = jsonExtractorUtil.extractJsonBlock(rawText);

        if (!jsonBlock.isEmpty()) {
            try {
                JsonNode rootNode = objectMapper.readTree(jsonBlock);
                if (rootNode.has("finalAnswer")) {
                    return rootNode.get("finalAnswer").asText();
                }
            } catch (Exception e) {
                log.warn("Не удалось распарсить извлеченный JSON блок: {}", e.getMessage());
            }
        }

        // Если JSON не найден или парсинг не удался, возвращаем исходный текст.
        // Возможно, модель ответила без JSON, несмотря на инструкции.
        return rawText;
    }

    @Getter
    private static class ResponseAccumulator {
        private final StringBuilder textBuilder = new StringBuilder();
        private final List<SourceCitation> citations = new ArrayList<>();
        private String finalPrompt;

        void append(StreamingResponsePart part) {
            if (part instanceof StreamingResponsePart.Content content) {
                textBuilder.append(content.text());
            } else if (part instanceof StreamingResponsePart.Sources sources) {
                citations.addAll(sources.sources());
                if (sources.finalPrompt() != null) {
                    this.finalPrompt = sources.finalPrompt();
                }
            }
        }

        String getFullText() {
            return textBuilder.toString();
        }
    }
}
