package com.svedentsov.qa.rag.pipeline.steps;

import com.svedentsov.qa.agentops.application.service.RagAgentOpsRuntimeRecorder;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.monitoring.AuditLoggingService.AuditLoggingService;
import com.svedentsov.qa.rag.api.dto.StreamingResponsePart;
import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.rag.pipeline.RagFlowContext;
import com.svedentsov.qa.rag.pipeline.RagPipelineStep;
import com.svedentsov.qa.rag.postprocessing.RagPostProcessingOrchestrator;
import com.svedentsov.qa.rag.postprocessing.RagProcessingContext;
import com.svedentsov.qa.shared.metrics.MetricService;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.ai.chat.messages.Message;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
@Service
public class RagPipelineOrchestrator {

    private final RagPostProcessingOrchestrator postProcessingOrchestrator;
    private final AuditLoggingService auditLoggingService;
    private final TaskLifecycleService taskLifecycleService;
    private final AssistantTaskEventPort taskEventPort;
    private final MetricService metricService;
    private final RagResponseProcessor responseProcessor;
    private final RagAgentOpsRuntimeRecorder agentOpsRuntimeRecorder;
    private final boolean verboseTrace;

    private final List<RagPipelineStep> preGenerationSteps;
    private final GenerationStep generationStep;
    private static final String COMPACT_RETRIEVAL_STEP = "Поиск источников";
    private static final String COMPACT_ANSWER_STEP = "Формирование ответа";

    // Маппинг имен классов шагов в читаемые названия для UI
    private static final Map<Class<?>, String> STEP_NAMES = Map.of(
            PromptGuardStep.class, "Проверка безопасности запроса",
            QueryProcessingStep.class, "Анализ и оптимизация запроса",
            RetrievalStep.class, "Поиск в базе знаний",
            RerankingStep.class, "Переранжирование результатов",
            GraphExpansionStep.class, "Поиск связей в графе",
            ContextExpansionStep.class, "Расширение контекста",
            ContextualCompressionStep.class, "Сжатие контекста",
            AugmentationStep.class, "Формирование финального промпта"
    );

    public RagPipelineOrchestrator(
            List<RagPipelineStep> allPipelineSteps,
            RagPostProcessingOrchestrator postProcessingOrchestrator,
            AuditLoggingService auditLoggingService,
            TaskLifecycleService taskLifecycleService,
            AssistantTaskEventPort taskEventPort,
            MetricService metricService,
            RagResponseProcessor responseProcessor,
            RagAgentOpsRuntimeRecorder agentOpsRuntimeRecorder,
            @Value("${app.rag.trace.verbose.enabled:false}") boolean verboseTrace) {

        this.postProcessingOrchestrator = postProcessingOrchestrator;
        this.auditLoggingService = auditLoggingService;
        this.taskLifecycleService = taskLifecycleService;
        this.taskEventPort = taskEventPort;
        this.metricService = metricService;
        this.responseProcessor = responseProcessor;
        this.agentOpsRuntimeRecorder = agentOpsRuntimeRecorder;
        this.verboseTrace = verboseTrace;

        List<RagPipelineStep> sortedSteps = new ArrayList<>(allPipelineSteps);
        AnnotationAwareOrderComparator.sort(sortedSteps);

        this.generationStep = (GenerationStep) sortedSteps.stream()
                .filter(step -> step instanceof GenerationStep)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("GenerationStep is required but not found in context"));

        this.preGenerationSteps = sortedSteps.stream()
                .filter(step -> !(step instanceof GenerationStep)
                        && !(step instanceof ResponseValidationStep)
                        && !(step instanceof RobustGenerationCompositeStep))
                .toList();
    }

    public Mono<RagAnswer> queryAsync(UUID projectId, String query, List<Message> history, int topK, double similarityThreshold, UUID sessionId, UUID taskId, List<UUID> fileIds, List<UUID> knowledgeIds, String modelName) {
        return Mono.defer(() -> {
            Objects.requireNonNull(projectId, "projectId");
            String requestId = UUID.randomUUID().toString();
            RagFlowContext initialContext = new RagFlowContext(query, history, topK, similarityThreshold, sessionId, fileIds, knowledgeIds, modelName);

            // Передаем taskId для трекинга шагов
                    return executePipeline(initialContext, taskId)
                            .flatMap(context -> generationStep.process(context))
                            .map(finalContext -> finalContext.withFinalAnswer(stabilizeAnswer(finalContext)))
                            .flatMap(finalContext -> {
                                if (finalContext.finalAnswer() != null) {
                                    return triggerPostProcessing(
                                            requestId,
                                            taskId,
                                            sessionId,
                                            projectId,
                                            finalContext.originalQuery(),
                                            finalContext.finalAnswer(),
                                            finalContext.allDocuments(),
                                            finalContext.finalPrompt() != null ? finalContext.finalPrompt().getContents() : ""
                                    ).thenReturn(finalContext);
                                }
                                return Mono.just(finalContext);
                            })
                    .map(RagFlowContext::finalAnswer);
        });
    }

    private Mono<RagFlowContext> executePipeline(RagFlowContext initialContext, UUID taskId) {
        return Flux.fromIterable(preGenerationSteps)
                .reduce(Mono.just(initialContext), (contextMono, step) ->
                        contextMono.flatMap(ctx -> {
                            // 1. Определяем имя шага
                            String stepName = STEP_NAMES.getOrDefault(step.getClass(), step.getClass().getSimpleName());

                            // 2. Отправляем событие "Начало шага" (RUNNING)
                            if (verboseTrace) {
                                taskEventPort.emit(taskId,
                                        new AssistantStreamEvent.ThinkingThought(
                                                stepName, AssistantStreamEvent.ThoughtStatus.RUNNING));
                            }

                            // 3. Выполняем шаг с замером метрик
                            return metricService.recordTimer("rag.step." + step.getClass().getSimpleName(), () -> step.process(ctx))
                                    .doOnSuccess(resultCtx -> {
                                        // 4. Отправляем событие "Конец шага" (COMPLETED)
                                        if (verboseTrace) {
                                            taskEventPort.emit(taskId,
                                                    new AssistantStreamEvent.ThinkingThought(
                                                            stepName, AssistantStreamEvent.ThoughtStatus.COMPLETED));
                                        }
                                    })
                                    .doOnError(e -> {
                                        // Опционально: можно отправлять статус FAILED, но пока просто логируем
                                        log.error("Шаг {} завершился ошибкой: {}", stepName, e.getMessage());
                                    });
                        })
                )
                .flatMap(mono -> mono);
    }

    public Flux<StreamingResponsePart> queryStream(UUID projectId, String query, List<Message> history, int topK, double similarityThreshold, UUID sessionId, UUID taskId, List<UUID> fileIds, List<UUID> knowledgeIds, String modelName) {
        return Flux.defer(() -> {
            Objects.requireNonNull(projectId, "projectId");
            String requestId = UUID.randomUUID().toString();
            RagFlowContext initialContext = new RagFlowContext(query, history, topK, similarityThreshold, sessionId, fileIds, knowledgeIds, modelName);
            AtomicReference<ResponseAccumulator> accumulatorRef = new AtomicReference<>(new ResponseAccumulator());
            if (!verboseTrace) {
                taskEventPort.emit(taskId,
                        new AssistantStreamEvent.ThinkingThought(
                                COMPACT_RETRIEVAL_STEP, AssistantStreamEvent.ThoughtStatus.RUNNING));
            }
            return executePipeline(initialContext, taskId)
                    .flatMapMany(context -> {
                        // Перед генерацией сообщаем, что начинаем отвечать
                        taskEventPort.emit(taskId,
                                new AssistantStreamEvent.ThinkingThought(
                                        "Генерация ответа", AssistantStreamEvent.ThoughtStatus.RUNNING));

                        return generationStep.generateStructuredStream(context.finalPrompt(), context.allDocuments(), extractQueryHistory(context), context.modelName())
                                .doOnNext(part -> accumulatorRef.get().append(part))
                                .concatWith(Mono.defer(() -> {
                                    taskEventPort.emit(taskId, new AssistantStreamEvent.ThinkingThought(
                                            "Генерация ответа", AssistantStreamEvent.ThoughtStatus.COMPLETED));
                                    return finalizeStream(
                                        accumulatorRef.get(), context, query, requestId, taskId, sessionId
                                        , projectId
                                    ).then(Mono.<StreamingResponsePart>empty());
                                }));
                    });
        });
    }

    private Mono<Void> finalizeStream(ResponseAccumulator accumulator, RagFlowContext context,
                                      String query, String requestId, UUID taskId, UUID sessionId,
                                      UUID projectId) {
        String rawAnswer = accumulator.getFullText();
        String cleanAnswer = responseProcessor.extractFinalAnswer(rawAnswer);
        cleanAnswer = responseProcessor.stabilizeFinalAnswerFromSources(cleanAnswer, accumulator.getCitations(), query);
        String finalPrompt = accumulator.getFinalPrompt() != null ? accumulator.getFinalPrompt() :
                (context.finalPrompt() != null ? context.finalPrompt().getContents() : "");

        RagAnswer finalAnswer = new RagAnswer(
                cleanAnswer,
                accumulator.getCitations(),
                extractQueryHistory(context),
                finalPrompt,
                null, null,
                accumulator.getTotalTokens(),
                accumulator.getDurationMs(),
                accumulator.getModelName()
        );
        return triggerPostProcessing(
                requestId, taskId, sessionId, projectId, query, finalAnswer, context.allDocuments(), finalPrompt);
    }

    private RagAnswer stabilizeAnswer(RagFlowContext context) {
        RagAnswer answer = context.finalAnswer();
        if (answer == null) {
            return null;
        }
        String cleanAnswer = responseProcessor.extractFinalAnswer(answer.answer());
        cleanAnswer = responseProcessor.stabilizeFinalAnswerFromDocuments(cleanAnswer, context.allDocuments(), context.originalQuery());
        return new RagAnswer(
                cleanAnswer,
                answer.sourceCitations(),
                answer.queryFormationHistory(),
                answer.finalPrompt(),
                answer.trustScoreReport(),
                answer.validationReport(),
                answer.totalTokens(),
                answer.durationMs(),
                answer.modelName()
        );
    }

    private Mono<Void> triggerPostProcessing(String requestId, UUID taskId, UUID sessionId, UUID projectId, String query,
                                             RagAnswer answer, List<org.springframework.ai.document.Document> documents,
                                             String promptContent) {
        return Mono.defer(() -> {
            postProcessingOrchestrator.process(new RagProcessingContext(
                    requestId,
                    projectId,
                    query,
                    documents,
                    new org.springframework.ai.chat.prompt.Prompt(promptContent),
                    answer,
                    sessionId
            ));

            Mono<Void> auditWrite = auditLoggingService.logInteraction(
                            projectId,
                            requestId,
                            taskId,
                            sessionId,
                            query,
                            answer.sourceCitations(),
                            promptContent,
                            answer.answer(),
                            answer.queryFormationHistory()
                    )
                    .subscribeOn(reactor.core.scheduler.Schedulers.boundedElastic());

            UUID runId = resolveAgentOpsRunId(taskId, sessionId, requestId);
            Mono<Void> agentOpsWrite = agentOpsRuntimeRecorder.recordCompletedRun(
                            RagAgentOpsRuntimeRecorder.RagRuntimeCommand.builder()
                                    .runId(runId)
                                    .agentName("rag")
                                    .modelName(answer.modelName())
                                    .query(query)
                                    .answer(answer)
                                    .retrievedDocuments(documents)
                                    .rerankedDocuments(documents)
                                    .finalPrompt(promptContent)
                                    .completedAt(java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC))
                                    .durationMs(answer.durationMs())
                                    .build()
                    )
                    .subscribeOn(reactor.core.scheduler.Schedulers.boundedElastic())
                    // AgentOps is auxiliary analytics. Its temporary storage failure must not
                    // turn an already generated and audited assistant answer into a UI error.
                    .onErrorResume(error -> {
                        log.warn("AgentOps RAG recording failed for requestId {}; answer remains valid: {}",
                                requestId, error.getClass().getSimpleName());
                        return Mono.empty();
                    });

            return Mono.whenDelayError(auditWrite, agentOpsWrite);
        });
    }

    private UUID resolveAgentOpsRunId(UUID taskId, UUID sessionId, String requestId) {
        if (taskId != null) {
            return taskId;
        }
        if (sessionId != null) {
            return sessionId;
        }
        try {
            return UUID.fromString(requestId);
        } catch (RuntimeException ignored) {
            return UUID.nameUUIDFromBytes(requestId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private List<QueryFormationStep> extractQueryHistory(RagFlowContext context) {
        return context.processedQueries() != null ? context.processedQueries().formationHistory() : List.of();
    }

    @Getter
    private static class ResponseAccumulator {
        private final StringBuilder textBuilder = new StringBuilder();
        private final List<SourceCitation> citations = new ArrayList<>();
        private String finalPrompt;
        private Integer totalTokens;
        private Long durationMs;
        private String modelName;

        void append(StreamingResponsePart part) {
            switch (part) {
                case StreamingResponsePart.Content content -> textBuilder.append(content.text());
                case StreamingResponsePart.Sources sources -> {
                    citations.addAll(sources.sources());
                    if (sources.finalPrompt() != null) this.finalPrompt = sources.finalPrompt();
                }
                case StreamingResponsePart.Statistics stats -> {
                    this.totalTokens = stats.totalTokens();
                    this.durationMs = stats.durationMs();
                    this.modelName = stats.model();
                }
                default -> {
                }
            }
        }

        String getFullText() {
            return textBuilder.toString();
        }
    }
}
