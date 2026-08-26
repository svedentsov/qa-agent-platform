package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.CalibrationRevision;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.Pilot;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.AnnotationBatchStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.AnnotationPilotStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushQualityAnnotationServicePilotBindingTest {

    private static final UUID PROJECT = uuid(1);
    private static final UUID PILOT_ID = uuid(2);
    private static final UUID POLICY = uuid(3);
    private static final String EVALUATOR = "TOV_TITLE_LENGTH";
    private static final String HASH = "a".repeat(64);
    private static final Instant NOW = Instant.parse("2026-08-30T10:00:00Z");

    private PushQualityAnnotationPort annotations;
    private PushEvaluatorQualityPilotPort pilots;
    private PushQualityAnnotationService service;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        annotations = mock(PushQualityAnnotationPort.class);
        pilots = mock(PushEvaluatorQualityPilotPort.class);
        RequestIdentity identity = RequestIdentity.authenticated(
            "qa-lead", "qa-lead-id", List.of("ROLE_QA_LEAD"),
            List.of(), List.of(PROJECT.toString()), List.of()
        );
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(identity));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        service = new PushQualityAnnotationService(
            projects, permissions, annotations, pilots,
            mock(PushEvaluatorQualityComparisonPort.class),
            mock(PushDatasetTestRunService.class),
            mock(PushArtifactStorePort.class),
            new ObjectMapper().findAndRegisterModules(),
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void createsBatchOnlyFromReadyServerSnapshotId() {
        Pilot ready = pilot(AnnotationPilotStatus.READY, EVALUATOR);
        when(pilots.find(PROJECT, PILOT_ID)).thenReturn(Mono.just(ready));
        when(annotations.create(any())).thenAnswer(invocation -> {
            PushQualityAnnotationPort.CreateBatch command = invocation.getArgument(0);
            return Mono.just(batch(command, ready));
        });

        StepVerifier.create(service.create(
                PROJECT, EVALUATOR, PILOT_ID,
                "annotation-batch-key-0001", uuid(20)
            ))
            .assertNext(batch -> {
                assertThat(batch.pilotSnapshotId()).isEqualTo(PILOT_ID);
                assertThat(batch.targetSize()).isEqualTo(120);
            })
            .verifyComplete();

        ArgumentCaptor<PushQualityAnnotationPort.CreateBatch> captor =
            ArgumentCaptor.forClass(PushQualityAnnotationPort.CreateBatch.class);
        verify(annotations).create(captor.capture());
        assertThat(captor.getValue().pilotSnapshotId()).isEqualTo(PILOT_ID);
        assertThat(captor.getValue().requestHash()).hasSize(64);
        assertThat(captor.getValue().rawContentRetentionUntil())
            .isEqualTo(NOW.plusSeconds(365L * 24 * 60 * 60));
    }

    @Test
    void rejectsNonReadyPilotAndHidesEvaluatorMismatch() {
        when(pilots.find(PROJECT, PILOT_ID)).thenReturn(Mono.just(
            pilot(AnnotationPilotStatus.RUNNING, EVALUATOR)
        ));
        StepVerifier.create(service.create(
                PROJECT, EVALUATOR, PILOT_ID,
                "annotation-batch-key-0002", null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("ANNOTATION_PILOT_NOT_READY");
            })
            .verify();

        when(pilots.find(PROJECT, PILOT_ID)).thenReturn(Mono.just(
            pilot(AnnotationPilotStatus.READY, "TOV_OTHER_EVALUATOR")
        ));
        StepVerifier.create(service.create(
                PROJECT, EVALUATOR, PILOT_ID,
                "annotation-batch-key-0003", null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("ANNOTATION_PILOT_NOT_FOUND");
            })
            .verify();
        verify(annotations, never()).create(any());
    }

    private static Pilot pilot(AnnotationPilotStatus status, String evaluator) {
        boolean ready = status == AnnotationPilotStatus.READY;
        return new Pilot(
            PILOT_ID, PROJECT, evaluator, ComparisonType.INITIAL_BASELINE,
            POLICY, HASH, new ObjectMapper().createObjectNode(),
            new CalibrationRevision(uuid(4), uuid(5), HASH, HASH, 100),
            uuid(6), null,
            new EvaluatorVersionRef(uuid(7), 2, HASH, "author"),
            1.1, 0.9, 1_000, 752L, status,
            ready ? new ObjectMapper().createObjectNode() : null,
            ready ? HASH : null,
            ready ? "push-evaluator-quality-sample-size-v3:INITIAL_BASELINE" : null,
            ready ? 120 : null, ready ? 100 : null, ready ? 20 : null,
            HASH, ready ? 5 : 3, null, "qa-lead-id", uuid(8),
            NOW, NOW, ready ? NOW : null
        );
    }

    private static PushQualityAnnotationPort.Batch batch(
        PushQualityAnnotationPort.CreateBatch command,
        Pilot pilot
    ) {
        return new PushQualityAnnotationPort.Batch(
            command.id(), command.projectId(), command.evaluatorCode(),
            pilot.policyVersionId(), command.pilotSnapshotId(), null,
            AnnotationBatchStatus.DRAFT, pilot.targetSize(), 0, 0, 0,
            pilot.targetSize(), 1, null, null, null, null, null, null,
            null, pilot.snapshotHash(), pilot.sampleSizeMethod(),
            command.retentionPolicyVersion(), command.rawContentRetentionUntil(),
            true, command.actorId(), command.now(), command.now()
        );
    }

    private static UUID uuid(int suffix) {
        return UUID.fromString(
            "75210000-0000-0000-0000-" + String.format("%012d", suffix)
        );
    }
}
