package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.QualityMetrics;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.RunMetrics;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.RunTarget;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.RunStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.TestRun;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.TestRunEvaluatorVersion;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlPort.Control;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlPort.Scope;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGoldenNativeControlCompletionGateTest {
    private static final UUID PROJECT = UUID.fromString("10000000-0000-7000-8000-000000000001");
    private static final UUID PROGRAM = UUID.fromString("10000000-0000-7000-8000-000000000002");
    private static final UUID GOLDEN_DATASET = UUID.fromString("10000000-0000-7000-8000-000000000003");
    private static final UUID CONTROL = UUID.fromString("10000000-0000-7000-8000-000000000004");
    private static final UUID CANDIDATE = UUID.fromString("10000000-0000-7000-8000-000000000005");
    private static final UUID DATASET = UUID.fromString("10000000-0000-7000-8000-000000000006");
    private static final UUID REVISION = UUID.fromString("10000000-0000-7000-8000-000000000007");
    private static final UUID RUN = UUID.fromString("10000000-0000-7000-8000-000000000008");
    private static final UUID PUBLICATION = UUID.fromString("10000000-0000-7000-8000-000000000009");
    private static final UUID EVALUATOR_VERSION = UUID.fromString("10000000-0000-7000-8000-000000000010");
    private static final UUID ACTOR = UUID.fromString("10000000-0000-7000-8000-000000000011");
    private static final Instant NOW = Instant.parse("2026-09-20T15:00:00Z");
    private static final String EVALUATOR = "RULE";
    private static final int ITEM_COUNT = 12;

    @Test
    void partialControlTerminatesBeforePublicationAdmission() {
        Fixture fixture = fixture(run(RunStatus.PARTIAL, ITEM_COUNT - 1, 1, metrics(ITEM_COUNT - 1, 1)));

        StepVerifier.create(fixture.service().advance(fixture.work()))
            .expectNext(PushGoldenNativeControlService.Disposition.FAILED)
            .verifyComplete();

        verify(fixture.controls()).terminal(CONTROL, "GOLDEN_NATIVE_CONTROL_RUN_INCOMPLETE");
        verify(fixture.publications(), never()).admit(any(), any());
    }

    @Test
    void incompleteCompletedControlTerminatesBeforePublicationAdmission() {
        Fixture fixture = fixture(run(RunStatus.COMPLETED, ITEM_COUNT - 1, 0, metrics(ITEM_COUNT - 1, 0)));

        StepVerifier.create(fixture.service().advance(fixture.work()))
            .expectNext(PushGoldenNativeControlService.Disposition.FAILED)
            .verifyComplete();

        verify(fixture.controls()).terminal(CONTROL, "GOLDEN_NATIVE_CONTROL_SCOPE_MISMATCH");
        verify(fixture.publications(), never()).admit(any(), any());
    }

    @Test
    void exactCompletedControlReachesTheSolePublicationPort() {
        Fixture fixture = fixture(run(RunStatus.COMPLETED, ITEM_COUNT, 0, metrics(ITEM_COUNT, 0)));
        when(fixture.publications().admit(eq(fixture.work()), any()))
            .thenReturn(Mono.just(new PushGoldenNativePublicationPort.Publication("CONTROL_RUNNING", null)));

        StepVerifier.create(fixture.service().advance(fixture.work()))
            .expectNext(PushGoldenNativeControlService.Disposition.WAITING)
            .verifyComplete();

        verify(fixture.publications()).admit(eq(fixture.work()), any());
        verify(fixture.controls(), never()).terminal(eq(CONTROL), any());
    }

    private static Fixture fixture(TestRun run) {
        PushGoldenNativeControlPort controls = mock(PushGoldenNativeControlPort.class);
        PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
        PushGoldenNativePublicationPort publications = mock(PushGoldenNativePublicationPort.class);
        var work = new PushGoldenNativeWorkerPort.Work(
            new Lease(PROJECT, PROGRAM, UUID.fromString("10000000-0000-7000-8000-000000000012"),
                "completion-gate", UUID.fromString("10000000-0000-7000-8000-000000000013"), 1),
            GOLDEN_DATASET, null
        );
        Scope scope = new Scope(PROJECT, PROGRAM, GOLDEN_DATASET, PUBLICATION, EVALUATOR_VERSION,
            EVALUATOR, ACTOR, UUID.fromString("10000000-0000-7000-8000-000000000014"),
            "a".repeat(64), "b".repeat(64), null, null, null, null, 12, 3);
        Control control = new Control(CONTROL, DATASET, CANDIDATE, REVISION, RUN, "RUNNING",
            ITEM_COUNT, ITEM_COUNT, 1, null);
        when(controls.inTransaction(eq(work), any())).thenAnswer(call -> {
            @SuppressWarnings("unchecked")
            Supplier<Mono<Object>> action = call.getArgument(1);
            return action.get();
        });
        when(controls.scope(work)).thenReturn(Mono.just(scope));
        when(controls.find(work)).thenReturn(Mono.just(control));
        when(controls.terminal(any(), any())).thenReturn(Mono.empty());
        when(controls.project(work)).thenReturn(Mono.empty());
        when(runs.findRun(PROJECT, RUN)).thenReturn(Mono.just(run));
        var service = new PushGoldenNativeControlService(controls, mock(PushGoldenNativeControlPlanner.class),
            mock(PushGoldenInferencePort.class), mock(PushGoldenInferenceService.class),
            mock(PushGoldenInferenceProtocol.class), mock(PushDatasetPort.class), runs,
            mock(PushDatasetTestRunService.class), mock(PushGoldenDatasetCorpusService.class),
            mock(PushGoldenControlIsolationPort.class), mock(PushGoldenControlIsolationService.class),
            mock(PushGoldenDatasetReleasePort.class), publications, Clock.fixed(NOW, ZoneOffset.UTC));
        return new Fixture(service, controls, publications, work);
    }

    private static TestRun run(RunStatus status, int completed, int failed, RunMetrics metrics) {
        return new TestRun(RUN, PROJECT, DATASET, REVISION, null, null, null, PUBLICATION, null, 1,
            "c".repeat(64), List.of(new TestRunEvaluatorVersion(EVALUATOR, EVALUATOR_VERSION, 1)),
            DatasetPurpose.HELD_OUT, status, 1, 1, ITEM_COUNT, completed, failed, metrics, null,
            NOW, NOW, NOW, NOW, RunTarget.EVALUATOR_VERSION);
    }

    private static RunMetrics metrics(int completed, int failed) {
        return new RunMetrics(completed, failed, Map.of(EVALUATOR,
            new QualityMetrics(completed, 0, 0, 0, 0, 0, completed, 1.0, 1.0, 1.0, 1.0,
                1.0, null, 1.0, 1.0)));
    }

    private record Fixture(PushGoldenNativeControlService service, PushGoldenNativeControlPort controls,
                           PushGoldenNativePublicationPort publications, PushGoldenNativeWorkerPort.Work work) {
    }
}
