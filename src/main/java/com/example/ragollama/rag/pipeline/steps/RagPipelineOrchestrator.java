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
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.ai.chat.messages.Message;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Главный сервис-оркестратор, управляющий выполнением RAG-конвейера в реактивном стиле.
 * <p>
 * Отвечает за последовательное выполнение всех шагов конвейера (предобработка запроса,
 * извлечение, ранжирование, генерация) и запуск асинхронных задач постобработки
 * (логирование, сбор метрик, верификация).
 */
@Slf4j
@Service
public class RagPipelineOrchestrator {

    private final RagPostProcessingOrchestrator postProcessingOrchestrator;
    private final List<RagPipelineStep> preGenerationSteps;
    private final GenerationStep generationStep;
    private final AuditLoggingService auditLoggingService;
    private final TaskLifecycleService taskLifecycleService;

    /**
     * Конструктор для внедрения зависимостей. Автоматически разделяет все шаги
     * конвейера на те, что выполняются до генерации, и сам шаг генерации.
     *
     * @param allPipelineSteps           Список всех бинов, реализующих {@link RagPipelineStep}.
     * @param postProcessingOrchestrator Оркестратор для задач постобработки.
     * @param auditLoggingService        Сервис для записи аудиторских логов.
     * @param taskLifecycleService       Сервис для управления жизненным циклом задач.
     */
    public RagPipelineOrchestrator(List<RagPipelineStep> allPipelineSteps,
                                   RagPostProcessingOrchestrator postProcessingOrchestrator,
                                   AuditLoggingService auditLoggingService,
                                   TaskLifecycleService taskLifecycleService) {
        this.postProcessingOrchestrator = postProcessingOrchestrator;
        this.auditLoggingService = auditLoggingService;
        this.taskLifecycleService = taskLifecycleService;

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
     *
     * @param query               Исходный запрос пользователя.
     * @param history             История сообщений из чата.
     * @param topK                Количество извлекаемых документов.
     * @param similarityThreshold Порог схожести.
     * @param sessionId           ID сессии чата.
     * @param taskId              ID асинхронной задачи.
     * @return {@link Mono} с финальным, обогащенным ответом {@link RagAnswer}.
     */
    public Mono<RagAnswer> queryAsync(String query, List<Message> history, int topK, double similarityThreshold, UUID sessionId, UUID taskId) {
        final String requestId = MDC.get("requestId");
        RagFlowContext initialContext = new RagFlowContext(query, history, topK, similarityThreshold, sessionId);

        return executePreGenerationPipeline(initialContext)
                .flatMap(generationStep::process)
                .doOnNext(finalContext -> {
                    auditLoggingService.logInteraction(
                            requestId,
                            taskId,
                            finalContext.sessionId(),
                            finalContext.originalQuery(),
                            finalContext.finalAnswer().sourceCitations(),
                            finalContext.finalPrompt().getContents(),
                            finalContext.finalAnswer().answer(),
                            finalContext.finalAnswer().queryFormationHistory()
                    ).subscribe();

                    var processingContext = new RagProcessingContext(
                            requestId, finalContext.originalQuery(), finalContext.rerankedDocuments(),
                            finalContext.finalPrompt(), finalContext.finalAnswer(), finalContext.sessionId());
                    postProcessingOrchestrator.process(processingContext);
                })
                .map(RagFlowContext::finalAnswer);
    }

    /**
     * Выполняет полный RAG-конвейер для потокового (stream) запроса.
     *
     * @param query               Исходный запрос пользователя.
     * @param history             История сообщений из чата.
     * @param topK                Количество извлекаемых документов.
     * @param similarityThreshold Порог схожести.
     * @param sessionId           ID сессии чата.
     * @param taskId              ID асинхронной задачи.
     * @return {@link Flux} со структурированными частями ответа {@link StreamingResponsePart}.
     */
    public Flux<StreamingResponsePart> queryStream(String query, List<Message> history, int topK, double similarityThreshold, UUID sessionId, UUID taskId) {
        final String requestId = MDC.get("requestId");
        RagFlowContext initialContext = new RagFlowContext(query, history, topK, similarityThreshold, sessionId);

        return executePreGenerationPipeline(initialContext).flatMapMany(context -> {
            Flux<StreamingResponsePart> sharedStream = generationStep.generateStructuredStream(
                    context.finalPrompt(),
                    context.rerankedDocuments(),
                    context.processedQueries() != null ? context.processedQueries().formationHistory() : List.of()
            ).share();

            // Собираем полный ответ в фоне для логирования и постобработки,
            // подписываясь на тот же "горячий" поток.
            sharedStream.collectList().subscribe(parts -> {
                String fullAnswer = parts.stream()
                        .filter(p -> p instanceof StreamingResponsePart.Content)
                        .map(p -> ((StreamingResponsePart.Content) p).text())
                        .collect(Collectors.joining());

                String finalPrompt = parts.stream()
                        .filter(p -> p instanceof StreamingResponsePart.Sources)
                        .map(p -> ((StreamingResponsePart.Sources) p).finalPrompt())
                        .findFirst()
                        .orElse(context.finalPrompt().getContents());

                List<SourceCitation> citations = parts.stream()
                        .filter(p -> p instanceof StreamingResponsePart.Sources)
                        .flatMap(p -> ((StreamingResponsePart.Sources) p).sources().stream())
                        .toList();

                RagAnswer answerForPostProcessing = new RagAnswer(fullAnswer, citations, context.processedQueries() != null ? context.processedQueries().formationHistory() : List.of(), finalPrompt);

                auditLoggingService.logInteraction(
                        requestId, taskId, sessionId, query, citations,
                        finalPrompt, fullAnswer, answerForPostProcessing.queryFormationHistory()
                ).subscribe();

                var processingContext = new RagProcessingContext(requestId, query, context.rerankedDocuments(),
                        context.finalPrompt(), answerForPostProcessing, sessionId);
                postProcessingOrchestrator.process(processingContext);
            });

            return sharedStream; // Возвращаем "горячий" поток клиенту
        });
    }

    /**
     * Последовательно выполняет все шаги конвейера до этапа генерации.
     *
     * @param initialContext Начальный контекст запроса.
     * @return {@link Mono} с обогащенным контекстом, готовым для генерации.
     */
    private Mono<RagFlowContext> executePreGenerationPipeline(RagFlowContext initialContext) {
        // Используем reduce для последовательного применения каждого шага к контексту
        return Flux.fromIterable(preGenerationSteps)
                .reduce(Mono.just(initialContext), (contextMono, step) -> contextMono.flatMap(step::process))
                .flatMap(mono -> mono); // Разворачиваем Mono<Mono<Context>> в Mono<Context>
    }
}
