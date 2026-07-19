package com.svedentsov.qa.ingestion.domain;

import com.svedentsov.qa.ingestion.api.dto.DocumentIngestionRequest;
import com.svedentsov.qa.ingestion.domain.model.DocumentJob;
import com.svedentsov.qa.ingestion.domain.model.JobStatus;
import com.svedentsov.qa.shared.resilience.ResourceGuardService;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentIngestionService {

    private final DocumentJobRepository jobRepository;
    private final DocumentProcessingWorker documentProcessingWorker;
    private final ResourceGuardService resourceGuard;
    private final BackgroundTaskSupervisor backgroundTaskSupervisor;
    private final BackgroundAuthorizationService backgroundAuthorizationService;

    public Mono<UUID> scheduleDocumentIngestion(DocumentIngestionRequest request) {
        resourceGuard.checkResources("ingestion-" + request.sourceName());

        log.info("Получен запрос на индексацию документа: '{}', размер: {} символов",
                request.sourceName(), request.text().length());

        DocumentJob newJob = createJobEntity(request);

        return backgroundAuthorizationService.captureLease(
                        IamPermissionCatalog.PLATFORM_USE,
                        AuthorizationResourceScope.instance("document-ingestion"))
                .flatMap(authorizationSnapshot -> jobRepository.save(newJob)
                        .flatMap(savedJob -> {
                            log.debug("Задача Job ID {} успешно сохранена. Инициализация воркера.", savedJob.getId());

                            triggerBackgroundProcessing(savedJob.getId(), authorizationSnapshot);

                            return Mono.just(savedJob.getId());
                        }));
    }

    private void triggerBackgroundProcessing(
            UUID jobId,
            BackgroundAuthorizationLease authorizationSnapshot
    ) {
        backgroundTaskSupervisor.launch(
                "document-ingestion:" + jobId,
                backgroundAuthorizationService.authorizeStreamingSideEffect(
                                authorizationSnapshot,
                                () -> documentProcessingWorker.processDocument(jobId, authorizationSnapshot)
                                        .subscribeOn(Schedulers.parallel()))
                        .doOnError(error -> log.error(
                                "Не удалось запустить воркер для Job ID {}: {}",
                                jobId,
                                error.getMessage(),
                                error
                        ))
                        .then()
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

        return DocumentJob.builder()
                .sourceName(request.sourceName())
                .textContent(request.text())
                .status(JobStatus.PENDING)
                .sourceType(DocumentJob.SourceType.MANUAL)
                .metadata(finalMetadata)
                .build();
    }
}
