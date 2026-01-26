package com.example.ragollama.ingestion.domain;

import com.example.ragollama.ingestion.api.dto.DocumentIngestionRequest;
import com.example.ragollama.ingestion.domain.model.DocumentJob;
import com.example.ragollama.ingestion.domain.model.JobStatus;
import com.example.ragollama.shared.resilience.ResourceGuardService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Сервис для управления жизненным циклом документов.
 * <p>
 * Отвечает за прием документов на индексацию, проверку ресурсов и запуск
 * асинхронных воркеров обработки. Логика маппинга интегрирована в сервис
 * для минимизации количества вспомогательных классов.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentIngestionService {

    private final DocumentJobRepository jobRepository;
    private final DocumentProcessingWorker documentProcessingWorker;
    private final ResourceGuardService resourceGuard;

    /**
     * Принимает запрос на индексацию, сохраняет задачу и инициирует фоновую обработку.
     * <p>
     * <b>Важно:</b> Метод не использует {@code @Transactional}, так как операция сохранения
     * одиночной сущности атомарна. Это критически важно для предотвращения состояния гонки,
     * когда асинхронный воркер пытается прочитать запись, которая еще не закоммичена.
     *
     * @param request DTO с контентом и метаданными документа.
     * @return Mono с уникальным идентификатором созданной задачи (Job ID).
     */
    public Mono<UUID> scheduleDocumentIngestion(DocumentIngestionRequest request) {
        // 1. Fail-fast: Проверка доступности системных ресурсов
        resourceGuard.checkResources("ingestion-" + request.sourceName());

        log.info("Получен запрос на индексацию документа: '{}', размер: {} символов",
                request.sourceName(), request.text().length());

        DocumentJob newJob = createJobEntity(request);

        // 2. Сохраняем задачу. После успешного завершения save() данные гарантированно в БД.
        return jobRepository.save(newJob)
                .flatMap(savedJob -> {
                    log.debug("Задача Job ID {} успешно сохранена. Инициализация воркера.", savedJob.getId());

                    // 3. Запускаем воркер в режиме "Fire-and-Forget", но с обработкой ошибок запуска.
                    // subscribeOn(Schedulers.parallel()) гарантирует, что запуск не заблокирует текущий поток.
                    triggerBackgroundProcessing(savedJob.getId());

                    return Mono.just(savedJob.getId());
                });
    }

    /**
     * Запускает фоновую обработку задачи.
     * Ошибки внутри воркера логируются им самим, здесь мы ловим только ошибки инициализации.
     */
    private void triggerBackgroundProcessing(UUID jobId) {
        documentProcessingWorker.processDocument(jobId)
                .subscribeOn(Schedulers.parallel())
                .subscribe(
                        null, // Успешное завершение обрабатывается внутри воркера (обновление статуса)
                        error -> log.error("Не удалось запустить воркер для Job ID {}: {}", jobId, error.getMessage(), error)
                );
    }

    /**
     * Создает сущность задачи из запроса, применяя бизнес-правила для метаданных.
     */
    private DocumentJob createJobEntity(DocumentIngestionRequest request) {
        Map<String, Object> finalMetadata = new HashMap<>();

        // Объединяем метаданные из разных источников, избегая NullPointerException
        if (request.metadata() != null) {
            finalMetadata.putAll(request.metadata());
        }
        if (request.versionMetadata() != null) {
            finalMetadata.putAll(request.versionMetadata());
        }

        // Явно устанавливаем флаги безопасности
        finalMetadata.put("isPublic", request.isPublic());
        if (request.allowedRoles() != null && !request.allowedRoles().isEmpty()) {
            finalMetadata.put("allowedRoles", request.allowedRoles());
        }

        return DocumentJob.builder()
                .sourceName(request.sourceName())
                .textContent(request.text())
                .status(JobStatus.PENDING)
                .metadata(finalMetadata)
                .build();
    }
}
