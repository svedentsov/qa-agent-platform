package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.monitoring.AuditLoggingService.AuditLoggingService;
import com.example.ragollama.rag.api.dto.StreamingResponsePart;
import com.example.ragollama.rag.domain.model.RagAnswer;
import com.example.ragollama.rag.domain.model.SourceCitation;
import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import com.example.ragollama.rag.postprocessing.RagPostProcessingOrchestrator;
import com.example.ragollama.rag.postprocessing.RagProcessingContext;
import com.example.ragollama.shared.task.TaskLifecycleService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.ai.chat.messages.Message;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Главный сервис-оркестратор, управляющий выполнением RAG-конвейера в реактивном стиле.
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

    public RagPipelineOrchestrator(List<RagPipelineStep> allPipelineSteps,
                                   RagPostProcessingOrchestrator postProcessingOrchestrator,
                                   AuditLoggingService auditLoggingService,
                                   TaskLifecycleService taskLifecycleService,
                                   JsonExtractorUtil jsonExtractorUtil,
                                   ObjectMapper objectMapper) {
        this.postProcessingOrchestrator = postProcessingOrchestrator;
        this.auditLoggingService = auditLoggingService;
        this.taskLifecycleService = taskLifecycleService;
        this.jsonExtractorUtil = jsonExtractorUtil;
        this.objectMapper = objectMapper;

        this.generationStep = allPipelineSteps.stream()
                .filter(GenerationStep.class::isInstance)
                .map(GenerationStep.class::cast)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Конфигурация невалидна: в конвейере должен быть ровно один GenerationStep."));

        this.preGenerationSteps = allPipelineSteps.stream()
                .filter(step -> !(step instanceof GenerationStep))
                .toList();

        log.info("RagPipelineOrchestrator инициализирован. Пред-генерационных шагов: {}, Шаг генерации: {}.",
                preGenerationSteps.size(), generationStep.getClass().getSimpleName());
    }

    /**
     * Выполняет полный RAG-конвейер для не-потокового (async) запроса.
     */
    public Mono<RagAnswer> queryAsync(String query, List<Message> history, int topK, double similarityThreshold, UUID sessionId, UUID taskId) {
        final String requestId = MDC.get("requestId");
        RagFlowContext initialContext = new RagFlowContext(query, history, topK, similarityThreshold, sessionId);

        return executePreGenerationPipeline(initialContext)
                .flatMap(generationStep::process)
                .map(finalContext -> {
                    String rawAnswer = finalContext.finalAnswer().answer();
                    String cleanAnswer = extractFinalAnswer(rawAnswer);

                    RagAnswer cleanedRagAnswer = new RagAnswer(
                            cleanAnswer,
                            finalContext.finalAnswer().sourceCitations(),
                            finalContext.finalAnswer().queryFormationHistory(),
                            finalContext.finalAnswer().finalPrompt(),
                            finalContext.finalAnswer().trustScoreReport(),
                            finalContext.finalAnswer().validationReport()
                    );

                    return finalContext.withFinalAnswer(cleanedRagAnswer);
                })
                .doOnNext(finalContext -> {
                    triggerPostProcessing(requestId, taskId, sessionId, finalContext.originalQuery(),
                            finalContext.finalAnswer(), finalContext.rerankedDocuments(), finalContext.finalPrompt().getContents());
                })
                .map(RagFlowContext::finalAnswer);
    }

    /**
     * Выполняет полный RAG-конвейер для потокового (stream) запроса.
     * <p>
     * Исправлено: Убрано использование .share(), чтобы избежать race condition при подписке.
     * Вместо этого состояние накапливается в локальных переменных внутри замыкания flatMapMany.
     */
    public Flux<StreamingResponsePart> queryStream(String query, List<Message> history, int topK, double similarityThreshold, UUID sessionId, UUID taskId) {
        final String requestId = MDC.get("requestId");
        RagFlowContext initialContext = new RagFlowContext(query, history, topK, similarityThreshold, sessionId);

        return executePreGenerationPipeline(initialContext).flatMapMany(context -> {
            // Локальные аккумуляторы состояния для данного конкретного запроса
            // StringBuilder не потокобезопасен, но в реактивном потоке события обрабатываются последовательно
            StringBuilder fullResponseBuilder = new StringBuilder();
            AtomicReference<String> finalPromptRef = new AtomicReference<>(context.finalPrompt().getContents());
            // Используем CopyOnWriteArrayList на случай, если Sources придут несколько раз (редко, но безопасно)
            List<SourceCitation> citationsRef = new CopyOnWriteArrayList<>();

            return generationStep.generateStructuredStream(
                            context.finalPrompt(),
                            context.rerankedDocuments(),
                            context.processedQueries() != null ? context.processedQueries().formationHistory() : List.of()
                    )
                    .doOnNext(part -> {
                        // Накапливаем данные по мере прохождения потока
                        if (part instanceof StreamingResponsePart.Content content) {
                            fullResponseBuilder.append(content.text());
                        } else if (part instanceof StreamingResponsePart.Sources sources) {
                            citationsRef.addAll(sources.sources());
                            if (sources.finalPrompt() != null) {
                                finalPromptRef.set(sources.finalPrompt());
                            }
                        }
                    })
                    .doOnComplete(() -> {
                        // Логика, выполняемая ПОСЛЕ успешного завершения потока
                        String fullRawAnswer = fullResponseBuilder.toString();
                        String cleanAnswer = extractFinalAnswer(fullRawAnswer);
                        String finalPrompt = finalPromptRef.get();

                        RagAnswer answerForPostProcessing = new RagAnswer(
                                cleanAnswer,
                                citationsRef,
                                context.processedQueries() != null ? context.processedQueries().formationHistory() : List.of(),
                                finalPrompt
                        );

                        // Запускаем аудит и постобработку асинхронно
                        triggerPostProcessing(requestId, taskId, sessionId, query, answerForPostProcessing,
                                context.rerankedDocuments(), finalPrompt);
                    })
                    .doOnError(e -> log.error("Ошибка в потоке генерации для задачи {}: {}", taskId, e.getMessage()));
        });
    }

    private Mono<RagFlowContext> executePreGenerationPipeline(RagFlowContext initialContext) {
        return Flux.fromIterable(preGenerationSteps)
                .reduce(Mono.just(initialContext), (contextMono, step) -> contextMono.flatMap(step::process))
                .flatMap(mono -> mono);
    }

    /**
     * Запускает асинхронные задачи аудита и постобработки.
     */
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

    private String extractFinalAnswer(String rawText) {
        if (rawText == null || rawText.isBlank()) return "";
        if (!rawText.trim().startsWith("{")) return rawText;

        try {
            String jsonBlock = jsonExtractorUtil.extractJsonBlock(rawText);
            if (jsonBlock.isEmpty()) return rawText;

            JsonNode rootNode = objectMapper.readTree(jsonBlock);
            if (rootNode.has("finalAnswer")) {
                return rootNode.get("finalAnswer").asText();
            }
        } catch (Exception e) {
            log.warn("Не удалось извлечь finalAnswer из JSON-ответа LLM.", e);
        }
        return rawText;
    }
}
