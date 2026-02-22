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

@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentIngestionService {

    private final DocumentJobRepository jobRepository;
    private final DocumentProcessingWorker documentProcessingWorker;
    private final ResourceGuardService resourceGuard;

    public Mono<UUID> scheduleDocumentIngestion(DocumentIngestionRequest request) {
        resourceGuard.checkResources("ingestion-" + request.sourceName());

        log.info("Получен запрос на индексацию документа: '{}', размер: {} символов",
                request.sourceName(), request.text().length());

        DocumentJob newJob = createJobEntity(request);

        return jobRepository.save(newJob)
                .flatMap(savedJob -> {
                    log.debug("Задача Job ID {} успешно сохранена. Инициализация воркера.", savedJob.getId());

                    triggerBackgroundProcessing(savedJob.getId());

                    return Mono.just(savedJob.getId());
                });
    }

    private void triggerBackgroundProcessing(UUID jobId) {
        documentProcessingWorker.processDocument(jobId)
                .subscribeOn(Schedulers.parallel())
                .subscribe(
                        null,
                        error -> log.error("Не удалось запустить воркер для Job ID {}: {}", jobId, error.getMessage(), error)
                );
    }

    private DocumentJob createJobEntity(DocumentIngestionRequest request) {
        Map<String, Object> finalMetadata = new HashMap<>();

        if (request.metadata() != null) {
            finalMetadata.putAll(request.metadata());
        }
        if (request.versionMetadata() != null) {
            finalMetadata.putAll(request.versionMetadata());
        }

        finalMetadata.put("isPublic", request.isPublic());
        if (request.allowedRoles() != null && !request.allowedRoles().isEmpty()) {
            finalMetadata.put("allowedRoles", request.allowedRoles());
        }

        // Сохраняем ID целевой коллекции в метаданных для последующей привязки
        if (request.targetCollectionId() != null) {
            finalMetadata.put("targetCollectionId", request.targetCollectionId().toString());
        }

        return DocumentJob.builder()
                .sourceName(request.sourceName())
                .textContent(request.text())
                .status(JobStatus.PENDING)
                .sourceType(DocumentJob.SourceType.MANUAL)
                .metadata(finalMetadata)
                .build();
    }
}
