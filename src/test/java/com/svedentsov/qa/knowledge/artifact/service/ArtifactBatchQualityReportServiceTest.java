package com.svedentsov.qa.knowledge.artifact.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactDecompositionBatch;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactDecompositionBatchRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidationResult;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactDecompositionBatchRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactDecompositionBatchRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunEventRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidationResultRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ArtifactBatchQualityReportServiceTest {

    @Mock
    private ArtifactDecompositionBatchRepository batchRepository;

    @Mock
    private ArtifactDecompositionBatchRunRepository batchRunRepository;

    @Mock
    private ArtifactRunRepository runRepository;

    @Mock
    private ArtifactValidationResultRepository validationResultRepository;

    @Mock
    private ArtifactRunEventRepository runEventRepository;

    private ArtifactBatchQualityReportService service;

    @BeforeEach
    void setUp() {
        service = new ArtifactBatchQualityReportService(
                batchRepository,
                batchRunRepository,
                runRepository,
                validationResultRepository,
                runEventRepository,
                new ArtifactJsonMapper(new ObjectMapper())
        );
    }

    @Test
    void reportIncludesPreviousBatchComparison() {
        UUID sourcePageId = UUID.randomUUID();
        UUID currentBatchId = UUID.randomUUID();
        UUID previousBatchId = UUID.randomUUID();
        UUID currentRunId = UUID.randomUUID();
        UUID previousRunId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        ArtifactDecompositionBatch currentBatch = batch(
                currentBatchId,
                sourcePageId,
                ArtifactDecompositionBatch.STATUS_COMPLETED,
                12,
                10,
                2,
                0,
                now);
        ArtifactDecompositionBatch previousBatch = batch(
                previousBatchId,
                sourcePageId,
                ArtifactDecompositionBatch.STATUS_NEEDS_REVIEW,
                13,
                7,
                5,
                1,
                now.minusHours(1));
        ArtifactDecompositionBatchRun currentItem = item(currentBatchId, currentRunId, "requirements-page", "REQUIREMENTS_PAGE");
        ArtifactDecompositionBatchRun previousItem = item(previousBatchId, previousRunId, "requirements-page", "REQUIREMENTS_PAGE");
        ArtifactRun currentRun = run(currentRunId, "REQUIREMENTS_PAGE", ArtifactRun.STATUS_PREVIEW_READY, 0.8d);
        ArtifactRun previousRun = run(previousRunId, "REQUIREMENTS_PAGE", ArtifactRun.STATUS_NEEDS_REVIEW, 0.6d);

        when(batchRepository.findById(currentBatchId)).thenReturn(Mono.just(currentBatch));
        when(batchRepository.findPreviousBySourcePageId(sourcePageId, currentBatchId, now)).thenReturn(Mono.just(previousBatch));
        when(batchRunRepository.findByBatchIdOrderByOrdinalAsc(currentBatchId)).thenReturn(Flux.just(currentItem));
        when(batchRunRepository.findByBatchIdOrderByOrdinalAsc(previousBatchId)).thenReturn(Flux.just(previousItem));
        when(runRepository.findById(currentRunId)).thenReturn(Mono.just(currentRun));
        when(runRepository.findById(previousRunId)).thenReturn(Mono.just(previousRun));
        when(validationResultRepository.findByRunIdOrderByCreatedAtAsc(currentRunId))
                .thenReturn(Flux.just(validation(currentRunId, "required-fields-validator")));
        when(validationResultRepository.findByRunIdOrderByCreatedAtAsc(previousRunId))
                .thenReturn(Flux.just(validation(previousRunId, "old-validator")));
        when(runEventRepository.findByRunIdAndStageOrderByCreatedAtAsc(any(UUID.class), anyString()))
                .thenReturn(Flux.empty());

        StepVerifier.create(service.report(currentBatchId))
                .assertNext(report -> {
                    assertThat(report.comparison()).isNotNull();
                    assertThat(report.comparison().previousBatchId()).isEqualTo(previousBatchId);
                    assertThat(report.comparison().previewReadyDelta()).isEqualTo(3);
                    assertThat(report.comparison().needsReviewDelta()).isEqualTo(-3);
                    assertThat(report.comparison().failedDelta()).isEqualTo(-1);
                    assertThat(report.comparison().averageQualityScoreDelta()).isEqualTo(0.2d);
                    assertThat(report.comparison().newTopValidators()).containsExactly("required-fields-validator");
                    assertThat(report.comparison().resolvedTopValidators()).containsExactly("old-validator");
                    assertThat(report.recoveryIssues()).isEmpty();
                    assertThat(report.markdown()).contains("Previous batch comparison");
                })
                .verifyComplete();
    }

    @Test
    void reportIncludesStaleRecoveryIssues() {
        UUID sourcePageId = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        ArtifactDecompositionBatch batch = batch(
                batchId,
                sourcePageId,
                ArtifactDecompositionBatch.STATUS_COMPLETED_WITH_ERRORS,
                1,
                0,
                0,
                1,
                now);
        ArtifactDecompositionBatchRun item = item(batchId, runId, "coverage-page", "COVERAGE_PAGE");
        ArtifactRun run = run(runId, "COVERAGE_PAGE", ArtifactRun.STATUS_FAILED, 0.0d);
        run.setErrorMessage("Stale artifact run recovered after 1800 seconds without activity.");

        when(batchRepository.findById(batchId)).thenReturn(Mono.just(batch));
        when(batchRepository.findPreviousBySourcePageId(sourcePageId, batchId, now)).thenReturn(Mono.empty());
        when(batchRunRepository.findByBatchIdOrderByOrdinalAsc(batchId)).thenReturn(Flux.just(item));
        when(runRepository.findById(runId)).thenReturn(Mono.just(run));
        when(validationResultRepository.findByRunIdOrderByCreatedAtAsc(runId)).thenReturn(Flux.empty());
        when(runEventRepository.findByRunIdAndStageOrderByCreatedAtAsc(any(UUID.class), anyString()))
                .thenReturn(Flux.empty());

        StepVerifier.create(service.report(batchId))
                .assertNext(report -> {
                    assertThat(report.recoveryIssues()).hasSize(1);
                    assertThat(report.recoveryIssues().get(0).templateKey()).isEqualTo("coverage-page");
                    assertThat(report.recoveryIssues().get(0).errorMessage()).contains("Stale artifact run recovered");
                    assertThat(report.markdown()).contains("Stuck recovery", "coverage-page");
                })
                .verifyComplete();
    }

    private ArtifactDecompositionBatch batch(
            UUID id,
            UUID sourcePageId,
            String status,
            int totalRuns,
            int previewReadyRuns,
            int needsReviewRuns,
            int failedRuns,
            OffsetDateTime createdAt) {

        return ArtifactDecompositionBatch.builder()
                .id(id)
                .sourcePageId(sourcePageId)
                .sourcePageTitle("Source")
                .status(status)
                .totalRuns(totalRuns)
                .previewReadyRuns(previewReadyRuns)
                .needsReviewRuns(needsReviewRuns)
                .failedRuns(failedRuns)
                .createdAt(createdAt)
                .build();
    }

    private ArtifactDecompositionBatchRun item(UUID batchId, UUID runId, String templateKey, String artifactType) {
        return ArtifactDecompositionBatchRun.builder()
                .id(UUID.randomUUID())
                .batchId(batchId)
                .templateId(UUID.randomUUID())
                .templateKey(templateKey)
                .templateName(templateKey)
                .artifactType(artifactType)
                .ordinal(0)
                .runId(runId)
                .status(ArtifactRun.STATUS_PREVIEW_READY)
                .build();
    }

    private ArtifactRun run(UUID id, String artifactType, String status, double qualityScore) {
        return ArtifactRun.builder()
                .id(id)
                .templateId(UUID.randomUUID())
                .artifactType(artifactType)
                .status(status)
                .qualityScore(qualityScore)
                .build();
    }

    private ArtifactValidationResult validation(UUID runId, String validatorKey) {
        return ArtifactValidationResult.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .validatorKey(validatorKey)
                .status(ArtifactValidationResult.STATUS_FAIL)
                .severity(ArtifactValidationResult.SEVERITY_HIGH)
                .blocking(true)
                .build();
    }
}
