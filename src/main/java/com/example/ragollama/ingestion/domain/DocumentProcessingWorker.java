package com.example.ragollama.ingestion.domain;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.indexing.IndexingPipelineService;
import com.example.ragollama.indexing.IndexingRequest;
import com.example.ragollama.ingestion.domain.model.DocumentJob;
import com.example.ragollama.optimization.DocumentEnhancerAgent;
import com.example.ragollama.optimization.model.EnhancedMetadata;
import com.example.ragollama.shared.exception.ProcessingException;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.reactor.bulkhead.operator.BulkheadOperator;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.util.context.Context;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Асинхронный воркер для обработки и индексации документов.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentProcessingWorker {

    private final DocumentJobRepository jobRepository;
    private final IndexingPipelineService indexingPipelineService;
    private final DocumentEnhancerAgent enhancerAgent;
    private final BulkheadRegistry bulkheadRegistry;

    private static final String MDC_REQUEST_ID_KEY = "requestId";
    private static final String BULKHEAD_NAME = "documentIngestion";
    private static final int MAX_CONCURRENT_JOBS = 3;
    private static final int MAX_WAIT_DURATION_MILLIS = 5000;

    private Bulkhead bulkhead;

    /**
     * Инициализация конфигурации Bulkhead программно, если она не задана в application.yml.
     */
    @PostConstruct
    public void init() {
        BulkheadConfig config = BulkheadConfig.custom()
                .maxConcurrentCalls(MAX_CONCURRENT_JOBS)
                .maxWaitDuration(Duration.ofMillis(MAX_WAIT_DURATION_MILLIS))
                .build();
        this.bulkhead = bulkheadRegistry.bulkhead(BULKHEAD_NAME, config);
        this.bulkhead.getEventPublisher()
                .onCallRejected(event -> log.warn("Ingestion job rejected by bulkhead: {}", event));
    }

    /**
     * Асинхронно обрабатывает и индексирует один документ с контролем конкурентности.
     *
     * @param jobId ID задачи для обработки.
     * @return {@link Mono}, завершающийся после выполнения всех операций.
     */
    public Mono<Void> processDocument(UUID jobId) {
        // Оборачиваем весь процесс в Bulkhead
        return Mono.defer(() -> executeProcessing(jobId))
                .transformDeferred(BulkheadOperator.of(bulkhead))
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> {
                    // Если Bulkhead полон или таймаут истек
                    log.error("Не удалось запустить обработку документа {} (Bulkhead rejection/timeout): {}", jobId, e.getMessage());
                    return Mono.empty();
                });
    }

    private Mono<Void> executeProcessing(UUID jobId) {
        String requestId = "ingest-" + jobId.toString().substring(0, 8);
        log.info("Начата обработка документа. Job ID: {}", jobId);

        // Шаг 1: Загрузка данных
        return jobRepository.findById(jobId)
                .switchIfEmpty(Mono.error(new ProcessingException("Задача с ID " + jobId + " не найдена.")))
                .flatMap(job -> processJobLogic(job)
                        // Шаг 3: Обновление статуса (успех)
                        .then(updateJobStatus(jobId, null))
                        .doOnSuccess(v -> log.info("Обработка документа завершена успешно. Job ID: {}", jobId))
                )
                // Шаг 4: Обновление статуса (ошибка)
                .onErrorResume(e -> {
                    log.error("Критическая ошибка при обработке документа. Job ID: {}", jobId, e);
                    return updateJobStatus(jobId, e.getMessage());
                })
                // Пробрасываем контекст для логгера
                .contextWrite(Context.of(MDC_REQUEST_ID_KEY, requestId));
    }

    /**
     * Основная бизнес-логика: вызов AI и индексация.
     */
    private Mono<Void> processJobLogic(DocumentJob job) {
        log.debug("Запуск AI-агента для обогащения метаданных...");

        return enhancerAgent.execute(new AgentContext(Map.of("document_text", job.getTextContent())))
                .map(this::extractEnhancedMetadata)
                .flatMap(enhancedMetadata -> {
                    Map<String, Object> finalMetadata = new HashMap<>(job.getMetadata());
                    finalMetadata.put("summary", enhancedMetadata.summary());
                    finalMetadata.put("keywords", enhancedMetadata.keywords());

                    IndexingRequest indexingRequest = new IndexingRequest(
                            job.getId().toString(),
                            job.getSourceName(),
                            job.getTextContent(),
                            finalMetadata
                    );
                    log.debug("Запуск конвейера индексации...");
                    return indexingPipelineService.process(indexingRequest);
                });
    }

    private Mono<Void> updateJobStatus(UUID jobId, String errorMessage) {
        return jobRepository.findById(jobId)
                .flatMap(job -> {
                    if (errorMessage == null) {
                        job.markAsCompleted();
                    } else {
                        job.markAsFailed(errorMessage);
                    }
                    return jobRepository.save(job);
                })
                .then();
    }

    private EnhancedMetadata extractEnhancedMetadata(AgentResult result) {
        if (result.details().get("enhancedMetadata") instanceof EnhancedMetadata meta) {
            return meta;
        }
        throw new ProcessingException("Некорректный ответ от агента DocumentEnhancer.");
    }
}
