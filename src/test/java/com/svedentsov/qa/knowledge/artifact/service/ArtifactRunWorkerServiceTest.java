package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.UUID;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ArtifactRunWorkerServiceTest {

    @Mock
    private ArtifactRunPreviewService previewService;

    @Mock
    private ArtifactDecompositionBatchService batchService;

    private ArtifactRunWorkerService service;

    @BeforeEach
    void setUp() {
        service = new ArtifactRunWorkerService(previewService, batchService);
    }

    @Test
    void dispatchOnceProcessesConfiguredBatchAndRefreshesBatchState() {
        UUID firstRunId = UUID.randomUUID();
        UUID secondRunId = UUID.randomUUID();
        ReflectionTestUtils.setField(service, "batchSize", 3);
        when(batchService.dispatchQueuedBatchStages(3)).thenReturn(Mono.just(1L));
        when(previewService.executeQueuedRuns(3, 2)).thenReturn(Flux.just(response(firstRunId), response(secondRunId)));
        when(batchService.refreshBatchesForRun(firstRunId)).thenReturn(Mono.empty());
        when(batchService.refreshBatchesForRun(secondRunId)).thenReturn(Mono.empty());

        StepVerifier.create(service.dispatchOnce())
                .expectNext(2L)
                .verifyComplete();

        verify(batchService).dispatchQueuedBatchStages(3);
        verify(previewService).executeQueuedRuns(3, 2);
        verify(batchService).refreshBatchesForRun(firstRunId);
        verify(batchService).refreshBatchesForRun(secondRunId);
    }

    @Test
    void dispatchOnceStillCountsRunWhenBatchRefreshFails() {
        UUID runId = UUID.randomUUID();
        ReflectionTestUtils.setField(service, "batchSize", 1);
        when(batchService.dispatchQueuedBatchStages(1)).thenReturn(Mono.just(0L));
        when(previewService.executeQueuedRuns(1, 1)).thenReturn(Flux.just(response(runId)));
        when(batchService.refreshBatchesForRun(runId)).thenReturn(Mono.error(new IllegalStateException("stale batch")));

        StepVerifier.create(service.dispatchOnce())
                .expectNext(1L)
                .verifyComplete();

        verify(batchService).dispatchQueuedBatchStages(1);
        verify(previewService).executeQueuedRuns(1, 1);
        verify(batchService).refreshBatchesForRun(runId);
    }

    @Test
    void dispatchOnceSkipsWhenPreviousDispatchIsStillRunning() {
        ReflectionTestUtils.setField(service, "batchSize", 2);
        when(batchService.dispatchQueuedBatchStages(2)).thenReturn(Mono.just(0L));
        when(previewService.executeQueuedRuns(2, 2)).thenReturn(Flux.never());

        Disposable runningDispatch = service.dispatchOnce().subscribe();
        try {
            StepVerifier.create(service.dispatchOnce())
                    .expectNext(0L)
                    .verifyComplete();
        } finally {
            runningDispatch.dispose();
        }

        verify(batchService).dispatchQueuedBatchStages(2);
        verify(previewService).executeQueuedRuns(2, 2);
    }

    @Test
    void recoverStaleRunsOnceRefreshesRecoveredBatchState() {
        UUID runId = UUID.randomUUID();
        ReflectionTestUtils.setField(service, "staleRecoveryTimeoutMs", 120_000L);
        ReflectionTestUtils.setField(service, "staleRecoveryBatchSize", 2);
        when(previewService.recoverStaleRunningRuns(any(Duration.class), eq(2)))
                .thenReturn(Flux.just(ArtifactRun.builder().id(runId).status(ArtifactRun.STATUS_FAILED).build()));
        when(batchService.refreshBatchesForRun(runId)).thenReturn(Mono.empty());

        StepVerifier.create(service.recoverStaleRunsOnce())
                .expectNext(1L)
                .verifyComplete();

        verify(previewService).recoverStaleRunningRuns(any(Duration.class), eq(2));
        verify(batchService).refreshBatchesForRun(runId);
    }

    @Test
    void settingsExposeEffectiveWorkerLimitsAndRecoveryState() {
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "batchSize", 0);
        ReflectionTestUtils.setField(service, "stageDispatchSize", 4);
        ReflectionTestUtils.setField(service, "runFetchSize", 5);
        ReflectionTestUtils.setField(service, "runConcurrency", 3);
        ReflectionTestUtils.setField(service, "pollDelayMs", 2500L);
        ReflectionTestUtils.setField(service, "staleRecoveryEnabled", true);
        ReflectionTestUtils.setField(service, "staleRecoveryTimeoutMs", 30_000L);
        ReflectionTestUtils.setField(service, "staleRecoveryDelayMs", 45_000L);
        ReflectionTestUtils.setField(service, "staleRecoveryBatchSize", 6);

        StepVerifier.create(service.settings())
                .assertNext(settings -> {
                    assertThat(settings.enabled()).isTrue();
                    assertThat(settings.legacyBatchSize()).isEqualTo(1);
                    assertThat(settings.configuredStageDispatchSize()).isEqualTo(4);
                    assertThat(settings.effectiveStageDispatchSize()).isEqualTo(4);
                    assertThat(settings.configuredRunFetchSize()).isEqualTo(5);
                    assertThat(settings.effectiveRunFetchSize()).isEqualTo(5);
                    assertThat(settings.configuredRunConcurrency()).isEqualTo(3);
                    assertThat(settings.effectiveRunConcurrency()).isEqualTo(3);
                    assertThat(settings.pollDelayMs()).isEqualTo(2500L);
                    assertThat(settings.staleRecoveryEnabled()).isTrue();
                    assertThat(settings.staleRecoveryTimeoutMs()).isEqualTo(60_000L);
                    assertThat(settings.staleRecoveryTimeoutSeconds()).isEqualTo(60L);
                    assertThat(settings.staleRecoveryDelayMs()).isEqualTo(45_000L);
                    assertThat(settings.staleRecoveryBatchSize()).isEqualTo(6);
                    assertThat(settings.dispatchInProgress()).isFalse();
                    assertThat(settings.recoveryInProgress()).isFalse();
                })
                .verifyComplete();
    }

    private ArtifactRunPreviewResponse response(UUID runId) {
        return new ArtifactRunPreviewResponse(
                new ArtifactRunDto(
                        runId,
                        UUID.randomUUID(),
                        "TABLE_DESCRIPTION_PAGE",
                        null,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        Map.of(),
                        Map.of(),
                        "PREVIEW_READY",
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
                ),
                null,
                List.of(),
                List.of(),
                List.of()
        );
    }
}
