package com.example.ragollama.ingestion.domain;

import com.example.ragollama.ingestion.api.dto.DocumentIngestionRequest;
import com.example.ragollama.ingestion.domain.model.DocumentJob;
import com.example.ragollama.ingestion.domain.model.JobStatus;
import com.example.ragollama.shared.resilience.ResourceGuardService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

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
     * Ставит задачу на индексацию документа в очередь.
     *
     * @param request DTO с контентом и метаданными документа.
     * @return Mono с уникальным идентификатором созданной задачи (Job ID).
     */
    @Transactional
    public Mono<UUID> scheduleDocumentIngestion(DocumentIngestionRequest request) {
        // 1. Проверка доступности ресурсов (защита от OOM при больших документах)
        resourceGuard.checkResources("ingestion-" + request.sourceName());

        log.info("Получен запрос на индексацию документа: '{}', размер: {} символов",
                request.sourceName(), request.text().length());

        // 2. Логика маппинга (вместо удаленного DocumentMapper)
        DocumentJob newJob = buildJobEntity(request);

        return jobRepository.save(newJob)
                .doOnSuccess(savedJob -> {
                    log.debug("Задача Job ID {} сохранена. Запуск фонового воркера.", savedJob.getId());
                    // Запуск воркера в фоновом режиме (fire-and-forget)
                    documentProcessingWorker.processDocument(savedJob.getId())
                            .subscribe(
                                    null,
                                    error -> log.error("Критическая ошибка воркера для Job {}: {}", savedJob.getId(), error.getMessage())
                            );
                })
                .map(DocumentJob::getId);
    }

    /**
     * Внутренний метод для сборки сущности из запроса.
     */
    private DocumentJob buildJobEntity(DocumentIngestionRequest request) {
        Map<String, Object> finalMetadata = new HashMap<>();
        Optional.ofNullable(request.metadata()).ifPresent(finalMetadata::putAll);
        Optional.ofNullable(request.versionMetadata()).ifPresent(finalMetadata::putAll);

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
