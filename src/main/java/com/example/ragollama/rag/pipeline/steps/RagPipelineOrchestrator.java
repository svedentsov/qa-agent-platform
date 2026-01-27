package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.monitoring.AuditLoggingService.AuditLoggingService;
import com.example.ragollama.rag.api.dto.StreamingResponsePart;
import com.example.ragollama.rag.domain.RagResponseProcessor;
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
import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
public class RagPipelineOrchestrator {

    private final RagPostProcessingOrchestrator postProcessingOrchestrator;
    private final AuditLoggingService auditLoggingService;
    private final TaskLifecycleService taskLifecycleService;
    private final MetricService metricService;
    private final RagResponseProcessor responseProcessor;
    private final GenerationStep generationStep;
    private final List<RagPipelineStep> pipelineSteps;

    public RagPipelineOrchestrator(List<RagPipelineStep> allPipelineSteps,
                                   RagPostProcessingOrchestrator postProcessingOrchestrator,
                                   AuditLoggingService auditLoggingService,
                                   TaskLifecycleService taskLifecycleService,
                                   MetricService metricService,
                                   RagResponseProcessor responseProcessor) {
        this.postProcessingOrchestrator = postProcessingOrchestrator;
        this.auditLoggingService = auditLoggingService;
        this.taskLifecycleService = taskLifecycleService;
        this.metricService = metricService;
        this.responseProcessor = responseProcessor;

        List<RagPipelineStep> sortedSteps = new ArrayList<>(allPipelineSteps);
        AnnotationAwareOrderComparator.sort(sortedSteps);
        this.pipelineSteps = sortedSteps.stream()
                .filter(step -> !(step instanceof GenerationStep) && !(step instanceof ResponseValidationStep))
                .toList();
        this.generationStep = (GenerationStep) allPipelineSteps.stream()
                .filter(GenerationStep.class::isInstance).findFirst()
                .orElseThrow(() -> new IllegalStateException("GenerationStep not found required for streaming"));
    }

    /**
     * Асинхронный RAG. Выполняет шаги конвейера линейно.
     */
    public Mono<RagAnswer> queryAsync(String query, List<Message> history, int topK, double similarityThreshold, UUID sessionId, UUID taskId) {
        return Mono.deferContextual(ctx -> {
            String requestId = ctx.getOrDefault("requestId", UUID.randomUUID().toString());
            RagFlowContext initialContext = new RagFlowContext(query, history, topK, similarityThreshold, sessionId);

            return executePipeline(initialContext)
                    .doOnNext(finalContext -> {
                        if (finalContext.finalAnswer() != null) {
                            triggerPostProcessing(requestId, taskId, sessionId, finalContext.originalQuery(),
                                    finalContext.finalAnswer(), finalContext.rerankedDocuments(),
                                    finalContext.finalPrompt() != null ? finalContext.finalPrompt().getContents() : "");
                        }
                    })
                    .map(RagFlowContext::finalAnswer);
        });
    }

    /**
     * Выполняет все шаги конвейера последовательно.
     */
    private Mono<RagFlowContext> executePipeline(RagFlowContext initialContext) {
        // Flux.fromIterable + reduce = Линейное выполнение асинхронных задач
        return Flux.fromIterable(pipelineSteps)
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
     * Обработка RAG в потоковом режиме.
     * <p>
     * Примечание: Стриминг по своей природе сложнее для композиции, так как требует
     * возврата Flux<Chunk> вместо Mono<Context>. Здесь мы пока оставляем специализированную
     * логику, но выполняем Pre-Generation шаги через общий механизм.
     */
    public Flux<StreamingResponsePart> queryStream(String query, List<Message> history, int topK, double similarityThreshold, UUID sessionId, UUID taskId) {
        return Flux.deferContextual(ctx -> {
            String requestId = ctx.getOrDefault("requestId", UUID.randomUUID().toString());
            RagFlowContext initialContext = new RagFlowContext(query, history, topK, similarityThreshold, sessionId);

            // Выполняем все шаги ДО генерации (Pre-Generation), используя общий пайплайн.
            // Нам нужно отфильтровать CompositeStep, так как он не поддерживает стриминг,
            // и выполнить шаги до Order(40).
            List<RagPipelineStep> preGenSteps = pipelineSteps.stream()
                    .filter(step -> !(step instanceof RobustGenerationCompositeStep))
                    // Пропускаем шаги, которые должны идти после генерации (если такие будут)
                    // В текущей конфигурации Generation - это Order(40), все что меньше - pre-gen.
                    .toList();

            return executeSteps(initialContext, preGenSteps).flatMapMany(context -> {
                ResponseAccumulator accumulator = new ResponseAccumulator();

                return generationStep.generateStructuredStream(
                                context.finalPrompt(), // Note: AugmentationStep (Order 38) уже должен заполнить это
                                context.rerankedDocuments(),
                                extractQueryHistory(context)
                        )
                        .doOnNext(accumulator::append)
                        .doFinally(signal -> finalizeStream(signal, accumulator, context, query, requestId, taskId, sessionId));
            });
        });
    }

    private Mono<RagFlowContext> executeSteps(RagFlowContext initial, List<RagPipelineStep> steps) {
        return Flux.fromIterable(steps)
                .reduce(Mono.just(initial), (contextMono, step) ->
                        contextMono.flatMap(step::process)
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
        // Запускаем пост-процессинг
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
