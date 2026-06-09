package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.domain.AgentTemplate;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactDecompositionBatch;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactDecompositionBatchRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactBatchStageTimingDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactBatchTemplateTimingDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactDecompositionBatchDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactDecompositionBatchRunDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewRequest;
import com.svedentsov.qa.knowledge.artifact.dto.StartArtifactDecompositionBatchRequest;
import com.svedentsov.qa.knowledge.artifact.repository.AgentTemplateRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactDecompositionBatchRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactDecompositionBatchRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunEventRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionPreviewRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionPreviewResponse;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeDecompositionPreviewService;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ArtifactDecompositionBatchService {

    private static final String BATCH_MODE = "ARTIFACT_DECOMPOSITION";
    private static final String OPTION_PIPELINE_STAGE = "pipelineStage";
    private static final String OPTION_PIPELINE_STAGES = "pipelineStages";
    private static final String OPTION_SOURCE_INVENTORY = "sourceInventory";
    private static final String OPTION_SOURCE_INVENTORY_ID = "sourceInventoryId";
    private static final String STAGE_SOURCE_PREPARE = "SOURCE_PREPARE";
    private static final String STAGE_ARTIFACT_QUEUE = "ARTIFACT_QUEUE";
    private static final String STAGE_ARTIFACT_EXECUTION = "ARTIFACT_EXECUTION";
    private static final String STAGE_FINALIZE = "FINALIZE";
    private static final String STAGE_CANCELLED = "CANCELLED";
    private static final List<String> PIPELINE_STAGES = List.of(
            STAGE_SOURCE_PREPARE,
            STAGE_ARTIFACT_QUEUE,
            STAGE_ARTIFACT_EXECUTION,
            STAGE_FINALIZE
    );
    private static final List<String> DEFAULT_TEMPLATE_KEYS = List.of(
            "table-description-page",
            "table-of-contents-page",
            "section-boundaries-page",
            "requirements-page",
            "processes-page",
            "integration-flows-page",
            "events-page",
            "api-page",
            "configurations-page",
            "data-contracts-page",
            "test-data-page",
            "rule-classification-page",
            "domain-entities-page",
            "dependencies-page",
            "citation-audit-page",
            "deduplication-page",
            "overlaps-page",
            "consistency-audit-page",
            "open-questions-page",
            "testability-page",
            "generation-context-page",
            "titles-page",
            "language-domain-page",
            "version-diff-page",
            "regression-impact-page",
            "review-assistant-page",
            "risk-priority-page",
            "coverage-page"
    );
    private static final Set<String> FINAL_RUN_STATUSES = Set.of(
            ArtifactRun.STATUS_PREVIEW_READY,
            ArtifactRun.STATUS_NEEDS_REVIEW,
            ArtifactRun.STATUS_APPROVED,
            ArtifactRun.STATUS_PUBLISHED,
            ArtifactRun.STATUS_FAILED,
            ArtifactRun.STATUS_CANCELLED
    );
    private static final Set<String> FINAL_BATCH_STATUSES = Set.of(
            ArtifactDecompositionBatch.STATUS_COMPLETED,
            ArtifactDecompositionBatch.STATUS_NEEDS_REVIEW,
            ArtifactDecompositionBatch.STATUS_COMPLETED_WITH_ERRORS,
            ArtifactDecompositionBatch.STATUS_CANCELLED
    );
    private static final Set<String> ACTIVE_RUN_STATUSES = Set.of(
            ArtifactRun.STATUS_QUEUED,
            ArtifactRun.STATUS_RUNNING
    );
    private static final Set<String> RESUMABLE_RUN_STATUSES = Set.of(
            ArtifactRun.STATUS_FAILED,
            ArtifactRun.STATUS_CANCELLED
    );

    private final AgentTemplateRepository templateRepository;
    private final ArtifactRunRepository runRepository;
    private final ArtifactDecompositionBatchRepository batchRepository;
    private final ArtifactDecompositionBatchRunRepository batchRunRepository;
    private final ArtifactRunEventRepository runEventRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final SecurityContextAccessor securityContextAccessor;
    private final ArtifactJsonMapper jsonMapper;
    private final ArtifactDtoMapper dtoMapper;
    private final ArtifactRunOrchestratorService orchestratorService;
    private final KnowledgeDecompositionPreviewService decompositionPreviewService;
    private final ArtifactSourceInventoryService sourceInventoryService;

    @Value("${app.artifact-agent.worker.stale-run-timeout-ms:600000}")
    private long staleRunTimeoutMs;

    @Transactional
    public Mono<ArtifactDecompositionBatchDto> startBatch(StartArtifactDecompositionBatchRequest request) {
        UUID sourcePageId = sourcePageId(request);
        return Mono.zip(
                        securityContextAccessor.getCurrentUsername(),
                        knowledgePageRepository.findById(sourcePageId)
                                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Knowledge page not found: " + sourcePageId))),
                        loadTemplates(request == null ? null : request.templateIds())
                )
                .flatMap(tuple -> {
                    String actor = tuple.getT1();
                    KnowledgePage page = tuple.getT2();
                    List<AgentTemplate> templates = tuple.getT3();
                    Map<String, Object> initialOptions = requestOptions(request == null ? null : request.options());
                    String idempotencyKey = batchIdempotencyKey(page, templates, initialOptions);
                    OffsetDateTime startedAt = OffsetDateTime.now();
                    ArtifactDecompositionBatch batch = ArtifactDecompositionBatch.builder()
                            .sourcePageId(page.getId())
                            .sourcePageTitle(defaultString(page.getTitle()))
                            .sourceContentHash(page.getSourceContentHash())
                            .idempotencyKey(idempotencyKey)
                            .status(ArtifactDecompositionBatch.STATUS_QUEUED)
                            .totalRuns(templates.size())
                            .runIdsJson(jsonMapper.toJson(List.of()))
                            .optionsJson(jsonMapper.toJson(initialOptions))
                            .requestedBy(actor)
                            .startedAt(startedAt)
                            .build();

                    return batchRepository.findFirstByIdempotencyKeyOrderByCreatedAtDesc(idempotencyKey)
                            .flatMap(existing -> getBatch(existing.getId()))
                            .switchIfEmpty(Mono.defer(() -> batchRepository.save(batch)
                            .flatMap(savedBatch -> {
                                UUID batchId = savedBatch.getId();
                                if (batchId == null) {
                                    return Mono.error(new IllegalStateException("Artifact decomposition batch id was not generated."));
                                }
                                Map<String, Object> batchOptions = batchOptions(
                                        request == null ? null : request.options(),
                                        batchId,
                                        startedAt
                                );
                                savedBatch.setOptionsJson(jsonMapper.toJson(batchOptions));
                                return Flux.fromIterable(indexedTemplates(templates))
                                        .concatMap(item -> batchRunRepository.save(baseBatchRun(
                                                savedBatch.getId(),
                                                item.template(),
                                                item.ordinal())))
                                        .collectList()
                                        .flatMap(items -> {
                                            applyCountsFromItems(savedBatch, items);
                                            savedBatch.setRunIdsJson(jsonMapper.toJson(items.stream()
                                                    .map(ArtifactDecompositionBatchRun::getRunId)
                                                    .filter(Objects::nonNull)
                                                    .map(UUID::toString)
                                                    .toList()));
                                            return batchRepository.save(savedBatch)
                                                    .map(saved -> toDto(saved, items, List.of()));
                                        });
                            })));
                });
    }

    public Mono<ArtifactDecompositionBatchDto> getBatch(UUID batchId) {
        return batchRepository.findById(batchId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Artifact decomposition batch not found: " + batchId)))
                .flatMap(batch -> batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId)
                        .collectList()
                        .flatMap(items -> items.isEmpty()
                                ? getLegacyBatch(batch)
                                : refreshBatchFromItems(batch, items)));
    }

    @Transactional
    public Mono<Void> refreshBatchesForRun(UUID runId) {
        if (runId == null) {
            return Mono.empty();
        }
        return runRepository.findById(runId)
                .flatMapMany(run -> batchRunRepository.findByRunId(runId)
                        .concatMap(item -> saveItemFromRun(item, run)))
                .collectList()
                .flatMap(items -> {
                    List<UUID> batchIds = items.stream()
                            .map(ArtifactDecompositionBatchRun::getBatchId)
                            .filter(Objects::nonNull)
                            .distinct()
                            .toList();
                    return Flux.fromIterable(batchIds)
                            .concatMap(batchId -> batchRepository.findById(batchId)
                                    .flatMap(batch -> batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId)
                                            .collectList()
                                            .flatMap(batchItems -> saveBatchFromItems(batch, batchItems))))
                            .then();
                });
    }

    public Flux<ArtifactDecompositionBatchDto> listBatches(UUID sourcePageId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit <= 0 ? 10 : limit, 50));
        Flux<ArtifactDecompositionBatch> source = sourcePageId == null
                ? batchRepository.findRecent(safeLimit)
                : batchRepository.findRecentBySourcePageId(sourcePageId, safeLimit);
        return source.concatMap(batch -> getBatch(batch.getId()).onErrorResume(error -> Mono.empty()));
    }

    public Mono<Long> dispatchQueuedBatchStages(int limit) {
        int safeLimit = Math.max(1, Math.min(limit <= 0 ? 1 : limit, 20));
        return batchRepository.findQueuedForStageDispatch(safeLimit)
                .concatMap(this::dispatchQueuedBatchStage)
                .count();
    }

    @Transactional
    public Mono<ArtifactDecompositionBatchDto> cancelBatch(UUID batchId) {
        return loadBatchWithItems(batchId)
                .flatMap(context -> Flux.fromIterable(context.items())
                        .concatMap(this::cancelBatchItem)
                        .collectList()
                        .flatMap(items -> saveBatchFromItems(context.batch(), items))
                        .then(getBatch(batchId)));
    }

    @Transactional
    public Mono<ArtifactDecompositionBatchDto> resumeBatch(UUID batchId) {
        return resumeBatchItems(batchId, RESUMABLE_RUN_STATUSES);
    }

    @Transactional
    public Mono<ArtifactDecompositionBatchDto> retryFailedBatch(UUID batchId) {
        return resumeBatchItems(batchId, Set.of(ArtifactRun.STATUS_FAILED));
    }

    private Mono<List<AgentTemplate>> loadTemplates(List<UUID> templateIds) {
        List<UUID> requestedIds = templateIds == null
                ? List.of()
                : templateIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Mono<List<AgentTemplate>> source = requestedIds.isEmpty()
                ? templateRepository.findEnabledByKeys(DEFAULT_TEMPLATE_KEYS.toArray(String[]::new))
                .collectList()
                .map(this::orderDefaultTemplates)
                : templateRepository.findAllById(requestedIds)
                .filter(template -> Boolean.TRUE.equals(template.getEnabled()))
                .collectList()
                .map(templates -> orderTemplatesByIds(requestedIds, templates));
        return source
                .filter(templates -> !templates.isEmpty())
                .switchIfEmpty(Mono.error(new IllegalArgumentException("No enabled artifact decomposition templates found.")));
    }

    private Mono<BatchContext> loadBatchWithItems(UUID batchId) {
        return batchRepository.findById(batchId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Artifact decomposition batch not found: " + batchId)))
                .flatMap(batch -> batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId)
                        .collectList()
                        .filter(items -> !items.isEmpty())
                        .switchIfEmpty(Mono.error(new IllegalStateException(
                                "Artifact decomposition batch does not have materialized run items: " + batchId)))
                        .map(items -> new BatchContext(batch, items)));
    }

    private Mono<ArtifactDecompositionBatchRun> cancelBatchItem(ArtifactDecompositionBatchRun item) {
        if (item.getRunId() == null) {
            if (FINAL_RUN_STATUSES.contains(defaultString(item.getStatus()))) {
                return Mono.just(item);
            }
            item.setStatus(ArtifactRun.STATUS_CANCELLED);
            item.setErrorMessage("Отменено пользователем в рамках батча.");
            return batchRunRepository.save(item);
        }
        return runRepository.findById(item.getRunId())
                .flatMap(run -> {
                    String status = defaultString(run.getStatus(), ArtifactRun.STATUS_QUEUED);
                    if (!ACTIVE_RUN_STATUSES.contains(status)) {
                        return saveItemFromRun(item, run);
                    }
                    run.setStatus(ArtifactRun.STATUS_CANCELLED);
                    run.setCompletedAt(OffsetDateTime.now());
                    run.setErrorMessage("Отменено пользователем в рамках батча.");
                    return runRepository.save(run)
                            .flatMap(savedRun -> saveRunEvent(savedRun.getId(), "BATCH_CANCELLED",
                                    ArtifactRunEvent.STATUS_COMPLETED,
                                    "Запуск отменен в рамках батча артефактной декомпозиции.",
                                    Map.of("batchId", item.getBatchId().toString()))
                                    .then(saveItemFromRun(item, savedRun)));
                })
                .switchIfEmpty(Mono.defer(() -> {
                    item.setStatus(ArtifactRun.STATUS_FAILED);
                    item.setErrorMessage("Artifact run not found: " + item.getRunId());
                    return batchRunRepository.save(item);
                }));
    }

    private Mono<ArtifactDecompositionBatchDto> resumeBatchItems(UUID batchId, Set<String> targetStatuses) {
        return loadBatchWithItems(batchId)
                .flatMap(context -> knowledgePageRepository.findById(context.batch().getSourcePageId())
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                                "Knowledge page not found: " + context.batch().getSourcePageId())))
                        .flatMap(page -> Flux.fromIterable(context.items())
                                .concatMap(item -> resumeBatchItem(context.batch(), page, item, targetStatuses))
                                .collectList()
                                .flatMap(items -> saveBatchFromItems(context.batch(), items))
                                .then(getBatch(batchId))));
    }

    private Mono<ArtifactDecompositionBatchRun> resumeBatchItem(
            ArtifactDecompositionBatch batch,
            KnowledgePage page,
            ArtifactDecompositionBatchRun item,
            Set<String> targetStatuses) {

        String itemStatus = defaultString(item.getStatus(), ArtifactRun.STATUS_QUEUED);
        if (item.getRunId() == null) {
            if (!targetStatuses.contains(itemStatus)) {
                return Mono.just(item);
            }
            return enqueueReplacementBatchRun(batch, page, item);
        }
        return runRepository.findById(item.getRunId())
                .flatMap(run -> {
                    String runStatus = defaultString(run.getStatus(), itemStatus);
                    if (!targetStatuses.contains(runStatus) && !targetStatuses.contains(itemStatus)) {
                        return saveItemFromRun(item, run);
                    }
                    if (!RESUMABLE_RUN_STATUSES.contains(runStatus)) {
                        return saveItemFromRun(item, run);
                    }
                    return orchestratorService.resume(run.getId())
                            .flatMap(resumed -> saveRunEvent(run.getId(), "BATCH_RESUME_REQUESTED",
                                    ArtifactRunEvent.STATUS_COMPLETED,
                                    "Запуск возвращен в очередь из батча артефактной декомпозиции.",
                                    Map.of("batchId", item.getBatchId().toString()))
                                    .then(saveItemFromRunDto(item, resumed)));
                })
                .switchIfEmpty(Mono.defer(() -> enqueueReplacementBatchRun(batch, page, item)));
    }

    private Mono<ArtifactDecompositionBatchRun> enqueueReplacementBatchRun(
            ArtifactDecompositionBatch batch,
            KnowledgePage page,
            ArtifactDecompositionBatchRun item) {

        OffsetDateTime startedAt = batch.getStartedAt() == null ? OffsetDateTime.now() : batch.getStartedAt();
        Map<String, Object> options = batchOptions(jsonMapper.toMap(batch.getOptionsJson()), batch.getId(), startedAt);
        applySharedDecompositionRun(options, batch.getDecompositionRunId());
        return loadTemplateForItem(item)
                .flatMap(template -> enqueuePreviewAsBatchActor(batch, page.getId(), template, options, startedAt)
                        .flatMap(run -> {
                            item.setTemplateId(template.getId());
                            item.setTemplateKey(template.getKey());
                            item.setTemplateName(template.getName());
                            item.setArtifactType(template.getArtifactType());
                            return saveItemFromRunDto(item, run);
                        })
                        .onErrorResume(error -> {
                            item.setStatus(ArtifactRun.STATUS_FAILED);
                            item.setErrorMessage(shortErrorMessage(error));
                            return batchRunRepository.save(item);
                        }));
    }

    private Mono<AgentTemplate> loadTemplateForItem(ArtifactDecompositionBatchRun item) {
        Mono<AgentTemplate> source = item.getTemplateId() != null
                ? templateRepository.findById(item.getTemplateId())
                : Mono.empty();
        if (hasText(item.getTemplateKey())) {
            source = source.switchIfEmpty(templateRepository.findGlobalByKey(item.getTemplateKey()));
        }
        return source
                .filter(template -> Boolean.TRUE.equals(template.getEnabled()))
                .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                        "Enabled artifact template not found for batch item: " + item.getId())));
    }

    private Mono<ArtifactDecompositionBatchRun> saveItemFromRun(ArtifactDecompositionBatchRun item, ArtifactRun run) {
        item.setRunId(run.getId());
        item.setStatus(defaultString(run.getStatus(), ArtifactRun.STATUS_QUEUED));
        item.setErrorMessage(run.getErrorMessage());
        return batchRunRepository.save(item);
    }

    private Mono<ArtifactDecompositionBatchRun> saveItemFromRunDto(
            ArtifactDecompositionBatchRun item,
            ArtifactRunDto run) {

        item.setRunId(run.id());
        item.setStatus(defaultString(run.status(), ArtifactRun.STATUS_QUEUED));
        item.setErrorMessage(run.errorMessage());
        return batchRunRepository.save(item);
    }

    private Mono<ArtifactDecompositionBatch> saveBatchFromItems(
            ArtifactDecompositionBatch batch,
            List<ArtifactDecompositionBatchRun> items) {

        applyCountsFromItems(batch, items);
        batch.setRunIdsJson(jsonMapper.toJson(items.stream()
                .map(ArtifactDecompositionBatchRun::getRunId)
                .filter(Objects::nonNull)
                .map(UUID::toString)
                .toList()));
        Map<String, Object> options = withPipelineStage(
                jsonMapper.toMap(batch.getOptionsJson()),
                pipelineStage(batch, items, List.of()));
        applySharedDecompositionRun(options, batch.getDecompositionRunId());
        batch.setOptionsJson(jsonMapper.toJson(options));
        return batchRepository.save(batch);
    }

    private Mono<ArtifactRunEvent> saveRunEvent(
            UUID runId,
            String stage,
            String status,
            String message,
            Map<String, Object> payload) {

        return runEventRepository.save(ArtifactRunEvent.builder()
                .runId(runId)
                .stage(stage)
                .status(status)
                .message(message)
                .payloadJson(jsonMapper.toJson(payload == null ? Map.of() : payload))
                .build());
    }

    private Mono<BatchRunResult> enqueueBatchRun(
            ArtifactDecompositionBatch batch,
            KnowledgePage page,
            AgentTemplate template,
            int ordinal,
            Map<String, Object> batchOptions,
            OffsetDateTime startedAt) {

        ArtifactDecompositionBatchRun item = baseBatchRun(batch.getId(), template, ordinal);
        return enqueuePreviewAsBatchActor(batch, page.getId(), template, batchOptions, startedAt)
                .flatMap(run -> {
                    item.setRunId(run.id());
                    item.setStatus(defaultString(run.status(), ArtifactRun.STATUS_QUEUED));
                    item.setErrorMessage(run.errorMessage());
                    return batchRunRepository.save(item).map(saved -> new BatchRunResult(saved, run));
                })
                .onErrorResume(error -> {
                    item.setStatus(ArtifactRun.STATUS_FAILED);
                    item.setErrorMessage(shortErrorMessage(error));
                    return batchRunRepository.save(item).map(saved -> new BatchRunResult(saved, null));
                });
    }

    private Mono<ArtifactDecompositionBatch> dispatchQueuedBatchStage(ArtifactDecompositionBatch batch) {
        if (batch == null || batch.getId() == null) {
            return Mono.empty();
        }
        return batchRunRepository.findByBatchIdOrderByOrdinalAsc(batch.getId())
                .collectList()
                .flatMap(items -> {
                    List<ArtifactDecompositionBatchRun> pendingItems = items.stream()
                            .filter(item -> item.getRunId() == null)
                            .filter(item -> ArtifactRun.STATUS_QUEUED.equals(defaultString(item.getStatus(), ArtifactRun.STATUS_QUEUED)))
                            .toList();
                    if (pendingItems.isEmpty()) {
                        return saveBatchFromItems(batch, items);
                    }
                    OffsetDateTime startedAt = batch.getStartedAt() == null ? OffsetDateTime.now() : batch.getStartedAt();
                    return knowledgePageRepository.findById(batch.getSourcePageId())
                            .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                                    "Knowledge page not found: " + batch.getSourcePageId())))
                            .flatMap(page -> prepareBatchSource(batch, page, startedAt)
                                    .flatMap(preparedBatch -> queuePendingBatchItems(
                                            preparedBatch,
                                            page,
                                            pendingItems,
                                            startedAt)))
                            .onErrorResume(error -> failPendingBatchItems(batch, items, pendingItems, error));
                });
    }

    private Mono<ArtifactDecompositionBatch> prepareBatchSource(
            ArtifactDecompositionBatch batch,
            KnowledgePage page,
            OffsetDateTime startedAt) {

        Map<String, Object> sourceOptions = withSourceInventory(
                page,
                withPipelineStage(
                        batchOptions(jsonMapper.toMap(batch.getOptionsJson()), batch.getId(), startedAt),
                        STAGE_SOURCE_PREPARE));
        UUID sharedRunId = sharedDecompositionRunId(batch, sourceOptions);
        if (sharedRunId != null) {
            batch.setDecompositionRunId(sharedRunId);
            Map<String, Object> queueOptions = withPipelineStage(sourceOptions, STAGE_ARTIFACT_QUEUE);
            applySharedDecompositionRun(queueOptions, sharedRunId);
            batch.setOptionsJson(jsonMapper.toJson(queueOptions));
            batch.setStatus(ArtifactDecompositionBatch.STATUS_RUNNING);
            return batchRepository.save(batch);
        }

        batch.setOptionsJson(jsonMapper.toJson(sourceOptions));
        batch.setStatus(ArtifactDecompositionBatch.STATUS_RUNNING);
        return batchRepository.save(batch)
                .then(securityContextAccessor.runAs(
                        batch.getRequestedBy(),
                        decompositionPreviewService.previewPage(
                                page.getId(),
                                decompositionPreviewRequest(page, sourceOptions))))
                .flatMap(preview -> savePreparedBatchSource(batch, sourceOptions, preview))
                .onErrorResume(error -> savePreparedBatchSourceFallback(batch, sourceOptions, error));
    }

    private Mono<ArtifactDecompositionBatch> savePreparedBatchSource(
            ArtifactDecompositionBatch batch,
            Map<String, Object> sourceOptions,
            KnowledgeDecompositionPreviewResponse preview) {

        UUID decompositionRunId = preview == null || preview.run() == null ? null : preview.run().id();
        if (decompositionRunId == null) {
            return Mono.error(new IllegalStateException("Source preparation did not return decomposition run id."));
        }
        Map<String, Object> queueOptions = withPipelineStage(sourceOptions, STAGE_ARTIFACT_QUEUE);
        applySharedDecompositionRun(queueOptions, decompositionRunId);
        batch.setDecompositionRunId(decompositionRunId);
        batch.setOptionsJson(jsonMapper.toJson(queueOptions));
        batch.setStatus(ArtifactDecompositionBatch.STATUS_RUNNING);
        return batchRepository.save(batch);
    }

    private Mono<ArtifactDecompositionBatch> savePreparedBatchSourceFallback(
            ArtifactDecompositionBatch batch,
            Map<String, Object> sourceOptions,
            Throwable error) {

        Map<String, Object> queueOptions = withPipelineStage(sourceOptions, STAGE_ARTIFACT_QUEUE);
        queueOptions.put("sourcePrepFallback", true);
        queueOptions.put("sourcePrepFallbackReason", shortErrorMessage(error));
        queueOptions.put("forceDecomposition", false);
        queueOptions.put("useDecomposition", false);
        queueOptions.put("skipDecomposition", true);
        List<String> warnings = new ArrayList<>();
        Object rawWarnings = queueOptions.get("sourceInventoryWarnings");
        if (rawWarnings instanceof List<?> list) {
            list.stream()
                    .filter(Objects::nonNull)
                    .map(String::valueOf)
                    .filter(this::hasText)
                    .forEach(warnings::add);
        }
        warnings.add("DECOMPOSITION_PREVIEW_FALLBACK:" + shortErrorMessage(error));
        queueOptions.put("sourcePrepWarnings", warnings.stream().distinct().toList());
        batch.setDecompositionRunId(null);
        batch.setOptionsJson(jsonMapper.toJson(queueOptions));
        batch.setStatus(ArtifactDecompositionBatch.STATUS_RUNNING);
        return batchRepository.save(batch);
    }

    private Mono<ArtifactDecompositionBatch> queuePendingBatchItems(
            ArtifactDecompositionBatch batch,
            KnowledgePage page,
            List<ArtifactDecompositionBatchRun> pendingItems,
            OffsetDateTime startedAt) {

        Map<String, Object> queueOptions = withPipelineStage(
                batchOptions(jsonMapper.toMap(batch.getOptionsJson()), batch.getId(), startedAt),
                STAGE_ARTIFACT_QUEUE);
        applySharedDecompositionRun(queueOptions, batch.getDecompositionRunId());
        batch.setOptionsJson(jsonMapper.toJson(queueOptions));
        batch.setStatus(ArtifactDecompositionBatch.STATUS_RUNNING);
        return batchRepository.save(batch)
                .thenMany(Flux.fromIterable(pendingItems)
                        .concatMap(item -> enqueueQueuedBatchItem(batch, page, item, queueOptions, startedAt)))
                .then(batchRunRepository.findByBatchIdOrderByOrdinalAsc(batch.getId()).collectList())
                .flatMap(savedItems -> saveBatchFromItems(batch, savedItems));
    }

    private Mono<ArtifactDecompositionBatch> failPendingBatchItems(
            ArtifactDecompositionBatch batch,
            List<ArtifactDecompositionBatchRun> items,
            List<ArtifactDecompositionBatchRun> pendingItems,
            Throwable error) {

        String message = "Подготовка источника не выполнена: " + shortErrorMessage(error);
        return Flux.fromIterable(pendingItems)
                .concatMap(item -> {
                    item.setStatus(ArtifactRun.STATUS_FAILED);
                    item.setErrorMessage(message);
                    return batchRunRepository.save(item);
                })
                .then(Mono.defer(() -> {
                    for (ArtifactDecompositionBatchRun item : items) {
                        if (pendingItems.stream().anyMatch(pending -> Objects.equals(pending.getId(), item.getId()))) {
                            item.setStatus(ArtifactRun.STATUS_FAILED);
                            item.setErrorMessage(message);
                        }
                    }
                    return saveBatchFromItems(batch, items);
                }));
    }

    private Mono<ArtifactDecompositionBatchRun> enqueueQueuedBatchItem(
            ArtifactDecompositionBatch batch,
            KnowledgePage page,
            ArtifactDecompositionBatchRun item,
            Map<String, Object> batchOptions,
            OffsetDateTime startedAt) {

        return loadTemplateForItem(item)
                .flatMap(template -> enqueuePreviewAsBatchActor(batch, page.getId(), template, batchOptions, startedAt)
                        .flatMap(run -> {
                            item.setTemplateId(template.getId());
                            item.setTemplateKey(template.getKey());
                            item.setTemplateName(template.getName());
                            item.setArtifactType(template.getArtifactType());
                            return saveItemFromRunDto(item, run)
                                    .flatMap(savedItem -> saveRunEvent(run.id(), "BATCH_STAGE_ARTIFACT_EXECUTION",
                                            ArtifactRunEvent.STATUS_COMPLETED,
                                            "Artifact batch item was queued for artifact execution stage.",
                                            Map.of(
                                                    "batchId", batch.getId().toString(),
                                                    "templateKey", defaultString(template.getKey()),
                                                    OPTION_PIPELINE_STAGE, STAGE_ARTIFACT_EXECUTION))
                                            .thenReturn(savedItem));
                        })
                        .onErrorResume(error -> {
                            item.setStatus(ArtifactRun.STATUS_FAILED);
                            item.setErrorMessage(shortErrorMessage(error));
                            return batchRunRepository.save(item);
                        }));
    }

    private Mono<ArtifactRunDto> enqueuePreviewAsBatchActor(
            ArtifactDecompositionBatch batch,
            UUID sourcePageId,
            AgentTemplate template,
            Map<String, Object> batchOptions,
            OffsetDateTime startedAt) {

        return securityContextAccessor.runAs(
                batch.getRequestedBy(),
                orchestratorService.enqueuePreview(
                        template.getId(),
                        batchRunRequest(sourcePageId, template, batchOptions, batch.getId(), startedAt)
                )
        );
    }

    private ArtifactDecompositionBatchRun baseBatchRun(UUID batchId, AgentTemplate template, int ordinal) {
        return ArtifactDecompositionBatchRun.builder()
                .batchId(batchId)
                .templateId(template.getId())
                .templateKey(template.getKey())
                .templateName(template.getName())
                .artifactType(template.getArtifactType())
                .ordinal(ordinal)
                .status(ArtifactRun.STATUS_QUEUED)
                .build();
    }

    private Mono<ArtifactDecompositionBatchDto> refreshBatchFromItems(
            ArtifactDecompositionBatch batch,
            List<ArtifactDecompositionBatchRun> items) {

        List<UUID> runIds = items.stream()
                .map(ArtifactDecompositionBatchRun::getRunId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Mono<List<ArtifactRun>> runsMono = runIds.isEmpty()
                ? Mono.just(List.of())
                : runRepository.findAllById(runIds).collectList().map(runs -> orderRuns(runIds, runs));
        return runsMono.flatMap(runs -> {
            Map<UUID, ArtifactRun> runsById = runs.stream()
                    .collect(Collectors.toMap(ArtifactRun::getId, Function.identity(), (left, ignored) -> left));
            List<ArtifactDecompositionBatchRun> changedItems = refreshItemsFromRuns(items, runsById);
            Mono<Void> saveItems = Flux.fromIterable(changedItems)
                    .concatMap(batchRunRepository::save)
                    .then();
            BatchState previousState = BatchState.from(batch);
            applyCountsFromItems(batch, items);
            batch.setRunIdsJson(jsonMapper.toJson(items.stream()
                    .map(ArtifactDecompositionBatchRun::getRunId)
                    .filter(Objects::nonNull)
                    .map(UUID::toString)
                    .toList()));
            UUID decompositionRunId = firstDecompositionRunIdFromRuns(runs);
            if (decompositionRunId == null) {
                decompositionRunId = batch.getDecompositionRunId();
            }
            batch.setDecompositionRunId(decompositionRunId);
            if (decompositionRunId != null) {
                batch.setOptionsJson(jsonMapper.toJson(batchOptionsWithSharedRun(batch, decompositionRunId)));
            }
            List<ArtifactRunDto> runDtos = runs.stream().map(dtoMapper::toDto).toList();
            Mono<ArtifactDecompositionBatch> saveBatch = previousState.matches(batch)
                    ? Mono.just(batch)
                    : batchRepository.save(batch);
            return saveItems.then(saveBatch).map(saved -> toDto(saved, items, runDtos));
        });
    }

    private Mono<ArtifactDecompositionBatchDto> getLegacyBatch(ArtifactDecompositionBatch batch) {
        List<UUID> runIds = runIds(batch);
        if (runIds.isEmpty()) {
            return Mono.just(toDto(batch, List.of(), List.of()));
        }
        return runRepository.findAllById(runIds)
                .collectList()
                .map(runs -> orderRuns(runIds, runs))
                .flatMap(runs -> {
                    BatchState previousState = BatchState.from(batch);
                    applyDomainCounts(batch, runs);
                    UUID decompositionRunId = firstDecompositionRunIdFromRuns(runs);
                    if (decompositionRunId == null) {
                        decompositionRunId = batch.getDecompositionRunId();
                    }
                    batch.setDecompositionRunId(decompositionRunId);
                    if (decompositionRunId != null) {
                        batch.setOptionsJson(jsonMapper.toJson(batchOptionsWithSharedRun(batch, decompositionRunId)));
                    }
                    List<ArtifactRunDto> runDtos = runs.stream().map(dtoMapper::toDto).toList();
                    List<ArtifactDecompositionBatchRun> items = legacyItemsFromRuns(batch.getId(), runs);
                    if (previousState.matches(batch)) {
                        return Mono.just(toDto(batch, items, runDtos));
                    }
                    return batchRepository.save(batch).map(saved -> toDto(saved, items, runDtos));
                });
    }

    private List<ArtifactDecompositionBatchRun> refreshItemsFromRuns(
            List<ArtifactDecompositionBatchRun> items,
            Map<UUID, ArtifactRun> runsById) {

        List<ArtifactDecompositionBatchRun> changed = new ArrayList<>();
        for (ArtifactDecompositionBatchRun item : items) {
            ArtifactRun run = item.getRunId() == null ? null : runsById.get(item.getRunId());
            String nextStatus = item.getStatus();
            String nextErrorMessage = item.getErrorMessage();
            if (run != null) {
                nextStatus = defaultString(run.getStatus(), ArtifactRun.STATUS_QUEUED);
                nextErrorMessage = run.getErrorMessage();
            } else if (item.getRunId() != null) {
                nextStatus = ArtifactRun.STATUS_FAILED;
                nextErrorMessage = "Artifact run not found: " + item.getRunId();
            }
            if (!Objects.equals(item.getStatus(), nextStatus)
                    || !Objects.equals(item.getErrorMessage(), nextErrorMessage)) {
                item.setStatus(nextStatus);
                item.setErrorMessage(nextErrorMessage);
                changed.add(item);
            }
        }
        return changed;
    }

    private List<ArtifactDecompositionBatchRun> legacyItemsFromRuns(UUID batchId, List<ArtifactRun> runs) {
        List<ArtifactDecompositionBatchRun> items = new ArrayList<>();
        for (int index = 0; index < runs.size(); index += 1) {
            ArtifactRun run = runs.get(index);
            items.add(ArtifactDecompositionBatchRun.builder()
                    .batchId(batchId)
                    .templateId(run.getTemplateId())
                    .artifactType(run.getArtifactType())
                    .ordinal(index)
                    .runId(run.getId())
                    .status(defaultString(run.getStatus(), ArtifactRun.STATUS_QUEUED))
                    .errorMessage(run.getErrorMessage())
                    .createdAt(run.getCreatedAt())
                    .updatedAt(run.getUpdatedAt())
                    .build());
        }
        return items;
    }

    private ArtifactRunPreviewRequest batchRunRequest(
            UUID sourcePageId,
            AgentTemplate template,
            Map<String, Object> batchOptions,
            UUID batchId,
            OffsetDateTime startedAt) {

        Map<String, Object> options = new LinkedHashMap<>(batchOptions);
        options.put("batchMode", BATCH_MODE);
        options.put("requestedFrom", "artifact-decomposition-batch-service");
        options.put("decompositionReusePolicy", "BATCH_SHARED");
        options.put(OPTION_PIPELINE_STAGES, PIPELINE_STAGES);
        options.put(OPTION_PIPELINE_STAGE, STAGE_ARTIFACT_EXECUTION);
        options.put("forceDecomposition", !hasExplicitDecompositionRun(options));
        options.put("useDecomposition", true);
        options.put("skipDecomposition", false);
        if (Boolean.TRUE.equals(options.get("sourcePrepFallback"))) {
            options.put("forceDecomposition", false);
            options.put("useDecomposition", false);
            options.put("skipDecomposition", true);
        }
        options.put("decompositionBatchId", batchId.toString());
        options.put("decompositionBatchStartedAt", startedAt.toString());
        options.put("idempotencyKey", "artifact-decomposition:" + batchId + ":" + template.getKey());
        return new ArtifactRunPreviewRequest(
                List.of(sourcePageId),
                List.of(),
                "PAGE",
                options
        );
    }

    private Map<String, Object> batchOptions(Map<String, Object> requestOptions, UUID batchId, OffsetDateTime startedAt) {
        Map<String, Object> options = requestOptions(requestOptions);
        options.put("batchMode", BATCH_MODE);
        options.put("requestedFrom", "artifact-decomposition-batch-service");
        options.put("decompositionReusePolicy", "BATCH_SHARED");
        options.put(OPTION_PIPELINE_STAGES, PIPELINE_STAGES);
        options.putIfAbsent(OPTION_PIPELINE_STAGE, STAGE_SOURCE_PREPARE);
        options.put("forceDecomposition", !hasExplicitDecompositionRun(options));
        options.put("useDecomposition", true);
        options.put("skipDecomposition", false);
        options.put("decompositionBatchId", batchId.toString());
        options.put("decompositionBatchStartedAt", startedAt.toString());
        return options;
    }

    private Map<String, Object> withSourceInventory(KnowledgePage page, Map<String, Object> options) {
        Map<String, Object> next = new LinkedHashMap<>(options == null ? Map.of() : options);
        ArtifactSourceInventory inventory = sourceInventoryFromOptions(page, next);
        next.put(OPTION_SOURCE_INVENTORY_ID, inventory.inventoryId());
        next.put(OPTION_SOURCE_INVENTORY, inventory.toContextMap());
        next.put("sourceInventoryWarnings", inventory.warnings());
        return next;
    }

    private ArtifactSourceInventory sourceInventoryFromOptions(KnowledgePage page, Map<String, Object> options) {
        ArtifactSourceInventory inventory = ArtifactSourceInventory.fromContextMap(
                options == null ? null : options.get(OPTION_SOURCE_INVENTORY));
        if (inventory != null && sourceInventoryMatches(page, inventory)) {
            return inventory;
        }
        return sourceInventoryService.build(page);
    }

    private boolean sourceInventoryMatches(KnowledgePage page, ArtifactSourceInventory inventory) {
        if (page == null || inventory == null) {
            return false;
        }
        if (page.getId() != null && inventory.sourcePageId() != null
                && !Objects.equals(page.getId(), inventory.sourcePageId())) {
            return false;
        }
        return !hasText(page.getSourceContentHash())
                || !hasText(inventory.sourceContentHash())
                || Objects.equals(page.getSourceContentHash(), inventory.sourceContentHash());
    }

    private Map<String, Object> withPipelineStage(Map<String, Object> options, String stage) {
        Map<String, Object> next = new LinkedHashMap<>(options == null ? Map.of() : options);
        next.put(OPTION_PIPELINE_STAGES, PIPELINE_STAGES);
        next.put(OPTION_PIPELINE_STAGE, stage);
        return next;
    }

    private Map<String, Object> batchOptionsWithSharedRun(ArtifactDecompositionBatch batch, UUID decompositionRunId) {
        OffsetDateTime startedAt = batch.getStartedAt() == null ? OffsetDateTime.now() : batch.getStartedAt();
        Map<String, Object> options = batchOptions(jsonMapper.toMap(batch.getOptionsJson()), batch.getId(), startedAt);
        applySharedDecompositionRun(options, decompositionRunId);
        return options;
    }

    private KnowledgeDecompositionPreviewRequest decompositionPreviewRequest(
            KnowledgePage page,
            Map<String, Object> options) {

        return new KnowledgeDecompositionPreviewRequest(
                page.getSpaceId(),
                mapOption(options, "decompositionConfig"),
                false,
                uuidOption(options, "decompositionProfileId"),
                uuidOption(options, "decompositionProfileVersionId")
        );
    }

    private UUID sharedDecompositionRunId(ArtifactDecompositionBatch batch, Map<String, Object> options) {
        if (batch != null && batch.getDecompositionRunId() != null) {
            return batch.getDecompositionRunId();
        }
        UUID singleRunId = uuidOption(options, "decompositionRunId");
        if (singleRunId != null) {
            return singleRunId;
        }
        return firstUuidFromObject(options == null ? null : options.get("decompositionRunIds"));
    }

    private void applySharedDecompositionRun(Map<String, Object> options, UUID decompositionRunId) {
        if (options == null || decompositionRunId == null) {
            return;
        }
        options.put("decompositionRunId", decompositionRunId.toString());
        options.put("decompositionRunIds", List.of(decompositionRunId.toString()));
        options.put("forceDecomposition", false);
    }

    private boolean hasExplicitDecompositionRun(Map<String, Object> options) {
        if (options == null || options.isEmpty()) {
            return false;
        }
        return hasOptionValue(options.get("decompositionRunId"))
                || hasOptionValue(options.get("decompositionRunIds"));
    }

    private boolean hasOptionValue(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof List<?> list) {
            return list.stream().anyMatch(this::hasOptionValue);
        }
        return hasText(String.valueOf(value));
    }

    private Map<String, Object> requestOptions(Map<String, Object> requestOptions) {
        Map<String, Object> options = new LinkedHashMap<>();
        if (requestOptions != null) {
            requestOptions.forEach((key, value) -> {
                if (key != null && value != null) {
                    options.put(key, value);
                }
            });
        }
        return options;
    }

    private Map<String, Object> mapOption(Map<String, Object> options, String key) {
        Object value = options == null ? null : options.get(key);
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((itemKey, itemValue) -> {
            if (itemKey != null && itemValue != null) {
                result.put(String.valueOf(itemKey), itemValue);
            }
        });
        return result;
    }

    private UUID uuidOption(Map<String, Object> options, String key) {
        Object value = options == null ? null : options.get(key);
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value == null || !hasText(String.valueOf(value))) {
            return null;
        }
        return parseUuid(String.valueOf(value).trim());
    }

    private String batchIdempotencyKey(KnowledgePage page, List<AgentTemplate> templates, Map<String, Object> requestOptions) {
        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put("sourcePageId", page.getId() == null ? null : page.getId().toString());
        identity.put("sourceContentHash", defaultString(page.getSourceContentHash()));
        identity.put("templateKeys", templates.stream().map(AgentTemplate::getKey).toList());
        identity.put("options", stableValue(requestOptions));
        return "artifact-decomposition-batch:" + sha256(jsonMapper.toJson(identity).asString());
    }

    @SuppressWarnings("unchecked")
    private Object stableValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((key, item) -> {
                if (key != null && item != null) {
                    sorted.put(String.valueOf(key), stableValue(item));
                }
            });
            return sorted;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(this::stableValue).toList();
        }
        return value;
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(defaultString(value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 algorithm is not available", error);
        }
    }

    private void applyCounts(ArtifactDecompositionBatch batch, List<ArtifactRunDto> runs) {
        batch.setTotalRuns(runs.size());
        batch.setQueuedRuns(countDtos(runs, ArtifactRun.STATUS_QUEUED));
        batch.setRunningRuns(countDtos(runs, ArtifactRun.STATUS_RUNNING));
        batch.setPreviewReadyRuns(countDtos(runs, ArtifactRun.STATUS_PREVIEW_READY));
        batch.setNeedsReviewRuns(countDtos(runs, ArtifactRun.STATUS_NEEDS_REVIEW));
        batch.setFailedRuns(countDtos(runs, ArtifactRun.STATUS_FAILED));
        batch.setCancelledRuns(countDtos(runs, ArtifactRun.STATUS_CANCELLED));
        batch.setStatus(batchStatus(
                runs.size(),
                batch.getQueuedRuns(),
                batch.getRunningRuns(),
                batch.getPreviewReadyRuns(),
                batch.getNeedsReviewRuns(),
                batch.getFailedRuns(),
                batch.getCancelledRuns(),
                runs.stream().filter(run -> FINAL_RUN_STATUSES.contains(defaultString(run.status()))).count()
        ));
        applyCompletionTimestamp(batch);
    }

    private void applyDomainCounts(ArtifactDecompositionBatch batch, List<ArtifactRun> runs) {
        batch.setTotalRuns(runs.size());
        batch.setQueuedRuns(countRuns(runs, ArtifactRun.STATUS_QUEUED));
        batch.setRunningRuns(countRuns(runs, ArtifactRun.STATUS_RUNNING));
        batch.setPreviewReadyRuns(countRuns(runs, ArtifactRun.STATUS_PREVIEW_READY));
        batch.setNeedsReviewRuns(countRuns(runs, ArtifactRun.STATUS_NEEDS_REVIEW));
        batch.setFailedRuns(countRuns(runs, ArtifactRun.STATUS_FAILED));
        batch.setCancelledRuns(countRuns(runs, ArtifactRun.STATUS_CANCELLED));
        long finalRuns = runs.stream()
                .filter(run -> FINAL_RUN_STATUSES.contains(defaultString(run.getStatus())))
                .count();
        batch.setStatus(batchStatus(
                runs.size(),
                batch.getQueuedRuns(),
                batch.getRunningRuns(),
                batch.getPreviewReadyRuns(),
                batch.getNeedsReviewRuns(),
                batch.getFailedRuns(),
                batch.getCancelledRuns(),
                finalRuns
        ));
        applyCompletionTimestamp(batch);
    }

    private void applyCountsFromItems(ArtifactDecompositionBatch batch, List<ArtifactDecompositionBatchRun> items) {
        batch.setTotalRuns(items.size());
        batch.setQueuedRuns(countItems(items, ArtifactRun.STATUS_QUEUED));
        batch.setRunningRuns(countItems(items, ArtifactRun.STATUS_RUNNING));
        batch.setPreviewReadyRuns(countItems(items, ArtifactRun.STATUS_PREVIEW_READY));
        batch.setNeedsReviewRuns(countItems(items, ArtifactRun.STATUS_NEEDS_REVIEW));
        batch.setFailedRuns(countItems(items, ArtifactRun.STATUS_FAILED));
        batch.setCancelledRuns(countItems(items, ArtifactRun.STATUS_CANCELLED));
        long materializedRuns = items.stream()
                .map(ArtifactDecompositionBatchRun::getRunId)
                .filter(Objects::nonNull)
                .count();
        long finalRuns = items.stream()
                .filter(item -> FINAL_RUN_STATUSES.contains(defaultString(item.getStatus())))
                .count();
        if (!items.isEmpty() && materializedRuns == 0 && batch.getQueuedRuns() == items.size()) {
            String currentStatus = defaultString(batch.getStatus());
            String currentStage = valueAsString(
                    jsonMapper.toMap(batch.getOptionsJson()).get(OPTION_PIPELINE_STAGE),
                    STAGE_SOURCE_PREPARE);
            if (ArtifactDecompositionBatch.STATUS_RUNNING.equals(currentStatus)
                    && (STAGE_SOURCE_PREPARE.equals(currentStage) || STAGE_ARTIFACT_QUEUE.equals(currentStage))) {
                batch.setStatus(ArtifactDecompositionBatch.STATUS_RUNNING);
            } else {
                batch.setStatus(ArtifactDecompositionBatch.STATUS_QUEUED);
            }
        } else {
            batch.setStatus(batchStatus(
                    items.size(),
                    batch.getQueuedRuns(),
                    batch.getRunningRuns(),
                    batch.getPreviewReadyRuns(),
                    batch.getNeedsReviewRuns(),
                    batch.getFailedRuns(),
                    batch.getCancelledRuns(),
                    finalRuns
            ));
        }
        applyCompletionTimestamp(batch);
    }

    private String batchStatus(
            int totalRuns,
            int queuedRuns,
            int runningRuns,
            int previewReadyRuns,
            int needsReviewRuns,
            int failedRuns,
            int cancelledRuns,
            long finalRuns) {

        if (totalRuns == 0) {
            return ArtifactDecompositionBatch.STATUS_QUEUED;
        }
        if (queuedRuns > 0 || runningRuns > 0 || finalRuns < totalRuns) {
            return ArtifactDecompositionBatch.STATUS_RUNNING;
        }
        if (failedRuns > 0) {
            return ArtifactDecompositionBatch.STATUS_COMPLETED_WITH_ERRORS;
        }
        if (cancelledRuns == totalRuns) {
            return ArtifactDecompositionBatch.STATUS_CANCELLED;
        }
        if (needsReviewRuns > 0) {
            return ArtifactDecompositionBatch.STATUS_NEEDS_REVIEW;
        }
        if (previewReadyRuns > 0 || finalRuns == totalRuns) {
            return ArtifactDecompositionBatch.STATUS_COMPLETED;
        }
        return ArtifactDecompositionBatch.STATUS_RUNNING;
    }

    private ArtifactDecompositionBatchDto toDto(
            ArtifactDecompositionBatch batch,
            List<ArtifactDecompositionBatchRun> items,
            List<ArtifactRunDto> runs) {

        BatchProgress progress = batchProgress(batch, items, runs);
        BatchTimings timings = batchTimings(batch, items, runs);
        return new ArtifactDecompositionBatchDto(
                batch.getId(),
                batch.getSourcePageId(),
                batch.getSourcePageTitle(),
                batch.getSourceContentHash(),
                batch.getDecompositionRunId(),
                batch.getIdempotencyKey(),
                batch.getStatus(),
                pipelineStage(batch, items, runs),
                batch.getTotalRuns(),
                batch.getQueuedRuns(),
                batch.getRunningRuns(),
                batch.getPreviewReadyRuns(),
                batch.getNeedsReviewRuns(),
                batch.getFailedRuns(),
                batch.getCancelledRuns(),
                progress.completedRuns(),
                progress.progressPercent(),
                progress.activeRunId(),
                progress.activeTemplateKey(),
                progress.activeTemplateName(),
                progress.activeArtifactType(),
                progress.lastActivityAt(),
                progress.elapsedSeconds(),
                progress.stale(),
                progress.staleSeconds(),
                progress.staleThresholdSeconds(),
                progress.activityLabel(),
                timings.stageTimings(),
                timings.templateTimings(),
                timings.averageRunSeconds(),
                timings.maxRunSeconds(),
                runIds(batch),
                items == null ? List.of() : items.stream().map(this::toItemDto).toList(),
                runs == null ? List.of() : runs,
                jsonMapper.toMap(batch.getOptionsJson()),
                batch.getRequestedBy(),
                batch.getStartedAt(),
                batch.getCompletedAt(),
                batch.getCreatedAt(),
                batch.getUpdatedAt()
        );
    }

    private BatchProgress batchProgress(
            ArtifactDecompositionBatch batch,
            List<ArtifactDecompositionBatchRun> items,
            List<ArtifactRunDto> runs) {

        List<ArtifactDecompositionBatchRun> safeItems = items == null ? List.of() : items;
        List<ArtifactRunDto> safeRuns = runs == null ? List.of() : runs;
        Map<UUID, ArtifactRunDto> runsById = safeRuns.stream()
                .filter(run -> run.id() != null)
                .collect(Collectors.toMap(ArtifactRunDto::id, Function.identity(), (left, ignored) -> left));
        int totalRuns = Math.max(0, valueOrZero(batch.getTotalRuns()));
        if (totalRuns == 0 && !safeItems.isEmpty()) {
            totalRuns = safeItems.size();
        }
        if (totalRuns == 0 && !safeRuns.isEmpty()) {
            totalRuns = safeRuns.size();
        }
        int completedRuns = completedRunCount(safeItems, safeRuns);
        int progressPercent = totalRuns == 0
                ? 0
                : Math.max(0, Math.min(100, (int) Math.round((completedRuns * 100.0) / totalRuns)));
        ArtifactDecompositionBatchRun activeItem = activeBatchItem(safeItems);
        ArtifactRunDto activeRun = activeItem == null || activeItem.getRunId() == null
                ? null
                : runsById.get(activeItem.getRunId());
        if (activeItem == null) {
            activeRun = safeRuns.stream()
                    .filter(run -> ACTIVE_RUN_STATUSES.contains(defaultString(run.status())))
                    .findFirst()
                    .orElse(null);
        }
        OffsetDateTime lastActivityAt = lastActivityAt(batch, safeItems, safeRuns);
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime finishedAt = batch.getCompletedAt() == null ? now : batch.getCompletedAt();
        Long elapsedSeconds = batch.getStartedAt() == null
                ? null
                : Math.max(0L, Duration.between(batch.getStartedAt(), finishedAt).getSeconds());
        String stage = pipelineStage(batch, safeItems, safeRuns);
        Long staleThresholdSeconds = Math.max(1L, staleRunTimeoutMs / 1000L);
        Long staleSeconds = staleSeconds(batch, lastActivityAt, now);
        boolean stale = staleSeconds != null && staleSeconds >= staleThresholdSeconds;
        return new BatchProgress(
                completedRuns,
                progressPercent,
                activeRun == null ? activeItemRunId(activeItem) : activeRun.id(),
                activeTemplateKey(activeItem),
                activeTemplateName(activeItem),
                activeArtifactType(activeItem, activeRun),
                lastActivityAt,
                elapsedSeconds,
                stale,
                staleSeconds,
                staleThresholdSeconds,
                activityLabel(batch, stage, activeItem, completedRuns, totalRuns)
        );
    }

    private BatchTimings batchTimings(
            ArtifactDecompositionBatch batch,
            List<ArtifactDecompositionBatchRun> items,
            List<ArtifactRunDto> runs) {

        List<ArtifactDecompositionBatchRun> safeItems = items == null ? List.of() : items;
        List<ArtifactRunDto> safeRuns = runs == null ? List.of() : runs;
        Map<UUID, ArtifactRunDto> runsById = safeRuns.stream()
                .filter(run -> run.id() != null)
                .collect(Collectors.toMap(ArtifactRunDto::id, Function.identity(), (left, ignored) -> left));
        OffsetDateTime now = OffsetDateTime.now();
        String status = defaultString(batch.getStatus());
        String stage = pipelineStage(batch, safeItems, safeRuns);
        boolean finalBatch = FINAL_BATCH_STATUSES.contains(status);

        OffsetDateTime batchStarted = firstPresent(batch.getStartedAt(), batch.getCreatedAt());
        OffsetDateTime firstMaterializedAt = safeItems.stream()
                .filter(item -> item.getRunId() != null)
                .map(item -> firstPresent(item.getUpdatedAt(), item.getCreatedAt()))
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .orElse(null);
        OffsetDateTime firstRunCreatedAt = safeRuns.stream()
                .map(ArtifactRunDto::createdAt)
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .orElse(null);
        OffsetDateTime firstRunStartedAt = safeRuns.stream()
                .map(ArtifactRunDto::startedAt)
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .orElse(null);
        OffsetDateTime lastRunCompletedAt = safeRuns.stream()
                .map(ArtifactRunDto::completedAt)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);
        OffsetDateTime lastRunActivityAt = safeRuns.stream()
                .map(run -> latest(null, run.completedAt(), run.updatedAt(), run.startedAt(), run.createdAt()))
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);

        OffsetDateTime artifactQueueStartedAt = earliestPresent(firstMaterializedAt, firstRunCreatedAt, firstRunStartedAt);
        OffsetDateTime artifactExecutionStartedAt = firstPresent(firstRunStartedAt, firstRunCreatedAt, firstMaterializedAt);
        OffsetDateTime batchCompletedAt = firstPresent(
                batch.getCompletedAt(),
                finalBatch ? latest(null, lastRunActivityAt, batch.getUpdatedAt()) : null);

        List<ArtifactBatchStageTimingDto> stageTimings = List.of(
                stageTiming(
                        STAGE_SOURCE_PREPARE,
                        stageLabel(STAGE_SOURCE_PREPARE),
                        batchStarted,
                        artifactQueueStartedAt,
                        !finalBatch && STAGE_SOURCE_PREPARE.equals(stage),
                        now),
                stageTiming(
                        STAGE_ARTIFACT_QUEUE,
                        stageLabel(STAGE_ARTIFACT_QUEUE),
                        artifactQueueStartedAt,
                        artifactExecutionStartedAt,
                        !finalBatch && STAGE_ARTIFACT_QUEUE.equals(stage),
                        now),
                stageTiming(
                        STAGE_ARTIFACT_EXECUTION,
                        stageLabel(STAGE_ARTIFACT_EXECUTION),
                        artifactExecutionStartedAt,
                        firstPresent(lastRunCompletedAt, finalBatch ? lastRunActivityAt : null),
                        !finalBatch && STAGE_ARTIFACT_EXECUTION.equals(stage),
                        now),
                stageTiming(
                        STAGE_FINALIZE,
                        stageLabel(STAGE_FINALIZE),
                        lastRunCompletedAt,
                        batchCompletedAt,
                        !finalBatch && STAGE_FINALIZE.equals(stage),
                        now)
        );

        List<ArtifactBatchTemplateTimingDto> templateTimings = safeItems.stream()
                .sorted(Comparator.comparingInt(ArtifactDecompositionBatchRun::getOrdinal))
                .map(item -> templateTiming(item, runsById.get(item.getRunId()), now))
                .toList();
        List<Long> runDurations = templateTimings.stream()
                .map(ArtifactBatchTemplateTimingDto::durationSeconds)
                .filter(Objects::nonNull)
                .toList();
        Long averageRunSeconds = runDurations.isEmpty()
                ? null
                : Math.round(runDurations.stream().mapToLong(Long::longValue).average().orElse(0.0d));
        Long maxRunSeconds = runDurations.stream().max(Long::compareTo).orElse(null);
        return new BatchTimings(stageTimings, templateTimings, averageRunSeconds, maxRunSeconds);
    }

    private ArtifactBatchStageTimingDto stageTiming(
            String stage,
            String label,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            boolean running,
            OffsetDateTime now) {

        OffsetDateTime safeCompletedAt = completedAt;
        if (!running && startedAt != null && safeCompletedAt != null && safeCompletedAt.isBefore(startedAt)) {
            safeCompletedAt = startedAt;
        }
        Long durationSeconds = durationSeconds(startedAt, safeCompletedAt, running, now);
        return new ArtifactBatchStageTimingDto(
                stage,
                label,
                startedAt,
                running ? null : safeCompletedAt,
                durationSeconds,
                running
        );
    }

    private ArtifactBatchTemplateTimingDto templateTiming(
            ArtifactDecompositionBatchRun item,
            ArtifactRunDto run,
            OffsetDateTime now) {

        String status = defaultString(run == null ? null : run.status(), defaultString(item.getStatus()));
        OffsetDateTime queuedAt = firstPresent(
                item.getCreatedAt(),
                run == null ? null : run.createdAt());
        OffsetDateTime startedAt = run == null ? null : run.startedAt();
        OffsetDateTime completedAt = run == null ? null : run.completedAt();
        boolean running = ArtifactRun.STATUS_RUNNING.equals(status);
        boolean queued = ArtifactRun.STATUS_QUEUED.equals(status);
        Long queuedSeconds = durationSeconds(queuedAt, startedAt, queued || running, now);
        Long durationSeconds = durationSeconds(startedAt, completedAt, running, now);
        return new ArtifactBatchTemplateTimingDto(
                run == null ? item.getRunId() : run.id(),
                item.getTemplateKey(),
                item.getTemplateName(),
                item.getArtifactType(),
                status,
                queuedAt,
                startedAt,
                running ? null : completedAt,
                queuedSeconds,
                durationSeconds,
                running
        );
    }

    private Long durationSeconds(
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            boolean running,
            OffsetDateTime now) {

        if (startedAt == null) {
            return null;
        }
        OffsetDateTime end = completedAt == null && running ? now : completedAt;
        if (end == null) {
            return null;
        }
        return Math.max(0L, Duration.between(startedAt, end).getSeconds());
    }

    private OffsetDateTime firstPresent(OffsetDateTime... values) {
        for (OffsetDateTime value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private OffsetDateTime earliestPresent(OffsetDateTime... values) {
        return Arrays.stream(values)
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .orElse(null);
    }

    private String stageLabel(String stage) {
        return switch (defaultString(stage)) {
            case STAGE_SOURCE_PREPARE -> "Подготовка источника";
            case STAGE_ARTIFACT_QUEUE -> "Постановка артефактов";
            case STAGE_ARTIFACT_EXECUTION -> "Генерация артефактов";
            case STAGE_FINALIZE -> "Финализация";
            case STAGE_CANCELLED -> "Отмена";
            default -> stage;
        };
    }

    private int completedRunCount(List<ArtifactDecompositionBatchRun> items, List<ArtifactRunDto> runs) {
        if (!items.isEmpty()) {
            return (int) items.stream()
                    .filter(item -> FINAL_RUN_STATUSES.contains(defaultString(item.getStatus())))
                    .count();
        }
        return (int) runs.stream()
                .filter(run -> FINAL_RUN_STATUSES.contains(defaultString(run.status())))
                .count();
    }

    private ArtifactDecompositionBatchRun activeBatchItem(List<ArtifactDecompositionBatchRun> items) {
        return items.stream()
                .filter(item -> ArtifactRun.STATUS_RUNNING.equals(defaultString(item.getStatus())))
                .findFirst()
                .orElseGet(() -> items.stream()
                        .filter(item -> ArtifactRun.STATUS_QUEUED.equals(defaultString(item.getStatus())))
                        .findFirst()
                        .orElse(null));
    }

    private OffsetDateTime lastActivityAt(
            ArtifactDecompositionBatch batch,
            List<ArtifactDecompositionBatchRun> items,
            List<ArtifactRunDto> runs) {

        OffsetDateTime value = latest(batch.getUpdatedAt(), batch.getCreatedAt());
        value = latest(value, batch.getStartedAt(), batch.getCompletedAt());
        for (ArtifactDecompositionBatchRun item : items) {
            value = latest(value, item.getUpdatedAt(), item.getCreatedAt());
        }
        for (ArtifactRunDto run : runs) {
            value = latest(value, run.updatedAt(), run.createdAt(), run.startedAt(), run.completedAt());
        }
        return value;
    }

    private OffsetDateTime latest(OffsetDateTime current, OffsetDateTime... candidates) {
        OffsetDateTime latest = current;
        for (OffsetDateTime candidate : candidates) {
            if (candidate != null && (latest == null || candidate.isAfter(latest))) {
                latest = candidate;
            }
        }
        return latest;
    }

    private Long staleSeconds(ArtifactDecompositionBatch batch, OffsetDateTime lastActivityAt, OffsetDateTime now) {
        if (batch == null || lastActivityAt == null || now == null) {
            return null;
        }
        if (FINAL_BATCH_STATUSES.contains(defaultString(batch.getStatus()))) {
            return null;
        }
        return Math.max(0L, Duration.between(lastActivityAt, now).getSeconds());
    }

    private UUID activeItemRunId(ArtifactDecompositionBatchRun item) {
        return item == null ? null : item.getRunId();
    }

    private String activeTemplateKey(ArtifactDecompositionBatchRun item) {
        return item == null ? null : item.getTemplateKey();
    }

    private String activeTemplateName(ArtifactDecompositionBatchRun item) {
        return item == null ? null : item.getTemplateName();
    }

    private String activeArtifactType(ArtifactDecompositionBatchRun item, ArtifactRunDto run) {
        if (item != null && hasText(item.getArtifactType())) {
            return item.getArtifactType();
        }
        return run == null ? null : run.artifactType();
    }

    private String activityLabel(
            ArtifactDecompositionBatch batch,
            String stage,
            ArtifactDecompositionBatchRun activeItem,
            int completedRuns,
            int totalRuns) {

        String status = defaultString(batch.getStatus());
        if (ArtifactDecompositionBatch.STATUS_CANCELLED.equals(status)) {
            return "Батч отменен";
        }
        if (FINAL_BATCH_STATUSES.contains(status)) {
            return "Финализация: " + completedRuns + "/" + totalRuns + " шаблонов завершено";
        }
        if (STAGE_SOURCE_PREPARE.equals(stage)) {
            return "Подготовка источника для общего набора артефактов";
        }
        if (STAGE_ARTIFACT_QUEUE.equals(stage)) {
            return "Постановка артефактов в очередь";
        }
        if (activeItem != null) {
            String templateName = hasText(activeItem.getTemplateName())
                    ? activeItem.getTemplateName()
                    : defaultString(activeItem.getTemplateKey(), "шаблон");
            String itemStatus = defaultString(activeItem.getStatus(), ArtifactRun.STATUS_QUEUED);
            if (ArtifactRun.STATUS_RUNNING.equals(itemStatus)) {
                return "Выполняется: " + templateName;
            }
            return "Ожидает worker: " + templateName;
        }
        return "Обновление состояния batch";
    }

    private String pipelineStage(
            ArtifactDecompositionBatch batch,
            List<ArtifactDecompositionBatchRun> items,
            List<ArtifactRunDto> runs) {

        String status = defaultString(batch == null ? null : batch.getStatus());
        if (ArtifactDecompositionBatch.STATUS_CANCELLED.equals(status)) {
            return STAGE_CANCELLED;
        }
        if (FINAL_BATCH_STATUSES.contains(status)) {
            return STAGE_FINALIZE;
        }
        List<ArtifactDecompositionBatchRun> safeItems = items == null ? List.of() : items;
        if (!safeItems.isEmpty() && safeItems.stream().allMatch(item -> item.getRunId() == null)) {
            return batch != null && batch.getDecompositionRunId() != null
                    ? STAGE_ARTIFACT_QUEUE
                    : STAGE_SOURCE_PREPARE;
        }
        List<ArtifactRunDto> safeRuns = runs == null ? List.of() : runs;
        if (safeItems.stream().anyMatch(item -> item.getRunId() != null)
                || safeRuns.stream().anyMatch(run -> ACTIVE_RUN_STATUSES.contains(defaultString(run.status())))) {
            return STAGE_ARTIFACT_EXECUTION;
        }
        return valueAsString(jsonMapper.toMap(batch.getOptionsJson()).get(OPTION_PIPELINE_STAGE), STAGE_SOURCE_PREPARE);
    }

    private ArtifactDecompositionBatchRunDto toItemDto(ArtifactDecompositionBatchRun item) {
        return new ArtifactDecompositionBatchRunDto(
                item.getId(),
                item.getBatchId(),
                item.getTemplateId(),
                item.getTemplateKey(),
                item.getTemplateName(),
                item.getArtifactType(),
                item.getOrdinal(),
                item.getRunId(),
                item.getStatus(),
                item.getErrorMessage(),
                item.getCreatedAt(),
                item.getUpdatedAt()
        );
    }

    private List<AgentTemplate> orderDefaultTemplates(List<AgentTemplate> templates) {
        Map<String, Integer> order = new HashMap<>();
        for (int index = 0; index < DEFAULT_TEMPLATE_KEYS.size(); index += 1) {
            order.put(DEFAULT_TEMPLATE_KEYS.get(index), index);
        }
        return templates.stream()
                .sorted(Comparator.comparingInt(template -> order.getOrDefault(template.getKey(), Integer.MAX_VALUE)))
                .toList();
    }

    private List<AgentTemplate> orderTemplatesByIds(List<UUID> templateIds, List<AgentTemplate> templates) {
        Map<UUID, AgentTemplate> byId = templates.stream()
                .collect(Collectors.toMap(AgentTemplate::getId, Function.identity(), (left, ignored) -> left));
        List<AgentTemplate> ordered = new ArrayList<>();
        for (UUID id : templateIds) {
            AgentTemplate template = byId.get(id);
            if (template != null) {
                ordered.add(template);
            }
        }
        return ordered;
    }

    private List<ArtifactRun> orderRuns(List<UUID> runIds, List<ArtifactRun> runs) {
        Map<UUID, ArtifactRun> byId = runs.stream()
                .collect(Collectors.toMap(ArtifactRun::getId, Function.identity(), (left, ignored) -> left));
        List<ArtifactRun> ordered = new ArrayList<>();
        for (UUID id : runIds) {
            ArtifactRun run = byId.get(id);
            if (run != null) {
                ordered.add(run);
            }
        }
        return ordered;
    }

    private List<UUID> runIds(ArtifactDecompositionBatch batch) {
        return jsonMapper.toList(batch.getRunIdsJson()).stream()
                .map(String::valueOf)
                .filter(this::hasText)
                .map(this::parseUuid)
                .filter(Objects::nonNull)
                .toList();
    }

    private UUID firstDecompositionRunIdFromDtos(List<ArtifactRunDto> runs) {
        return runs.stream()
                .map(ArtifactRunDto::decompositionRunIds)
                .map(this::firstUuidFromObject)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private UUID firstDecompositionRunIdFromRuns(List<ArtifactRun> runs) {
        return runs.stream()
                .map(this::firstDecompositionRunIdFromRun)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private UUID firstDecompositionRunIdFromRun(ArtifactRun run) {
        if (run == null) {
            return null;
        }
        UUID runId = firstUuidFromObject(jsonMapper.toList(run.getDecompositionRunIdsJson()));
        if (runId != null) {
            return runId;
        }
        return sharedDecompositionRunId(null, jsonMapper.toMap(run.getRequestOptionsJson()));
    }

    private UUID firstUuidFromObject(Object value) {
        if (value instanceof List<?> list) {
            return list.stream()
                    .map(String::valueOf)
                    .filter(this::hasText)
                    .findFirst()
                    .map(this::parseUuid)
                    .orElse(null);
        }
        if (value instanceof String text && hasText(text)) {
            return parseUuid(text);
        }
        return null;
    }

    private void applyCompletionTimestamp(ArtifactDecompositionBatch batch) {
        if (FINAL_BATCH_STATUSES.contains(defaultString(batch.getStatus()))) {
            if (batch.getCompletedAt() == null) {
                batch.setCompletedAt(OffsetDateTime.now());
            }
            return;
        }
        batch.setCompletedAt(null);
    }

    private UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private int countDtos(List<ArtifactRunDto> runs, String status) {
        return (int) runs.stream()
                .filter(run -> status.equals(defaultString(run.status())))
                .count();
    }

    private int countRuns(List<ArtifactRun> runs, String status) {
        return (int) runs.stream()
                .filter(run -> status.equals(defaultString(run.getStatus())))
                .count();
    }

    private int countItems(List<ArtifactDecompositionBatchRun> items, String status) {
        return (int) items.stream()
                .filter(item -> status.equals(defaultString(item.getStatus())))
                .count();
    }

    private int valueOrZero(Integer value) {
        return value == null ? 0 : value;
    }

    private List<IndexedTemplate> indexedTemplates(List<AgentTemplate> templates) {
        List<IndexedTemplate> items = new ArrayList<>();
        for (int index = 0; index < templates.size(); index += 1) {
            items.add(new IndexedTemplate(index, templates.get(index)));
        }
        return items;
    }

    private UUID sourcePageId(StartArtifactDecompositionBatchRequest request) {
        if (request == null || request.sourcePageId() == null) {
            throw new IllegalArgumentException("sourcePageId is required.");
        }
        return request.sourcePageId();
    }

    private String defaultString(String value) {
        return value == null ? "" : value;
    }

    private String defaultString(String value, String fallback) {
        return hasText(value) ? value : fallback;
    }

    private String valueAsString(Object value, String fallback) {
        return value == null || !hasText(String.valueOf(value)) ? fallback : String.valueOf(value).trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String shortErrorMessage(Throwable error) {
        if (error == null) {
            return "Unknown error";
        }
        String message = error.getMessage();
        if (!hasText(message)) {
            message = error.getClass().getSimpleName();
        }
        return message.length() <= 1000 ? message : message.substring(0, 1000);
    }

    private record IndexedTemplate(int ordinal, AgentTemplate template) {
    }

    private record BatchRunResult(ArtifactDecompositionBatchRun item, ArtifactRunDto run) {
    }

    private record BatchContext(ArtifactDecompositionBatch batch, List<ArtifactDecompositionBatchRun> items) {
    }

    private record BatchProgress(
            Integer completedRuns,
            Integer progressPercent,
            UUID activeRunId,
            String activeTemplateKey,
            String activeTemplateName,
            String activeArtifactType,
            OffsetDateTime lastActivityAt,
            Long elapsedSeconds,
            Boolean stale,
            Long staleSeconds,
            Long staleThresholdSeconds,
            String activityLabel) {
    }

    private record BatchTimings(
            List<ArtifactBatchStageTimingDto> stageTimings,
            List<ArtifactBatchTemplateTimingDto> templateTimings,
            Long averageRunSeconds,
            Long maxRunSeconds) {
    }

    private record BatchState(
            String status,
            Integer totalRuns,
            Integer queuedRuns,
            Integer runningRuns,
            Integer previewReadyRuns,
            Integer needsReviewRuns,
            Integer failedRuns,
            Integer cancelledRuns,
            UUID decompositionRunId,
            OffsetDateTime completedAt) {

        private static BatchState from(ArtifactDecompositionBatch batch) {
            return new BatchState(
                    batch.getStatus(),
                    batch.getTotalRuns(),
                    batch.getQueuedRuns(),
                    batch.getRunningRuns(),
                    batch.getPreviewReadyRuns(),
                    batch.getNeedsReviewRuns(),
                    batch.getFailedRuns(),
                    batch.getCancelledRuns(),
                    batch.getDecompositionRunId(),
                    batch.getCompletedAt()
            );
        }

        private boolean matches(ArtifactDecompositionBatch batch) {
            return Objects.equals(status, batch.getStatus())
                    && Objects.equals(totalRuns, batch.getTotalRuns())
                    && Objects.equals(queuedRuns, batch.getQueuedRuns())
                    && Objects.equals(runningRuns, batch.getRunningRuns())
                    && Objects.equals(previewReadyRuns, batch.getPreviewReadyRuns())
                    && Objects.equals(needsReviewRuns, batch.getNeedsReviewRuns())
                    && Objects.equals(failedRuns, batch.getFailedRuns())
                    && Objects.equals(cancelledRuns, batch.getCancelledRuns())
                    && Objects.equals(decompositionRunId, batch.getDecompositionRunId())
                    && Objects.equals(completedAt, batch.getCompletedAt());
        }
    }
}
