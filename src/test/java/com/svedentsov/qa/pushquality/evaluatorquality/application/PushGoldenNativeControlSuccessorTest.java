package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlPort.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushGoldenNativeControlSuccessorTest {
    private static final UUID PROJECT = UUID.fromString("11111111-1111-7111-8111-111111111111");
    private static final UUID PARENT_RUN = UUID.fromString("22222222-2222-7222-8222-222222222222");
    private static final UUID PARENT_CONTROL = UUID.fromString("33333333-3333-7333-8333-333333333333");
    private static final UUID ACTOR = UUID.fromString("44444444-4444-7444-8444-444444444444");
    private static final UUID EVALUATOR_VERSION = UUID.fromString("55555555-5555-7555-8555-555555555555");
    private static final UUID PUBLICATION = UUID.fromString("66666666-6666-7666-8666-666666666666");
    private static final String FINGERPRINT = "a".repeat(64);
    private static final String KEY = "successor-command-0001";

    @Test
    void explicitSuccessorUsesNewStableIdentitiesWithoutRecoveryOrInference() {
        Fixture fixture = fixture();
        PushGoldenNativeControlPort controls = fixture.controls();
        PushGoldenNativeControlService service = fixture.service();
        UUID successorId = PushStableIds.forFact(PARENT_CONTROL,"native-independent-control-successor",FINGERPRINT);
        UUID successorRun = PushStableIds.forFact(successorId,"golden-pipeline-run","v1");
        UUID controlId = PushStableIds.forFact(successorId,"native-control","v1");
        UUID datasetId = PushStableIds.forFact(successorId,"held-out-dataset","v1");
        when(controls.createIndependentSuccessor(any())).thenReturn(Mono.just(new IndependentSuccessor(
            successorId,PROJECT,UUID.fromString("77777777-7777-7777-8777-777777777777"),
            UUID.fromString("88888888-8888-7888-8888-888888888888"),"QA_EVALUATOR",PARENT_RUN,PARENT_CONTROL,
            successorRun,controlId,datasetId,EVALUATOR_VERSION,PUBLICATION,FINGERPRINT,"GENERATING",false)));

        StepVerifier.create(service.createIndependentSuccessor(new PushGoldenNativeControlService.IndependentSuccessorRequest(
                PROJECT,PARENT_RUN,PARENT_CONTROL,ACTOR,EVALUATOR_VERSION,PUBLICATION,FINGERPRINT,KEY)))
            .assertNext(value -> {
                assertThat(value.idempotentReplay()).isFalse();
                assertThat(value.parentControlId()).isEqualTo(PARENT_CONTROL);
                assertThat(value.controlId()).isNotEqualTo(PARENT_CONTROL);
                assertThat(value.successorRunId()).isNotEqualTo(PARENT_RUN);
                assertThat(value.controlDatasetId()).isNotEqualTo(PARENT_CONTROL);
            }).verifyComplete();

        var captured = org.mockito.ArgumentCaptor.forClass(IndependentSuccessorCommand.class);
        verify(controls).createIndependentSuccessor(captured.capture());
        IndependentSuccessorCommand command = captured.getValue();
        assertThat(command.parentRunId()).isEqualTo(PARENT_RUN);
        assertThat(command.parentControlId()).isEqualTo(PARENT_CONTROL);
        assertThat(command.actorUserId()).isEqualTo(ACTOR);
        assertThat(command.successorId()).isEqualTo(successorId);
        assertThat(command.successorRunId()).isEqualTo(successorRun);
        assertThat(command.controlId()).isEqualTo(controlId);
        assertThat(command.controlDatasetId()).isEqualTo(datasetId);
        verify(controls,never()).recovery(any(),any());
        verifyNoInteractions(fixture.journal(),fixture.inference(),fixture.datasets(),fixture.releases(),fixture.publications());
    }

    @Test
    void invalidFingerprintIsRejectedBeforeThePortCanCreateAnything() {
        Fixture fixture = fixture();
        PushGoldenNativeControlPort controls = fixture.controls();
        PushGoldenNativeControlService service = fixture.service();

        StepVerifier.create(service.createIndependentSuccessor(new PushGoldenNativeControlService.IndependentSuccessorRequest(
                PROJECT,PARENT_RUN,PARENT_CONTROL,ACTOR,EVALUATOR_VERSION,PUBLICATION,"not-a-fingerprint",KEY)))
            .expectErrorSatisfies(error -> assertThat(error).hasMessage("GOLDEN_NATIVE_CONTROL_SUCCESSOR_INVALID"))
            .verify();

        verifyNoInteractions(controls);
    }

    private record Fixture(PushGoldenNativeControlService service,PushGoldenNativeControlPort controls,
        PushGoldenInferencePort journal,PushGoldenInferenceService inference,PushDatasetPort datasets,
        PushGoldenDatasetReleasePort releases,PushGoldenNativePublicationPort publications) { }

    private static Fixture fixture() {
        PushGoldenNativeControlPort controls=mock(PushGoldenNativeControlPort.class);
        PushGoldenInferencePort journal=mock(PushGoldenInferencePort.class);
        PushGoldenInferenceService inference=mock(PushGoldenInferenceService.class);
        PushDatasetPort datasets=mock(PushDatasetPort.class);
        PushGoldenDatasetReleasePort releases=mock(PushGoldenDatasetReleasePort.class);
        PushGoldenNativePublicationPort publications=mock(PushGoldenNativePublicationPort.class);
        var service=new PushGoldenNativeControlService(controls,
            mock(PushGoldenNativeControlPlanner.class),journal,inference,mock(PushGoldenInferenceProtocol.class),datasets,
            mock(PushDatasetTestRunPort.class),mock(PushDatasetTestRunService.class),mock(PushGoldenDatasetCorpusService.class),
            mock(PushGoldenControlIsolationPort.class),mock(PushGoldenControlIsolationService.class),releases,publications,
            Clock.fixed(Instant.parse("2026-09-19T00:00:00Z"),ZoneOffset.UTC));
        return new Fixture(service,controls,journal,inference,datasets,releases,publications);
    }
}
