package com.example.ragollama.ingestion.domain;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.indexing.IndexingPipelineService;
import com.example.ragollama.indexing.IndexingRequest;
import com.example.ragollama.ingestion.domain.model.DocumentJob;
import com.example.ragollama.optimization.DocumentEnhancerAgent;
import com.example.ragollama.optimization.model.EnhancedMetadata;
import com.example.ragollama.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.util.context.Context;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;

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

    private static final String MDC_REQUEST_ID_KEY = "requestId";

    // Ограничиваем количество одновременных обработок документов до 3
    // Это защищает Ollama и БД от перегрузки.
    private final Semaphore processingSemaphore = new Semaphore(3);

    /**
     * Асинхронно обрабатывает и индексирует один документ с контролем конкурентности.
     *
     * @param jobId ID задачи для обработки.
     * @return {@link Mono<Void>}, завершающийся после выполнения всех операций.
     */
    public Mono<Void> processDocument(UUID jobId) {
        return Mono.defer(() -> {
            try {
                // Пытаемся захватить семафор. Если нет мест, поток заблокируется (в рамках boundedElastic это допустимо)
                // Для production-high-load лучше использовать реактивный RateLimiter, но для гибридного RAG семафор надежнее.
                processingSemaphore.acquire();
                log.debug("Семафор захвачен для Job {}. Активных задач: {}", jobId, 3 - processingSemaphore.availablePermits());

                return executeProcessing(jobId)
                        .doFinally(signal -> {
                            processingSemaphore.release();
                            log.debug("Семафор освобожден Job {}.", jobId);
                        });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Mono.error(e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    private Mono<Void> executeProcessing(UUID jobId) {
        String requestId = "ingest-" + jobId.toString().substring(0, 8);
        log.info("Начата обработка документа. Job ID: {}", jobId);
        // Шаг 1: Загрузка данных (атомарное чтение)
        return jobRepository.findById(jobId)
                .switchIfEmpty(Mono.error(new ProcessingException("Задача с ID " + jobId + " не найдена.")))
                .flatMap(job -> processJobLogic(job)
                        // Шаг 3: Атомарное обновление статуса (успех)
                        .then(updateJobStatus(jobId, null))
                        .doOnSuccess(v -> log.info("Обработка документа завершена успешно. Job ID: {}", jobId))
                )
                // Шаг 4: Атомарное обновление статуса (ошибка)
                .onErrorResume(e -> {
                    log.error("Критическая ошибка при обработке документа. Job ID: {}", jobId, e);
                    return updateJobStatus(jobId, e.getMessage());
                })
                // Пробрасываем контекст для логгера (micrometer-tracing)
                .contextWrite(Context.of(MDC_REQUEST_ID_KEY, requestId));
    }

    /**
     * Основная бизнес-логика: вызов AI и индексация.
     * Выполняется БЕЗ транзакции БД.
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

    /**
     * Изолированный транзакционный метод для обновления статуса.
     * Выполняется быстро, удерживая соединение минимальное время.
     */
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
