package com.svedentsov.qa.pushquality.evaluatorquality.application;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGoldenNativeStageWorkflowTest {

    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID PROGRAM = UUID.randomUUID();
    private static final UUID RUN = UUID.randomUUID();
    private static final UUID DATASET = UUID.randomUUID();
    private static final UUID WAVE = UUID.randomUUID();
    private static final PushGoldenInferencePort.Lease LEASE = new PushGoldenInferencePort.Lease(
        PROJECT, PROGRAM, RUN, "stage-workflow-test", UUID.randomUUID(), 2
    );
    private static final PushGoldenNativeWorkerPort.Work WORK = new PushGoldenNativeWorkerPort.Work(LEASE, DATASET, null);

    @Test
    void reconcilesReadyWaveIntoAnnotationWithoutRecreatingWork() {
        var states = mock(PushGoldenPipelineStageStatePort.class);
        var evidence = mock(PushGoldenPipelineStageEvidencePort.class);
        var reviews = mock(PushGoldenReviewWaveCoordinator.class);
        var bootstrap = mock(PushGoldenNativeWaveBootstrap.class);
        var workflow = workflow(states, evidence, reviews, bootstrap);
        var annotation = attempt(PushGoldenPipelineStageStatePort.Stage.ANNOTATION,
            PushGoldenPipelineStageStatePort.State.IN_FLIGHT, null);

        when(states.history(LEASE, DATASET)).thenReturn(Flux.just(succeeded(PushGoldenPipelineStageStatePort.Stage.IMPORT)));
        when(states.start(eq(LEASE), eq(DATASET), eq(PushGoldenPipelineStageStatePort.Stage.ANNOTATION), anyString()))
            .thenReturn(Mono.just(annotation));
        when(evidence.dataset(LEASE, DATASET)).thenReturn(Mono.just(ready()));
        when(states.succeed(eq(LEASE), eq(DATASET), eq(PushGoldenPipelineStageStatePort.Stage.ANNOTATION), eq(1), anyString()))
            .thenReturn(Mono.just(succeeded(PushGoldenPipelineStageStatePort.Stage.ANNOTATION)));

        var outcome = workflow.advance(WORK).block();

        assertThat(outcome).isEqualTo(PushGoldenNativeStageWorkflow.Outcome.progressed());
        verify(bootstrap, never()).initialize(any());
        verify(reviews, never()).drain(any(), any());
        verify(states).succeed(eq(LEASE), eq(DATASET), eq(PushGoldenPipelineStageStatePort.Stage.ANNOTATION), eq(1), anyString());
    }

    @Test
    void completesOnlyTheControlStageWhenTheNativeControlWasHandedToTheSuccessor() {
        var states = mock(PushGoldenPipelineStageStatePort.class);
        var evidence = mock(PushGoldenPipelineStageEvidencePort.class);
        var controls = mock(PushGoldenNativeControlService.class);
        var workflow = workflow(states, evidence, mock(PushGoldenReviewWaveCoordinator.class),
            mock(PushGoldenNativeWaveBootstrap.class), controls);
        List<PushGoldenPipelineStageStatePort.Attempt> completed = List.of(
            succeeded(PushGoldenPipelineStageStatePort.Stage.SOURCE),
            succeeded(PushGoldenPipelineStageStatePort.Stage.IMPORT),
            succeeded(PushGoldenPipelineStageStatePort.Stage.ANNOTATION),
            succeeded(PushGoldenPipelineStageStatePort.Stage.ADJUDICATION),
            succeeded(PushGoldenPipelineStageStatePort.Stage.READINESS),
            succeeded(PushGoldenPipelineStageStatePort.Stage.MATERIALIZE)
        );
        var control = attempt(PushGoldenPipelineStageStatePort.Stage.CONTROL,
            PushGoldenPipelineStageStatePort.State.IN_FLIGHT, null);

        when(states.history(LEASE, DATASET)).thenReturn(Flux.fromIterable(completed));
        when(states.start(eq(LEASE), eq(DATASET), any(), anyString())).thenAnswer(call -> {
            var stage = call.getArgument(2, PushGoldenPipelineStageStatePort.Stage.class);
            return Mono.just(stage == PushGoldenPipelineStageStatePort.Stage.CONTROL
                ? control : succeeded(stage));
        });
        when(controls.drain(WORK)).thenReturn(Mono.just(PushGoldenNativeControlService.Disposition.WAITING));
        when(evidence.control(LEASE, DATASET)).thenReturn(Mono.just(new PushGoldenPipelineStageEvidencePort.ControlProgress(
            UUID.randomUUID(), "RUNNING", null, UUID.randomUUID(), "COMPLETED", UUID.randomUUID(),
            "CONTROL_RUNNING", null, null, null
        )));
        when(states.succeed(eq(LEASE), eq(DATASET), eq(PushGoldenPipelineStageStatePort.Stage.CONTROL), eq(1), anyString()))
            .thenReturn(Mono.just(succeeded(PushGoldenPipelineStageStatePort.Stage.CONTROL)));

        var outcome = workflow.advance(WORK).block();

        assertThat(outcome).isEqualTo(PushGoldenNativeStageWorkflow.Outcome.progressed());
        verify(controls).drain(WORK);
        verify(states).succeed(eq(LEASE), eq(DATASET), eq(PushGoldenPipelineStageStatePort.Stage.CONTROL), eq(1), anyString());
        verify(states, never()).start(eq(LEASE), eq(DATASET), eq(PushGoldenPipelineStageStatePort.Stage.DECISION), anyString());
    }

    @Test
    void failsControlInsteadOfTrustingAStaleSuccessorWhenNativeControlFailed() {
        var states = mock(PushGoldenPipelineStageStatePort.class);
        var evidence = mock(PushGoldenPipelineStageEvidencePort.class);
        var controls = mock(PushGoldenNativeControlService.class);
        var workflow = workflow(states, evidence, mock(PushGoldenReviewWaveCoordinator.class),
            mock(PushGoldenNativeWaveBootstrap.class), controls);
        List<PushGoldenPipelineStageStatePort.Attempt> completed = List.of(
            succeeded(PushGoldenPipelineStageStatePort.Stage.SOURCE),
            succeeded(PushGoldenPipelineStageStatePort.Stage.IMPORT),
            succeeded(PushGoldenPipelineStageStatePort.Stage.ANNOTATION),
            succeeded(PushGoldenPipelineStageStatePort.Stage.ADJUDICATION),
            succeeded(PushGoldenPipelineStageStatePort.Stage.READINESS),
            succeeded(PushGoldenPipelineStageStatePort.Stage.MATERIALIZE)
        );
        var control = attempt(PushGoldenPipelineStageStatePort.Stage.CONTROL,
            PushGoldenPipelineStageStatePort.State.IN_FLIGHT, null);

        when(states.history(LEASE, DATASET)).thenReturn(Flux.fromIterable(completed));
        when(states.start(eq(LEASE), eq(DATASET), any(), anyString())).thenAnswer(call -> {
            var stage = call.getArgument(2, PushGoldenPipelineStageStatePort.Stage.class);
            return Mono.just(stage == PushGoldenPipelineStageStatePort.Stage.CONTROL
                ? control : succeeded(stage));
        });
        when(controls.drain(WORK)).thenReturn(Mono.just(PushGoldenNativeControlService.Disposition.WAITING));
        when(evidence.control(LEASE, DATASET)).thenReturn(Mono.just(new PushGoldenPipelineStageEvidencePort.ControlProgress(
            UUID.randomUUID(), "FAILED", "GOLDEN_NATIVE_CONTROL_EXECUTION_FAILED", UUID.randomUUID(), "COMPLETED",
            UUID.randomUUID(), "CONTROL_PASSED", "APPROVED", null, "a".repeat(64)
        )));
        when(states.fail(LEASE, DATASET, PushGoldenPipelineStageStatePort.Stage.CONTROL, 1,
            "GOLDEN_NATIVE_CONTROL_EXECUTION_FAILED"))
            .thenReturn(Mono.just(attempt(PushGoldenPipelineStageStatePort.Stage.CONTROL,
                PushGoldenPipelineStageStatePort.State.FAILED, "GOLDEN_NATIVE_CONTROL_EXECUTION_FAILED")));

        var outcome = workflow.advance(WORK).block();

        assertThat(outcome).isEqualTo(PushGoldenNativeStageWorkflow.Outcome.terminal(
            PushGoldenPipelineStageStatePort.Stage.CONTROL, "GOLDEN_NATIVE_CONTROL_EXECUTION_FAILED"
        ));
        verify(states).fail(LEASE, DATASET, PushGoldenPipelineStageStatePort.Stage.CONTROL, 1,
            "GOLDEN_NATIVE_CONTROL_EXECUTION_FAILED");
        verify(states, never()).succeed(eq(LEASE), eq(DATASET), eq(PushGoldenPipelineStageStatePort.Stage.CONTROL), eq(1), anyString());
    }

    @Test
    void terminalizesMaterializeWhenTheCommittedContextCannotBeRead() {
        var states = mock(PushGoldenPipelineStageStatePort.class);
        var evidence = mock(PushGoldenPipelineStageEvidencePort.class);
        var releases = mock(PushGoldenDatasetReleasePort.class);
        var workflow = workflow(states, evidence, mock(PushGoldenReviewWaveCoordinator.class),
            mock(PushGoldenNativeWaveBootstrap.class), mock(PushGoldenNativeControlService.class), releases);
        List<PushGoldenPipelineStageStatePort.Attempt> completed = List.of(
            succeeded(PushGoldenPipelineStageStatePort.Stage.SOURCE),
            succeeded(PushGoldenPipelineStageStatePort.Stage.IMPORT),
            succeeded(PushGoldenPipelineStageStatePort.Stage.ANNOTATION),
            succeeded(PushGoldenPipelineStageStatePort.Stage.ADJUDICATION),
            succeeded(PushGoldenPipelineStageStatePort.Stage.READINESS)
        );
        var materialize = attempt(PushGoldenPipelineStageStatePort.Stage.MATERIALIZE,
            PushGoldenPipelineStageStatePort.State.IN_FLIGHT, null);

        when(states.history(LEASE, DATASET)).thenReturn(Flux.fromIterable(completed));
        when(states.start(eq(LEASE), eq(DATASET), any(), anyString())).thenAnswer(call -> {
            var stage = call.getArgument(2, PushGoldenPipelineStageStatePort.Stage.class);
            return Mono.just(stage == PushGoldenPipelineStageStatePort.Stage.MATERIALIZE
                ? materialize : succeeded(stage));
        });
        when(releases.findContext(PROJECT, DATASET)).thenReturn(Mono.empty());
        when(states.fail(LEASE, DATASET, PushGoldenPipelineStageStatePort.Stage.MATERIALIZE, 1,
            "GOLDEN_PIPELINE_MATERIALIZATION_CONTEXT_MISSING"))
            .thenReturn(Mono.just(attempt(PushGoldenPipelineStageStatePort.Stage.MATERIALIZE,
                PushGoldenPipelineStageStatePort.State.FAILED, "GOLDEN_PIPELINE_MATERIALIZATION_CONTEXT_MISSING")));

        var outcome = workflow.advance(WORK).block();

        assertThat(outcome).isEqualTo(PushGoldenNativeStageWorkflow.Outcome.terminal(
            PushGoldenPipelineStageStatePort.Stage.MATERIALIZE,
            "GOLDEN_PIPELINE_MATERIALIZATION_CONTEXT_MISSING"
        ));
        verify(states).fail(LEASE, DATASET, PushGoldenPipelineStageStatePort.Stage.MATERIALIZE, 1,
            "GOLDEN_PIPELINE_MATERIALIZATION_CONTEXT_MISSING");
    }

    @Test
    void recordsDatasetLocalAnnotationFailureWithoutContinuingToReadiness() {
        var states = mock(PushGoldenPipelineStageStatePort.class);
        var evidence = mock(PushGoldenPipelineStageEvidencePort.class);
        var reviews = mock(PushGoldenReviewWaveCoordinator.class);
        var bootstrap = mock(PushGoldenNativeWaveBootstrap.class);
        var workflow = workflow(states, evidence, reviews, bootstrap);
        var annotation = attempt(PushGoldenPipelineStageStatePort.Stage.ANNOTATION,
            PushGoldenPipelineStageStatePort.State.IN_FLIGHT, null);
        var progress = new PushGoldenReviewWavePort.Progress(
            new PushGoldenReviewWavePort.Configuration(WAVE, DATASET, UUID.randomUUID(), 1, 1),
            "FAILED", "GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT", UUID.randomUUID(), 1, 0, 0, 0, 0, null
        );

        when(states.history(LEASE, DATASET)).thenReturn(Flux.just(succeeded(PushGoldenPipelineStageStatePort.Stage.IMPORT)));
        when(states.start(eq(LEASE), eq(DATASET), eq(PushGoldenPipelineStageStatePort.Stage.ANNOTATION), anyString()))
            .thenReturn(Mono.just(annotation));
        when(evidence.dataset(LEASE, DATASET)).thenReturn(Mono.just(inProgress()));
        when(bootstrap.initialize(WORK)).thenReturn(Mono.just(WAVE));
        when(reviews.drain(LEASE, WAVE)).thenReturn(Mono.just(new PushGoldenReviewWaveCoordinator.Result(
            PushGoldenReviewWaveCoordinator.Disposition.FAILED, progress
        )));
        when(states.fail(LEASE, DATASET, PushGoldenPipelineStageStatePort.Stage.ANNOTATION, 1,
            "GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT"))
            .thenReturn(Mono.just(attempt(PushGoldenPipelineStageStatePort.Stage.ANNOTATION,
                PushGoldenPipelineStageStatePort.State.FAILED, "GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT")));

        var outcome = workflow.advance(WORK).block();

        assertThat(outcome.terminalFailure()).isTrue();
        assertThat(outcome.terminalStage()).isEqualTo(PushGoldenPipelineStageStatePort.Stage.ANNOTATION);
        assertThat(outcome.failureCode()).isEqualTo("GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT");
        verify(states).fail(LEASE, DATASET, PushGoldenPipelineStageStatePort.Stage.ANNOTATION, 1,
            "GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT");
    }

    @Test
    void resumesAnAlreadyPersistedTerminalStageWithoutStartingAnotherAttempt() {
        var states = mock(PushGoldenPipelineStageStatePort.class);
        var workflow = workflow(states, mock(PushGoldenPipelineStageEvidencePort.class),
            mock(PushGoldenReviewWaveCoordinator.class), mock(PushGoldenNativeWaveBootstrap.class));
        when(states.history(LEASE, DATASET)).thenReturn(Flux.just(
            succeeded(PushGoldenPipelineStageStatePort.Stage.IMPORT),
            attempt(PushGoldenPipelineStageStatePort.Stage.ANNOTATION,
                PushGoldenPipelineStageStatePort.State.FAILED, "GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT")
        ));

        var outcome = workflow.advance(WORK).block();

        assertThat(outcome).isEqualTo(PushGoldenNativeStageWorkflow.Outcome.terminal(
            PushGoldenPipelineStageStatePort.Stage.ANNOTATION,
            "GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT"
        ));
        verify(states, never()).start(any(), any(), any(), anyString());
    }

    private static PushGoldenNativeStageWorkflow workflow(
        PushGoldenPipelineStageStatePort states,
        PushGoldenPipelineStageEvidencePort evidence,
        PushGoldenReviewWaveCoordinator reviews,
        PushGoldenNativeWaveBootstrap bootstrap
    ) {
        return workflow(states, evidence, reviews, bootstrap, mock(PushGoldenNativeControlService.class));
    }

    private static PushGoldenNativeStageWorkflow workflow(
        PushGoldenPipelineStageStatePort states,
        PushGoldenPipelineStageEvidencePort evidence,
        PushGoldenReviewWaveCoordinator reviews,
        PushGoldenNativeWaveBootstrap bootstrap,
        PushGoldenNativeControlService controls
    ) {
        return workflow(states, evidence, reviews, bootstrap, controls, mock(PushGoldenDatasetReleasePort.class));
    }

    private static PushGoldenNativeStageWorkflow workflow(
        PushGoldenPipelineStageStatePort states,
        PushGoldenPipelineStageEvidencePort evidence,
        PushGoldenReviewWaveCoordinator reviews,
        PushGoldenNativeWaveBootstrap bootstrap,
        PushGoldenNativeControlService controls,
        PushGoldenDatasetReleasePort releases
    ) {
        return new PushGoldenNativeStageWorkflow(states, evidence, reviews,
            mock(PushGoldenNativeReadinessService.class), bootstrap,
            mock(PushGoldenNativeMaterializationService.class), controls,
            releases);
    }

    private static PushGoldenPipelineStageEvidencePort.DatasetProgress ready() {
        return new PushGoldenPipelineStageEvidencePort.DatasetProgress(
            "RUNNING", null, null, "READY_TO_PUBLISH", "a".repeat(64), WAVE, "READY", "b".repeat(64), 120, 120
        );
    }

    private static PushGoldenPipelineStageEvidencePort.DatasetProgress inProgress() {
        return new PushGoldenPipelineStageEvidencePort.DatasetProgress(
            "RUNNING", null, null, "CORPUS_FROZEN", null, null, null, null, 0, 0
        );
    }

    private static PushGoldenPipelineStageStatePort.Attempt succeeded(PushGoldenPipelineStageStatePort.Stage stage) {
        return attempt(stage, PushGoldenPipelineStageStatePort.State.SUCCEEDED, null);
    }

    private static PushGoldenPipelineStageStatePort.Attempt attempt(
        PushGoldenPipelineStageStatePort.Stage stage,
        PushGoldenPipelineStageStatePort.State state,
        String failureCode
    ) {
        Instant now = Instant.now();
        return new PushGoldenPipelineStageStatePort.Attempt(
            RUN, PROJECT, DATASET, "STAGE", stage, 1, state,
            "1".repeat(64), "2".repeat(64),
            state == PushGoldenPipelineStageStatePort.State.SUCCEEDED ? "3".repeat(64) : null,
            failureCode, "stage-workflow-test", LEASE.fencingToken(), LEASE.fenceGeneration(),
            now.plusSeconds(30), now, 1, now, state == PushGoldenPipelineStageStatePort.State.IN_FLIGHT ? null : now
        );
    }
}
