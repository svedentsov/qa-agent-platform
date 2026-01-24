package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.monitoring.AuditLoggingService.AuditLoggingService;
import com.example.ragollama.rag.api.dto.StreamingResponsePart;
import com.example.ragollama.rag.domain.RagResponseProcessor;
import com.example.ragollama.rag.domain.generation.RagAnswerRefinerAgent;
import com.example.ragollama.rag.domain.model.QueryFormationStep;
import com.example.ragollama.rag.domain.model.RagAnswer;
import com.example.ragollama.rag.domain.model.SourceCitation;
import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import com.example.ragollama.rag.postprocessing.RagPostProcessingOrchestrator;
import com.example.ragollama.rag.postprocessing.RagProcessingContext;
import com.example.ragollama.shared.metrics.MetricService;
import com.example.ragollama.shared.task.TaskLifecycleService;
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
 */
@Slf4j
@Service
public class RagPipelineOrchestrator {

    private final RagPostProcessingOrchestrator postProcessingOrchestrator;
    private final List<RagPipelineStep> preGenerationSteps;
    private final GenerationStep generationStep;
    private final ResponseValidationStep validationStep;
    private final RagAnswerRefinerAgent refinerAgent;
    private final AuditLoggingService auditLoggingService;
    private final TaskLifecycleService taskLifecycleService;
    private final MetricService metricService;
    private final RagResponseProcessor responseProcessor;

    public RagPipelineOrchestrator(List<RagPipelineStep> allPipelineSteps,
                                   RagPostProcessingOrchestrator postProcessingOrchestrator,
                                   AuditLoggingService auditLoggingService,
                                   TaskLifecycleService taskLifecycleService,
                                   MetricService metricService,
                                   RagResponseProcessor responseProcessor,
                                   RagAnswerRefinerAgent refinerAgent) {
        this.postProcessingOrchestrator = postProcessingOrchestrator;
        this.auditLoggingService = auditLoggingService;
        this.taskLifecycleService = taskLifecycleService;
        this.metricService = metricService;
        this.responseProcessor = responseProcessor;
        this.refinerAgent = refinerAgent;

        // Явное извлечение ключевых шагов для управления потоком
        this.generationStep = (GenerationStep) allPipelineSteps.stream()
                .filter(GenerationStep.class::isInstance).findFirst()
                .orElseThrow(() -> new IllegalStateException("GenerationStep not found"));

        this.validationStep = (ResponseValidationStep) allPipelineSteps.stream()
                .filter(ResponseValidationStep.class::isInstance).findFirst()
                .orElseThrow(() -> new IllegalStateException("ResponseValidationStep not found"));
        this.preGenerationSteps = allPipelineSteps.stream()
                .filter(step -> !(step instanceof GenerationStep) && !(step instanceof ResponseValidationStep))
                .toList();
    }

    /**
     * Асинхронный RAG с поддержкой самокоррекции.
     */
    public Mono<RagAnswer> queryAsync(String query, List<Message> history, int topK, double similarityThreshold, UUID sessionId, UUID taskId) {
        return Mono.deferContextual(ctx -> {
            String requestId = ctx.getOrDefault("requestId", UUID.randomUUID().toString());
            RagFlowContext initialContext = new RagFlowContext(query, history, topK, similarityThreshold, sessionId);

            return executePreGenerationPipeline(initialContext)
                    // 1. Генерация ответа
                    .flatMap(context -> metricService.recordTimer("rag.step.generation", () -> generationStep.process(context)))
                    // 2. Валидация ответа (AI-Критик)
                    .flatMap(context -> metricService.recordTimer("rag.step.validation", () -> validationStep.process(context)))
                    // 3. Самокоррекция (Self-Correction Loop)
                    .flatMap(context -> {
                        RagAnswer answer = context.finalAnswer();
                        if (answer != null && answer.validationReport() != null && !answer.validationReport().isValid()) {
                            // Если валидатор нашел проблемы, запускаем "Редактора"
                            return refinerAgent.refine(answer, context.originalQuery(), context.rerankedDocuments())
                                    .map(context::withFinalAnswer);
                        }
                        return Mono.just(context);
                    })
                    .map(finalContext -> {
                        // Финальная очистка текста
                        RagAnswer answer = finalContext.finalAnswer();
                        String cleanText = responseProcessor.extractFinalAnswer(answer.answer());

                        // Собираем итоговый объект
                        RagAnswer cleanedAnswer = new RagAnswer(
                                cleanText,
                                answer.sourceCitations(),
                                answer.queryFormationHistory(),
                                answer.finalPrompt(),
                                answer.trustScoreReport(),
                                answer.validationReport()
                        );
                        return finalContext.withFinalAnswer(cleanedAnswer);
                    })
                    .doOnNext(finalContext -> triggerPostProcessing(requestId, taskId, sessionId, finalContext.originalQuery(),
                            finalContext.finalAnswer(), finalContext.rerankedDocuments(), finalContext.finalPrompt().getContents()))
                    .map(RagFlowContext::finalAnswer);
        });
    }

    // Для стриминга логика самокоррекции сложнее (нужно стримить, потом валидировать, потом посылать исправление).
    // В текущем MVP стриминг остается линейным, так как мы не можем "отменить" уже отправленные токены.
    // Однако, мы можем добавить постобработку (уведомление), если ответ оказался плохим.
    public Flux<StreamingResponsePart> queryStream(String query, List<Message> history, int topK, double similarityThreshold, UUID sessionId, UUID taskId) {
        return Flux.deferContextual(ctx -> {
            String requestId = ctx.getOrDefault("requestId", UUID.randomUUID().toString());
            RagFlowContext initialContext = new RagFlowContext(query, history, topK, similarityThreshold, sessionId);

            return executePreGenerationPipeline(initialContext).flatMapMany(context -> {
                ResponseAccumulator accumulator = new ResponseAccumulator();

                return generationStep.generateStructuredStream(
                                context.finalPrompt(),
                                context.rerankedDocuments(),
                                extractQueryHistory(context)
                        )
                        .doOnNext(accumulator::append)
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

    private void finalizeStream(SignalType signal, ResponseAccumulator accumulator, RagFlowContext context,
                                String query, String requestId, UUID taskId, UUID sessionId) {
        if (signal == SignalType.CANCEL) {
            log.warn("Поток RAG для задачи {} был отменен клиентом.", taskId);
        }
        String rawAnswer = accumulator.getFullText();
        String cleanAnswer = responseProcessor.extractFinalAnswer(rawAnswer);
        String finalPrompt = accumulator.getFinalPrompt() != null ? accumulator.getFinalPrompt() :
                (context.finalPrompt() != null ? context.finalPrompt().getContents() : "");

        RagAnswer finalAnswer = new RagAnswer(
                cleanAnswer,
                accumulator.getCitations(),
                extractQueryHistory(context),
                finalPrompt
        );
        // Запускаем пост-процессинг (логирование, асинхронная проверка grounding)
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
