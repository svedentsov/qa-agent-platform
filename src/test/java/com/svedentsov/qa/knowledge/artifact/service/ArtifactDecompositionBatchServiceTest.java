package com.svedentsov.qa.knowledge.artifact.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.artifact.domain.AgentTemplate;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactDecompositionBatch;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactDecompositionBatchRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewRequest;
import com.svedentsov.qa.knowledge.artifact.dto.StartArtifactDecompositionBatchRequest;
import com.svedentsov.qa.knowledge.artifact.repository.AgentTemplateRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactDecompositionBatchRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactDecompositionBatchRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunEventRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionAgentEvaluationSummaryDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionGoldenDatasetEvaluationDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionPerformanceGuardrailsDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionPreviewRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionPreviewResponse;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionQualitySummaryDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionQualityVerdictDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionRunDto;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeDecompositionPreviewService;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ArtifactDecompositionBatchServiceTest {

    @Mock
    private AgentTemplateRepository templateRepository;

    @Mock
    private ArtifactRunRepository runRepository;

    @Mock
    private ArtifactDecompositionBatchRepository batchRepository;

    @Mock
    private ArtifactDecompositionBatchRunRepository batchRunRepository;

    @Mock
    private ArtifactRunEventRepository runEventRepository;

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    @Mock
    private SecurityContextAccessor securityContextAccessor;

    @Mock
    private ArtifactRunOrchestratorService orchestratorService;

    @Mock
    private KnowledgeDecompositionPreviewService decompositionPreviewService;

    private ArtifactDecompositionBatchService service;
    private ArtifactJsonMapper jsonMapper;

    @BeforeEach
    void setUp() {
        jsonMapper = new ArtifactJsonMapper(new ObjectMapper());
        ArtifactDtoMapper dtoMapper = new ArtifactDtoMapper(jsonMapper);
        service = new ArtifactDecompositionBatchService(
                templateRepository,
                runRepository,
                batchRepository,
                batchRunRepository,
                runEventRepository,
                knowledgePageRepository,
                securityContextAccessor,
                jsonMapper,
                dtoMapper,
                orchestratorService,
                decompositionPreviewService,
                new ArtifactSourceInventoryService()
        );
    }

    @Test
    void startBatchCreatesServerOwnedContextForEachTemplate() {
        UUID pageId = UUID.randomUUID();
        UUID firstTemplateId = UUID.randomUUID();
        UUID secondTemplateId = UUID.randomUUID();
        AgentTemplate firstTemplate = template(firstTemplateId, "table-description-page", "TABLE_DESCRIPTION_PAGE");
        AgentTemplate secondTemplate = template(secondTemplateId, "requirements-page", "REQUIREMENTS_PAGE");
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Source")
                .sourceContentHash("hash-1")
                .content("""
                        ## API
                        GET /api/v1/orders

                        - Система должна публиковать событие ORDER_CREATED.
                        """)
                .build();

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("qa-lead"));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(page));
        when(templateRepository.findAllById(ArgumentMatchers.<Iterable<UUID>>any()))
                .thenReturn(Flux.just(firstTemplate, secondTemplate));
        when(batchRepository.findFirstByIdempotencyKeyOrderByCreatedAtDesc(any(String.class))).thenReturn(Mono.empty());
        when(batchRepository.save(any(ArtifactDecompositionBatch.class)))
                .thenAnswer(invocation -> {
                    ArtifactDecompositionBatch batch = invocation.getArgument(0);
                    if (batch.getId() == null) {
                        batch.setId(UUID.randomUUID());
                    }
                    return Mono.just(batch);
                });
        when(batchRunRepository.save(any(ArtifactDecompositionBatchRun.class)))
                .thenAnswer(invocation -> {
                    ArtifactDecompositionBatchRun item = invocation.getArgument(0);
                    if (item.getId() == null) {
                        item.setId(UUID.randomUUID());
                    }
                    return Mono.just(item);
                });
        StepVerifier.create(service.startBatch(new StartArtifactDecompositionBatchRequest(
                        pageId,
                        List.of(firstTemplateId, secondTemplateId),
                        Map.of("decompositionProfileId", "profile-1")
                )))
                .assertNext(batch -> {
                    assertThat(batch.sourcePageId()).isEqualTo(pageId);
                    assertThat(batch.status()).isEqualTo(ArtifactDecompositionBatch.STATUS_QUEUED);
                    assertThat(batch.stage()).isEqualTo("SOURCE_PREPARE");
                    assertThat(batch.totalRuns()).isEqualTo(2);
                    assertThat(batch.queuedRuns()).isEqualTo(2);
                    assertThat(batch.runIds()).isEmpty();
                    assertThat(batch.items()).hasSize(2);
                    assertThat(batch.items()).extracting("templateId").containsExactly(firstTemplateId, secondTemplateId);
                    assertThat(batch.items()).extracting("runId").containsOnlyNulls();
                    assertThat(batch.idempotencyKey()).startsWith("artifact-decomposition-batch:");
                    assertThat(batch.options()).containsEntry("decompositionProfileId", "profile-1");
                    assertThat(batch.options()).containsEntry("batchMode", "ARTIFACT_DECOMPOSITION");
                    assertThat(batch.options()).containsKey("decompositionBatchId");
                    assertThat(batch.options()).containsEntry("pipelineStage", "SOURCE_PREPARE");
                })
                .verifyComplete();

        ArgumentCaptor<ArtifactDecompositionBatch> batchCaptor = ArgumentCaptor.forClass(ArtifactDecompositionBatch.class);
        verify(batchRepository, times(2)).save(batchCaptor.capture());
        ArtifactDecompositionBatch savedBatch = batchCaptor.getAllValues().get(1);
        assertThat(jsonMapper.toList(savedBatch.getRunIdsJson()))
                .isEmpty();
        verify(orchestratorService, times(0)).enqueuePreview(any(UUID.class), any(ArtifactRunPreviewRequest.class));
        verify(batchRunRepository, times(2)).save(any(ArtifactDecompositionBatchRun.class));
    }

    @Test
    void dispatchQueuedBatchStageKeepsFailedTemplateAsBatchItem() {
        UUID batchId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID firstTemplateId = UUID.randomUUID();
        UUID secondTemplateId = UUID.randomUUID();
        UUID decompositionRunId = UUID.randomUUID();
        UUID secondRunId = UUID.randomUUID();
        AgentTemplate firstTemplate = template(firstTemplateId, "broken-page", "BROKEN_PAGE");
        AgentTemplate secondTemplate = template(secondTemplateId, "requirements-page", "REQUIREMENTS_PAGE");
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Source")
                .sourceContentHash("hash-1")
                .content("""
                        ## API
                        GET /api/v1/orders

                        - Система должна публиковать событие ORDER_CREATED.
                        """)
                .build();
        ArtifactDecompositionBatch batch = batch(batchId, pageId, null, ArtifactDecompositionBatch.STATUS_QUEUED, null);
        batch.setOptionsJson(jsonMapper.toJson(Map.of(
                "batchMode", "ARTIFACT_DECOMPOSITION",
                "pipelineStage", "SOURCE_PREPARE"
        )));
        ArtifactDecompositionBatchRun firstItem = batchRun(batchId, firstTemplateId, null, 0, ArtifactRun.STATUS_QUEUED, null);
        ArtifactDecompositionBatchRun secondItem = batchRun(batchId, secondTemplateId, null, 1, ArtifactRun.STATUS_QUEUED, null);

        when(batchRepository.findQueuedForStageDispatch(5)).thenReturn(Flux.just(batch));
        when(batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId))
                .thenReturn(Flux.just(firstItem, secondItem), Flux.just(firstItem, secondItem));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(page));
        when(templateRepository.findById(firstTemplateId)).thenReturn(Mono.just(firstTemplate));
        when(templateRepository.findById(secondTemplateId)).thenReturn(Mono.just(secondTemplate));
        when(templateRepository.findGlobalByKey(any(String.class))).thenReturn(Mono.empty());
        when(batchRepository.save(any(ArtifactDecompositionBatch.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(batchRunRepository.save(any(ArtifactDecompositionBatchRun.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(runEventRepository.save(any(ArtifactRunEvent.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(securityContextAccessor.runAs(any(String.class), ArgumentMatchers.<Mono<?>>any()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(decompositionPreviewService.previewPage(any(UUID.class), any(KnowledgeDecompositionPreviewRequest.class)))
                .thenReturn(Mono.just(decompositionPreview(decompositionRunId)));
        when(orchestratorService.enqueuePreview(any(UUID.class), any(ArtifactRunPreviewRequest.class)))
                .thenAnswer(invocation -> {
                    UUID templateId = invocation.getArgument(0);
                    if (templateId.equals(firstTemplateId)) {
                        return Mono.error(new IllegalStateException("Contract not found"));
                    }
                    return Mono.just(run(secondRunId, secondTemplateId, "REQUIREMENTS_PAGE"));
                });

        StepVerifier.create(service.dispatchQueuedBatchStages(5))
                .expectNext(1L)
                .verifyComplete();

        assertThat(firstItem.getStatus()).isEqualTo(ArtifactRun.STATUS_FAILED);
        assertThat(firstItem.getErrorMessage()).contains("Contract not found");
        assertThat(secondItem.getRunId()).isEqualTo(secondRunId);
        assertThat(secondItem.getStatus()).isEqualTo(ArtifactRun.STATUS_QUEUED);

        ArgumentCaptor<ArtifactRunPreviewRequest> requestCaptor = ArgumentCaptor.forClass(ArtifactRunPreviewRequest.class);
        verify(orchestratorService, times(2)).enqueuePreview(any(UUID.class), requestCaptor.capture());
        List<ArtifactRunPreviewRequest> requests = requestCaptor.getAllValues();
        assertThat(requests).allSatisfy(request -> {
            assertThat(request.sourcePageIds()).containsExactly(pageId);
            assertThat(request.sourceMode()).isEqualTo("PAGE");
            assertThat(request.options()).containsEntry("batchMode", "ARTIFACT_DECOMPOSITION");
            assertThat(request.options()).containsEntry("pipelineStage", "ARTIFACT_EXECUTION");
            assertThat(request.options()).containsEntry("requestedFrom", "artifact-decomposition-batch-service");
            assertThat(request.options()).containsEntry("decompositionRunId", decompositionRunId.toString());
            assertThat(request.options()).containsEntry("decompositionRunIds", List.of(decompositionRunId.toString()));
            assertThat(request.options()).containsEntry("forceDecomposition", false);
            assertThat(request.options()).containsEntry("useDecomposition", true);
            assertThat(request.options()).containsEntry("skipDecomposition", false);
            assertThat(request.options()).containsEntry("decompositionBatchId", batchId.toString());
            assertThat(request.options()).containsKey("decompositionBatchStartedAt");
            assertThat(request.options()).containsEntry("sourceInventoryId",
                    "source-inventory:" + pageId + ":hash-1");
            assertThat(request.options()).containsKey("sourceInventory");
            assertThat(request.options()).containsEntry("sourceInventoryWarnings", List.of("NO_TABLES_DETECTED"));
        });

        verify(decompositionPreviewService, times(1)).previewPage(any(UUID.class), any(KnowledgeDecompositionPreviewRequest.class));
        verify(orchestratorService, times(2)).enqueuePreview(any(UUID.class), any(ArtifactRunPreviewRequest.class));
        verify(securityContextAccessor, times(3))
                .runAs(ArgumentMatchers.eq("qa-lead"), ArgumentMatchers.<Mono<?>>any());
        verify(batchRunRepository, times(2)).save(any(ArtifactDecompositionBatchRun.class));
    }

    @Test
    void dispatchQueuedBatchStageFallsBackToDeterministicSourceInventoryWhenSourcePrepFails() {
        UUID batchId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID templateId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        AgentTemplate template = template(templateId, "requirements-page", "REQUIREMENTS_PAGE");
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Source")
                .sourceContentHash("hash-1")
                .content("""
                        ## Требования
                        - Система должна сохранять статус заявки.
                        """)
                .build();
        ArtifactDecompositionBatch batch = batch(batchId, pageId, null, ArtifactDecompositionBatch.STATUS_QUEUED, null);
        batch.setOptionsJson(jsonMapper.toJson(Map.of(
                "batchMode", "ARTIFACT_DECOMPOSITION",
                "pipelineStage", "SOURCE_PREPARE"
        )));
        ArtifactDecompositionBatchRun item = batchRun(batchId, templateId, null, 0, ArtifactRun.STATUS_QUEUED, null);

        when(batchRepository.findQueuedForStageDispatch(3)).thenReturn(Flux.just(batch));
        when(batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId))
                .thenReturn(Flux.just(item), Flux.just(item));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(page));
        when(templateRepository.findById(templateId)).thenReturn(Mono.just(template));
        when(templateRepository.findGlobalByKey(any(String.class))).thenReturn(Mono.empty());
        when(batchRepository.save(any(ArtifactDecompositionBatch.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(batchRunRepository.save(any(ArtifactDecompositionBatchRun.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(runEventRepository.save(any(ArtifactRunEvent.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(securityContextAccessor.runAs(any(String.class), ArgumentMatchers.<Mono<?>>any()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(decompositionPreviewService.previewPage(any(UUID.class), any(KnowledgeDecompositionPreviewRequest.class)))
                .thenReturn(Mono.error(new IllegalArgumentException("LLM response does not contain valid JSON")));
        when(orchestratorService.enqueuePreview(any(UUID.class), any(ArtifactRunPreviewRequest.class)))
                .thenReturn(Mono.just(run(runId, templateId, "REQUIREMENTS_PAGE")));

        StepVerifier.create(service.dispatchQueuedBatchStages(3))
                .expectNext(1L)
                .verifyComplete();

        assertThat(item.getRunId()).isEqualTo(runId);
        assertThat(item.getStatus()).isEqualTo(ArtifactRun.STATUS_QUEUED);
        assertThat(item.getErrorMessage()).isNull();

        ArgumentCaptor<ArtifactRunPreviewRequest> requestCaptor = ArgumentCaptor.forClass(ArtifactRunPreviewRequest.class);
        verify(orchestratorService, times(1)).enqueuePreview(any(UUID.class), requestCaptor.capture());
        ArtifactRunPreviewRequest request = requestCaptor.getValue();
        assertThat(request.options())
                .containsEntry("sourcePrepFallback", true)
                .containsEntry("forceDecomposition", false)
                .containsEntry("useDecomposition", false)
                .containsEntry("skipDecomposition", true)
                .containsEntry("sourceInventoryId", "source-inventory:" + pageId + ":hash-1");
        assertThat(request.options()).containsKey("sourceInventory");
        assertThat(request.options().get("sourcePrepWarnings").toString())
                .contains("DECOMPOSITION_PREVIEW_FALLBACK");

        verify(decompositionPreviewService, times(1)).previewPage(any(UUID.class), any(KnowledgeDecompositionPreviewRequest.class));
        verify(batchRunRepository, times(1)).save(any(ArtifactDecompositionBatchRun.class));
    }

    @Test
    void startBatchReturnsExistingBatchForSameIdentity() {
        UUID batchId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID templateId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        AgentTemplate template = template(templateId, "table-description-page", "TABLE_DESCRIPTION_PAGE");
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Source")
                .sourceContentHash("hash-1")
                .build();
        ArtifactDecompositionBatch existingBatch = batch(batchId, pageId, runId, ArtifactDecompositionBatch.STATUS_RUNNING, null);
        existingBatch.setIdempotencyKey("artifact-decomposition-batch:existing");
        existingBatch.setQueuedRuns(1);
        ArtifactDecompositionBatchRun item = batchRun(batchId, templateId, runId, 0, ArtifactRun.STATUS_QUEUED, null);
        ArtifactRun run = domainRun(runId, templateId, ArtifactRun.STATUS_QUEUED);

        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("qa-lead"));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(page));
        when(templateRepository.findAllById(ArgumentMatchers.<Iterable<UUID>>any())).thenReturn(Flux.just(template));
        when(batchRepository.findFirstByIdempotencyKeyOrderByCreatedAtDesc(any(String.class))).thenReturn(Mono.just(existingBatch));
        when(batchRepository.findById(batchId)).thenReturn(Mono.just(existingBatch));
        when(batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId)).thenReturn(Flux.just(item));
        when(runRepository.findAllById(ArgumentMatchers.<Iterable<UUID>>any())).thenReturn(Flux.just(run));

        StepVerifier.create(service.startBatch(new StartArtifactDecompositionBatchRequest(
                        pageId,
                        List.of(templateId),
                        Map.of()
                )))
                .assertNext(batch -> {
                    assertThat(batch.id()).isEqualTo(batchId);
                    assertThat(batch.items()).hasSize(1);
                    assertThat(batch.runIds()).containsExactly(runId);
                })
                .verifyComplete();

        verify(orchestratorService, times(0)).enqueuePreview(any(UUID.class), any(ArtifactRunPreviewRequest.class));
        verify(batchRepository, times(0)).save(any(ArtifactDecompositionBatch.class));
        verify(batchRunRepository, times(0)).save(any(ArtifactDecompositionBatchRun.class));
    }

    @Test
    void getBatchRefreshesStatusAndCompletedAtWhenRunFinishes() {
        UUID batchId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID templateId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID decompositionRunId = UUID.randomUUID();
        ArtifactDecompositionBatch batch = batch(batchId, pageId, runId, ArtifactDecompositionBatch.STATUS_RUNNING, null);
        batch.setRunningRuns(1);
        ArtifactRun run = domainRun(runId, templateId, ArtifactRun.STATUS_PREVIEW_READY);
        OffsetDateTime runStartedAt = OffsetDateTime.now().minusSeconds(75);
        run.setCreatedAt(runStartedAt.minusSeconds(15));
        run.setStartedAt(runStartedAt);
        run.setCompletedAt(runStartedAt.plusSeconds(45));
        run.setDecompositionRunIdsJson(jsonMapper.toJson(List.of(decompositionRunId.toString())));
        ArtifactDecompositionBatchRun item = batchRun(batchId, templateId, runId, 0, ArtifactRun.STATUS_RUNNING, null);
        item.setUpdatedAt(runStartedAt.plusSeconds(10));

        when(batchRepository.findById(batchId)).thenReturn(Mono.just(batch));
        when(batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId)).thenReturn(Flux.just(item));
        when(runRepository.findAllById(ArgumentMatchers.<Iterable<UUID>>any())).thenReturn(Flux.just(run));
        when(batchRepository.save(any(ArtifactDecompositionBatch.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(batchRunRepository.save(any(ArtifactDecompositionBatchRun.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.getBatch(batchId))
                .assertNext(dto -> {
                    assertThat(dto.status()).isEqualTo(ArtifactDecompositionBatch.STATUS_COMPLETED);
                    assertThat(dto.totalRuns()).isEqualTo(1);
                    assertThat(dto.runningRuns()).isZero();
                    assertThat(dto.previewReadyRuns()).isEqualTo(1);
                    assertThat(dto.items()).hasSize(1);
                    assertThat(dto.items().get(0).status()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
                    assertThat(dto.decompositionRunId()).isEqualTo(decompositionRunId);
                    assertThat(dto.completedRuns()).isEqualTo(1);
                    assertThat(dto.progressPercent()).isEqualTo(100);
                    assertThat(dto.activityLabel()).contains("1/1");
                    assertThat(dto.elapsedSeconds()).isNotNegative();
                    assertThat(dto.lastActivityAt()).isNotNull();
                    assertThat(dto.stale()).isFalse();
                    assertThat(dto.staleSeconds()).isNull();
                    assertThat(dto.stageTimings()).hasSize(4);
                    var queueTiming = dto.stageTimings().stream()
                            .filter(timing -> "ARTIFACT_QUEUE".equals(timing.stage()))
                            .findFirst()
                            .orElseThrow();
                    assertThat(queueTiming.startedAt()).isNotNull();
                    assertThat(queueTiming.completedAt()).isAfterOrEqualTo(queueTiming.startedAt());
                    assertThat(dto.templateTimings()).hasSize(1);
                    assertThat(dto.templateTimings().get(0).templateKey()).isEqualTo("table-description-page");
                    assertThat(dto.templateTimings().get(0).durationSeconds()).isEqualTo(45L);
                    assertThat(dto.averageRunSeconds()).isEqualTo(45L);
                    assertThat(dto.maxRunSeconds()).isEqualTo(45L);
                    assertThat(dto.options())
                            .containsEntry("decompositionRunId", decompositionRunId.toString())
                            .containsEntry("forceDecomposition", false)
                            .containsEntry("decompositionReusePolicy", "BATCH_SHARED");
                    assertThat(dto.completedAt()).isNotNull();
                })
                .verifyComplete();

        verify(batchRepository, times(1)).save(any(ArtifactDecompositionBatch.class));
        verify(batchRunRepository, times(1)).save(any(ArtifactDecompositionBatchRun.class));
    }

    @Test
    void getBatchPreservesRunningSourcePrepareBeforeItemsMaterialize() {
        UUID batchId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID firstTemplateId = UUID.randomUUID();
        UUID secondTemplateId = UUID.randomUUID();
        ArtifactDecompositionBatch batch = batch(batchId, pageId, null, ArtifactDecompositionBatch.STATUS_RUNNING, null);
        batch.setOptionsJson(jsonMapper.toJson(Map.of(
                "batchMode", "ARTIFACT_DECOMPOSITION",
                "pipelineStage", "SOURCE_PREPARE"
        )));
        ArtifactDecompositionBatchRun firstItem = batchRun(batchId, firstTemplateId, null, 0, ArtifactRun.STATUS_QUEUED, null);
        ArtifactDecompositionBatchRun secondItem = batchRun(batchId, secondTemplateId, null, 1, ArtifactRun.STATUS_QUEUED, null);

        when(batchRepository.findById(batchId)).thenReturn(Mono.just(batch));
        when(batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId)).thenReturn(Flux.just(firstItem, secondItem));
        when(batchRepository.save(any(ArtifactDecompositionBatch.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.getBatch(batchId))
                .assertNext(dto -> {
                    assertThat(dto.status()).isEqualTo(ArtifactDecompositionBatch.STATUS_RUNNING);
                    assertThat(dto.stage()).isEqualTo("SOURCE_PREPARE");
                    assertThat(dto.queuedRuns()).isEqualTo(2);
                    assertThat(dto.runIds()).isEmpty();
                    assertThat(dto.completedRuns()).isZero();
                    assertThat(dto.progressPercent()).isZero();
                    assertThat(dto.activeTemplateName()).isEqualTo("Table description");
                    assertThat(dto.activityLabel()).contains("Подготовка источника");
                    assertThat(dto.completedAt()).isNull();
                })
                .verifyComplete();

        ArgumentCaptor<ArtifactDecompositionBatch> batchCaptor = ArgumentCaptor.forClass(ArtifactDecompositionBatch.class);
        verify(batchRepository, times(1)).save(batchCaptor.capture());
        assertThat(batchCaptor.getValue().getStatus()).isEqualTo(ArtifactDecompositionBatch.STATUS_RUNNING);
    }

    @Test
    void getBatchDoesNotSaveWhenStateIsAlreadyCurrent() {
        UUID batchId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID templateId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        OffsetDateTime completedAt = OffsetDateTime.now().minusMinutes(1);
        ArtifactDecompositionBatch batch = batch(batchId, pageId, runId, ArtifactDecompositionBatch.STATUS_COMPLETED, completedAt);
        batch.setPreviewReadyRuns(1);
        ArtifactRun run = domainRun(runId, templateId, ArtifactRun.STATUS_PREVIEW_READY);
        ArtifactDecompositionBatchRun item = batchRun(batchId, templateId, runId, 0, ArtifactRun.STATUS_PREVIEW_READY, null);

        when(batchRepository.findById(batchId)).thenReturn(Mono.just(batch));
        when(batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId)).thenReturn(Flux.just(item));
        when(runRepository.findAllById(ArgumentMatchers.<Iterable<UUID>>any())).thenReturn(Flux.just(run));

        StepVerifier.create(service.getBatch(batchId))
                .assertNext(dto -> {
                    assertThat(dto.status()).isEqualTo(ArtifactDecompositionBatch.STATUS_COMPLETED);
                    assertThat(dto.previewReadyRuns()).isEqualTo(1);
                    assertThat(dto.completedAt()).isEqualTo(completedAt);
                })
                .verifyComplete();

        verify(batchRepository, times(0)).save(any(ArtifactDecompositionBatch.class));
        verify(batchRunRepository, times(0)).save(any(ArtifactDecompositionBatchRun.class));
    }

    @Test
    void refreshBatchesForRunUpdatesMaterializedItemAndAggregateCounts() {
        UUID batchId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID templateId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        ArtifactDecompositionBatch batch = batch(batchId, pageId, runId, ArtifactDecompositionBatch.STATUS_RUNNING, null);
        batch.setQueuedRuns(1);
        ArtifactDecompositionBatchRun item = batchRun(batchId, templateId, runId, 0, ArtifactRun.STATUS_QUEUED, null);
        ArtifactRun completedRun = domainRun(runId, templateId, ArtifactRun.STATUS_PREVIEW_READY);

        when(runRepository.findById(runId)).thenReturn(Mono.just(completedRun));
        when(batchRunRepository.findByRunId(runId)).thenReturn(Flux.just(item));
        when(batchRunRepository.save(any(ArtifactDecompositionBatchRun.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(batchRepository.findById(batchId)).thenReturn(Mono.just(batch));
        when(batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId)).thenReturn(Flux.just(item));
        when(batchRepository.save(any(ArtifactDecompositionBatch.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.refreshBatchesForRun(runId))
                .verifyComplete();

        ArgumentCaptor<ArtifactDecompositionBatchRun> itemCaptor = ArgumentCaptor.forClass(ArtifactDecompositionBatchRun.class);
        verify(batchRunRepository, times(1)).save(itemCaptor.capture());
        assertThat(itemCaptor.getValue().getStatus()).isEqualTo(ArtifactRun.STATUS_PREVIEW_READY);
        assertThat(itemCaptor.getValue().getErrorMessage()).isNull();

        ArgumentCaptor<ArtifactDecompositionBatch> batchCaptor = ArgumentCaptor.forClass(ArtifactDecompositionBatch.class);
        verify(batchRepository, times(1)).save(batchCaptor.capture());
        ArtifactDecompositionBatch savedBatch = batchCaptor.getValue();
        assertThat(savedBatch.getStatus()).isEqualTo(ArtifactDecompositionBatch.STATUS_COMPLETED);
        assertThat(savedBatch.getQueuedRuns()).isZero();
        assertThat(savedBatch.getPreviewReadyRuns()).isEqualTo(1);
        assertThat(savedBatch.getCompletedAt()).isNotNull();
    }

    @Test
    void cancelBatchCancelsQueuedRunsWithoutArtifact() {
        UUID batchId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID templateId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        ArtifactDecompositionBatch batch = batch(batchId, pageId, runId, ArtifactDecompositionBatch.STATUS_RUNNING, null);
        batch.setQueuedRuns(1);
        ArtifactDecompositionBatchRun item = batchRun(batchId, templateId, runId, 0, ArtifactRun.STATUS_QUEUED, null);
        ArtifactRun run = domainRun(runId, templateId, ArtifactRun.STATUS_QUEUED);
        run.setCompletedAt(null);

        when(batchRepository.findById(batchId)).thenReturn(Mono.just(batch));
        when(batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId)).thenReturn(Flux.just(item));
        when(runRepository.findById(runId)).thenReturn(Mono.just(run));
        when(runRepository.save(any(ArtifactRun.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(runEventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(batchRunRepository.save(any(ArtifactDecompositionBatchRun.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(batchRepository.save(any(ArtifactDecompositionBatch.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(runRepository.findAllById(ArgumentMatchers.<Iterable<UUID>>any())).thenReturn(Flux.just(run));

        StepVerifier.create(service.cancelBatch(batchId))
                .assertNext(dto -> {
                    assertThat(dto.status()).isEqualTo(ArtifactDecompositionBatch.STATUS_CANCELLED);
                    assertThat(dto.cancelledRuns()).isEqualTo(1);
                    assertThat(dto.items()).hasSize(1);
                    assertThat(dto.items().get(0).status()).isEqualTo(ArtifactRun.STATUS_CANCELLED);
                    assertThat(dto.items().get(0).errorMessage()).contains("Отменено");
                })
                .verifyComplete();

        verify(runRepository, times(1)).save(any(ArtifactRun.class));
        verify(runEventRepository, times(1)).save(any(ArtifactRunEvent.class));
        verify(batchRunRepository, times(1)).save(any(ArtifactDecompositionBatchRun.class));
    }

    @Test
    void resumeBatchReturnsFailedRunsToQueue() {
        UUID batchId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UUID templateId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        ArtifactDecompositionBatch batch = batch(batchId, pageId, runId, ArtifactDecompositionBatch.STATUS_COMPLETED_WITH_ERRORS, OffsetDateTime.now());
        batch.setFailedRuns(1);
        ArtifactDecompositionBatchRun item = batchRun(batchId, templateId, runId, 0, ArtifactRun.STATUS_FAILED, "LLM limit");
        ArtifactRun failedRun = domainRun(runId, templateId, ArtifactRun.STATUS_FAILED);
        failedRun.setErrorMessage("LLM limit");
        ArtifactRun queuedRun = domainRun(runId, templateId, ArtifactRun.STATUS_QUEUED);
        queuedRun.setCompletedAt(null);
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Source")
                .sourceContentHash("hash-1")
                .build();

        when(batchRepository.findById(batchId)).thenReturn(Mono.just(batch));
        when(batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId)).thenReturn(Flux.just(item));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(page));
        when(runRepository.findById(runId)).thenReturn(Mono.just(failedRun));
        when(orchestratorService.resume(runId)).thenReturn(Mono.just(run(runId, templateId, "TABLE_DESCRIPTION_PAGE")));
        when(runEventRepository.save(any(ArtifactRunEvent.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(batchRunRepository.save(any(ArtifactDecompositionBatchRun.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(batchRepository.save(any(ArtifactDecompositionBatch.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(runRepository.findAllById(ArgumentMatchers.<Iterable<UUID>>any())).thenReturn(Flux.just(queuedRun));

        StepVerifier.create(service.resumeBatch(batchId))
                .assertNext(dto -> {
                    assertThat(dto.status()).isEqualTo(ArtifactDecompositionBatch.STATUS_RUNNING);
                    assertThat(dto.queuedRuns()).isEqualTo(1);
                    assertThat(dto.failedRuns()).isZero();
                    assertThat(dto.items()).hasSize(1);
                    assertThat(dto.items().get(0).status()).isEqualTo(ArtifactRun.STATUS_QUEUED);
                    assertThat(dto.items().get(0).errorMessage()).isNull();
                })
                .verifyComplete();

        verify(orchestratorService, times(1)).resume(runId);
        verify(runEventRepository, times(1)).save(any(ArtifactRunEvent.class));
    }

    private AgentTemplate template(UUID id, String key, String artifactType) {
        return AgentTemplate.builder()
                .id(id)
                .key(key)
                .name(key)
                .artifactType(artifactType)
                .enabled(true)
                .build();
    }

    private KnowledgeDecompositionPreviewResponse decompositionPreview(UUID runId) {
        KnowledgeDecompositionRun run = KnowledgeDecompositionRun.builder()
                .id(runId)
                .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE)
                .runMode(KnowledgeDecompositionRun.RUN_MODE_PREVIEW)
                .previewOnly(true)
                .status(KnowledgeDecompositionRun.STATUS_COMPLETED)
                .requestedBy("qa-lead")
                .qualityStatus(KnowledgeDecompositionRun.QUALITY_PASS)
                .qualityScore(1.0)
                .build();
        return new KnowledgeDecompositionPreviewResponse(
                KnowledgeDecompositionRunDto.from(run),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of()
        );
    }

    private ArtifactRunDto run(UUID id, UUID templateId, String artifactType) {
        return new ArtifactRunDto(
                id,
                templateId,
                artifactType,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                ArtifactRun.STATUS_QUEUED,
                null,
                null,
                0L,
                0L,
                null,
                null,
                null,
                null,
                "qa-lead",
                null,
                null
        );
    }

    private ArtifactDecompositionBatch batch(UUID id, UUID pageId, UUID runId, String status, OffsetDateTime completedAt) {
        return ArtifactDecompositionBatch.builder()
                .id(id)
                .sourcePageId(pageId)
                .sourcePageTitle("Source")
                .sourceContentHash("hash-1")
                .status(status)
                .totalRuns(1)
                .queuedRuns(0)
                .runningRuns(0)
                .previewReadyRuns(0)
                .needsReviewRuns(0)
                .failedRuns(0)
                .cancelledRuns(0)
                .runIdsJson(jsonMapper.toJson(runId == null ? List.of() : List.of(runId.toString())))
                .optionsJson(jsonMapper.toJson(Map.of()))
                .requestedBy("qa-lead")
                .startedAt(OffsetDateTime.now().minusMinutes(2))
                .completedAt(completedAt)
                .build();
    }

    private ArtifactDecompositionBatchRun batchRun(
            UUID batchId,
            UUID templateId,
            UUID runId,
            int ordinal,
            String status,
            String errorMessage) {

        return ArtifactDecompositionBatchRun.builder()
                .id(UUID.randomUUID())
                .batchId(batchId)
                .templateId(templateId)
                .templateKey("table-description-page")
                .templateName("Table description")
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .ordinal(ordinal)
                .runId(runId)
                .status(status)
                .errorMessage(errorMessage)
                .build();
    }

    private ArtifactRun domainRun(UUID id, UUID templateId, String status) {
        return ArtifactRun.builder()
                .id(id)
                .templateId(templateId)
                .artifactType("TABLE_DESCRIPTION_PAGE")
                .status(status)
                .qualityStatus(ArtifactRun.QUALITY_PASS)
                .qualityScore(0.9)
                .completedAt(OffsetDateTime.now())
                .requestedBy("qa-lead")
                .build();
    }
}
