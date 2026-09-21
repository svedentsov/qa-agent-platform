package com.svedentsov.qa.pushquality.evaluatorquality.application;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGoldenNativeWorkerProcessorTerminalizationTest {

    @Test
    void aNewParentFenceReclaimsTheSameExpiredStageBeforeContinuingWorkerWork() {
        var worker = mock(PushGoldenNativeWorkerPort.class);
        var stages = mock(PushGoldenNativeStageWorkflow.class);
        var lease = new PushGoldenInferencePort.Lease(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            "reclaim-test", UUID.randomUUID(), 2);
        var work = new PushGoldenNativeWorkerPort.Work(lease, UUID.randomUUID(), null);
        var expired = new PushGoldenPipelineStageStatePort.Attempt(
            lease.runId(), lease.projectId(), work.goldenDatasetId(), "STAGE", PushGoldenPipelineStageStatePort.Stage.SOURCE,
            1, PushGoldenPipelineStageStatePort.State.IN_FLIGHT, "0".repeat(64), "1".repeat(64), null, null,
            "expired-owner", UUID.randomUUID(), 1L, Instant.now().minusSeconds(1), Instant.now().minusSeconds(2),
            2, Instant.now().minusSeconds(1), null
        );
        when(worker.reconcileTerminalParents()).thenReturn(Mono.empty());
        when(worker.claimNext(anyString(), any())).thenReturn(Mono.just(work));
        when(worker.renewAndProject(eq(work), any())).thenReturn(Mono.empty());
        when(worker.defer(eq(work), any(), any())).thenReturn(Mono.empty());
        when(worker.finishNativeRun(work)).thenReturn(Mono.empty());
        when(stages.advance(work)).thenReturn(Mono.just(PushGoldenNativeStageWorkflow.Outcome.progressed()));
        var stageStates = mock(PushGoldenPipelineStageStatePort.class);
        when(stageStates.heartbeat(any(), any())).thenReturn(Mono.empty());
        when(stageStates.history(eq(lease), eq(work.goldenDatasetId()))).thenReturn(Flux.just(expired))
            .thenReturn(Flux.empty());
        when(stageStates.reclaimExpired(eq(lease), eq(work.goldenDatasetId()),
            eq(PushGoldenPipelineStageStatePort.Stage.SOURCE), eq(1))).thenReturn(Mono.just(expired));

        var processor = new PushGoldenNativeWorkerProcessor(worker, stageStates, stages, "reclaim-test",
            Duration.ofSeconds(90), Duration.ofSeconds(10));

        assertThat(processor.processNext().block(Duration.ofSeconds(5))).isTrue();
        verify(stageStates).reclaimExpired(lease, work.goldenDatasetId(),
            PushGoldenPipelineStageStatePort.Stage.SOURCE, 1);
    }

    @Test
    void deferredTechnicalFailureStillLetsTheFencedOwnerAttemptParentFinalization() {
        var worker = mock(PushGoldenNativeWorkerPort.class);
        var stages = mock(PushGoldenNativeStageWorkflow.class);
        var work = new PushGoldenNativeWorkerPort.Work(
            new PushGoldenInferencePort.Lease(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "terminalization-test", UUID.randomUUID(), 1),
            UUID.randomUUID(), null);
        when(worker.reconcileTerminalParents()).thenReturn(Mono.empty());
        when(worker.claimNext(anyString(), any())).thenReturn(Mono.just(work));
        when(worker.renewAndProject(eq(work), any())).thenReturn(Mono.empty());
        when(stages.advance(work)).thenReturn(Mono.error(new IllegalStateException("technical failure")));
        when(worker.defer(eq(work), eq("GOLDEN_NATIVE_ILLEGAL_STATE_EXCEPTION"), eq(Duration.ofSeconds(30))))
            .thenReturn(Mono.empty());
        when(worker.finishNativeRun(work)).thenReturn(Mono.empty());
        var stageStates = mock(PushGoldenPipelineStageStatePort.class);
        when(stageStates.heartbeat(any(), any())).thenReturn(Mono.empty());
        when(stageStates.history(any(), any())).thenReturn(Flux.empty());

        var processor = new PushGoldenNativeWorkerProcessor(worker, stageStates, stages, "terminalization-test",
            Duration.ofSeconds(90), Duration.ofSeconds(10));

        assertThat(processor.processNext().block(Duration.ofSeconds(5))).isFalse();

        var order = inOrder(worker);
        order.verify(worker).reconcileTerminalParents();
        order.verify(worker).claimNext("terminalization-test", Duration.ofSeconds(90));
        order.verify(worker).defer(eq(work), eq("GOLDEN_NATIVE_ILLEGAL_STATE_EXCEPTION"), eq(Duration.ofSeconds(30)));
        order.verify(worker).finishNativeRun(work);
    }

    @Test
    void evidenceBackedTerminalStageFailureDoesNotEnterGenericRetry() {
        var worker = mock(PushGoldenNativeWorkerPort.class);
        var stages = mock(PushGoldenNativeStageWorkflow.class);
        var work = new PushGoldenNativeWorkerPort.Work(
            new PushGoldenInferencePort.Lease(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "terminal-stage-test", UUID.randomUUID(), 1), UUID.randomUUID(), null);
        var stageStates = mock(PushGoldenPipelineStageStatePort.class);
        when(worker.reconcileTerminalParents()).thenReturn(Mono.empty());
        when(worker.claimNext(anyString(), any())).thenReturn(Mono.just(work));
        when(worker.renewAndProject(eq(work), any())).thenReturn(Mono.empty());
        when(stageStates.heartbeat(any(), any())).thenReturn(Mono.empty());
        when(stageStates.history(any(), any())).thenReturn(Flux.empty());
        when(stages.advance(work)).thenReturn(Mono.just(PushGoldenNativeStageWorkflow.Outcome.terminal(
            PushGoldenPipelineStageStatePort.Stage.READINESS, "GOLDEN_MAXIMUM_INDEPENDENT_EVIDENCE_EXHAUSTED"
        )));
        when(worker.terminalizeStage(work, PushGoldenPipelineStageStatePort.Stage.READINESS,
            "GOLDEN_MAXIMUM_INDEPENDENT_EVIDENCE_EXHAUSTED")).thenReturn(Mono.empty());
        when(worker.finishNativeRun(work)).thenReturn(Mono.empty());

        var processor = new PushGoldenNativeWorkerProcessor(worker, stageStates, stages, "terminal-stage-test",
            Duration.ofSeconds(90), Duration.ofSeconds(10));

        assertThat(processor.processNext().block(Duration.ofSeconds(5))).isTrue();
        verify(worker).terminalizeStage(work, PushGoldenPipelineStageStatePort.Stage.READINESS,
            "GOLDEN_MAXIMUM_INDEPENDENT_EVIDENCE_EXHAUSTED");
        verify(worker, never()).defer(eq(work), any(), any());
        verify(worker).finishNativeRun(work);
    }
}
