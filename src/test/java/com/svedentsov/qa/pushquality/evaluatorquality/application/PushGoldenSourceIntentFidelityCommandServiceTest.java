package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushGoldenSourceIntentFidelityCommandServiceTest {
    private static final UUID PROJECT = UUID.fromString(
        "87010000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "87010000-0000-4000-8000-000000000002"
    );
    private static final UUID DATASET = UUID.fromString(
        "87010000-0000-4000-8000-000000000003"
    );
    private static final UUID WAVE = UUID.fromString(
        "87010000-0000-4000-8000-000000000004"
    );
    private static final UUID SOURCE = UUID.fromString(
        "87010000-0000-4000-8000-000000000005"
    );
    private static final UUID INTENT_EVENT = UUID.fromString(
        "87010000-0000-4000-8000-000000000006"
    );
    private static final UUID ACTOR = UUID.fromString(
        "87010000-0000-4000-8000-000000000007"
    );
    private static final Instant NOW = Instant.parse("2026-09-19T12:00:00Z");
    private static final String CONTENT_HASH = "a".repeat(64);
    private static final String EVIDENCE_HASH = "b".repeat(64);

    private final PushProjectScopeAuthorizer projects = mock(
        PushProjectScopeAuthorizer.class
    );
    private final PermissionDecisionService permissions = mock(
        PermissionDecisionService.class
    );
    private final PushGoldenSourceIntentFidelityService fidelity = mock(
        PushGoldenSourceIntentFidelityService.class
    );
    private final PushGoldenSourceIntentFidelityAuditPort audit = mock(
        PushGoldenSourceIntentFidelityAuditPort.class
    );
    private PushGoldenSourceIntentFidelityCommandService service;

    @BeforeEach
    void setUp() {
        service = new PushGoldenSourceIntentFidelityCommandService(
            projects,
            permissions,
            fidelity,
            audit,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
        PushActor identity = new PushActor(
            ACTOR.toString(),
            Optional.of("reviewer"),
            PushActor.TrustLevel.AUTHENTICATED
        );
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(identity));
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE)).thenReturn(Mono.empty());
    }

    @Test
    void recordsExactlyOneServerAttributedObservationWithoutProvingReadiness() {
        var scope = scope();
        when(fidelity.findActiveLocalHumanReviewerRole(scope, ACTOR)).thenReturn(
            Mono.just(PushGoldenSourceIntentFidelity.ReviewerRole.REVIEWER_A)
        );
        when(fidelity.record(any())).thenReturn(Mono.empty());

        StepVerifier.create(service.record(
                PROJECT,
                DATASET,
                "\"7\"",
                command()
            ))
            .assertNext(receipt -> {
                assertThat(receipt.projectId()).isEqualTo(PROJECT);
                assertThat(receipt.goldenDatasetId()).isEqualTo(DATASET);
                assertThat(receipt.verdict()).isEqualTo(
                    PushGoldenSourceIntentFidelity.Verdict.MATCH
                );
                assertThat(receipt.reviewerRole()).isEqualTo(
                    PushGoldenSourceIntentFidelity.ReviewerRole.REVIEWER_A
                );
                assertThat(receipt.datasetRevision()).isEqualTo(7);
                assertThat(receipt.waveRevision()).isEqualTo(3);
                assertThat(receipt.recordedAt()).isEqualTo(NOW);
            })
            .verifyComplete();

        var observation = org.mockito.ArgumentCaptor.forClass(
            PushGoldenSourceIntentFidelity.Observation.class
        );
        verify(fidelity).record(observation.capture());
        assertThat(observation.getValue().observerUserId()).isEqualTo(ACTOR);
        assertThat(observation.getValue().observerRole()).isEqualTo(
            PushGoldenSourceIntentFidelity.ReviewerRole.REVIEWER_A
        );
        assertThat(observation.getValue().observedAt()).isEqualTo(NOW);
        assertThat(observation.getValue().expectedDatasetRevision()).isEqualTo(7);
        assertThat(observation.getValue().expectedWaveRevision()).isEqualTo(3);
        verify(projects).requireProjectAccess(PROJECT);
        verify(permissions).require(PUSH_QUALITY_GOLDEN_CURATE);
        verify(audit, never()).refused(any());
    }

    @Test
    void refusesAndAuditsWhenTheTrustedActorHasNoActiveLocalHumanReviewerRole() {
        when(fidelity.findActiveLocalHumanReviewerRole(scope(), ACTOR)).thenReturn(
            Mono.empty()
        );
        when(audit.refused(any())).thenReturn(Mono.empty());

        StepVerifier.create(service.record(
                PROJECT,
                DATASET,
                "7",
                command()
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code()).isEqualTo(
                    "SOURCE_INTENT_FIDELITY_REVIEWER_NOT_ELIGIBLE"
                );
            })
            .verify();

        var refusal = org.mockito.ArgumentCaptor.forClass(
            PushGoldenSourceIntentFidelityAuditPort.Refusal.class
        );
        verify(audit).refused(refusal.capture());
        assertThat(refusal.getValue().reasonCode()).isEqualTo(
            "SOURCE_INTENT_FIDELITY_REVIEWER_NOT_ELIGIBLE"
        );
        verify(fidelity, never()).record(any());
    }

    @Test
    void refusesAndAuditsMissingDatasetVersionAfterScopeAndPermissionChecks() {
        when(audit.refused(any())).thenReturn(Mono.empty());

        StepVerifier.create(service.record(
                PROJECT,
                DATASET,
                null,
                command()
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code()).isEqualTo(
                    "SOURCE_INTENT_FIDELITY_DATASET_REVISION_REQUIRED"
                );
            })
            .verify();

        verify(projects).requireProjectAccess(PROJECT);
        verify(permissions).require(PUSH_QUALITY_GOLDEN_CURATE);
        verify(audit).refused(any());
        verify(fidelity, never()).findActiveLocalHumanReviewerRole(any(), any());
        verify(fidelity, never()).record(any());
    }

    @Test
    void auditsAProjectScopeDenialExactlyOnceWithoutCallingTheFidelityPort() {
        AccessDeniedException denied = new AccessDeniedException("denied");
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.error(denied));
        when(audit.refused(any())).thenReturn(Mono.empty());

        StepVerifier.create(service.record(PROJECT, DATASET, "7", command()))
            .expectErrorSatisfies(error -> assertThat(error).isSameAs(denied))
            .verify();

        var refusal = org.mockito.ArgumentCaptor.forClass(
            PushGoldenSourceIntentFidelityAuditPort.Refusal.class
        );
        verify(audit, times(1)).refused(refusal.capture());
        assertThat(refusal.getValue().reasonCode()).isEqualTo(
            "SOURCE_INTENT_FIDELITY_AUTHORIZATION_FAILED"
        );
        verifyNoInteractions(permissions, fidelity);
    }

    @Test
    void auditsAPermissionDenialExactlyOnceWithoutCallingTheFidelityPort() {
        AccessDeniedException denied = new AccessDeniedException("denied");
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE)).thenReturn(
            Mono.error(denied)
        );
        when(audit.refused(any())).thenReturn(Mono.empty());

        StepVerifier.create(service.record(PROJECT, DATASET, "7", command()))
            .expectErrorSatisfies(error -> assertThat(error).isSameAs(denied))
            .verify();

        verify(projects).requireProjectAccess(PROJECT);
        verify(permissions).require(PUSH_QUALITY_GOLDEN_CURATE);
        verify(audit, times(1)).refused(any());
        verifyNoInteractions(fidelity);
    }

    @Test
    void treatsAnEmptyAuthorizationResultAsAnAuditedFailClosedDenial() {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.empty());
        when(audit.refused(any())).thenReturn(Mono.empty());

        StepVerifier.create(service.record(PROJECT, DATASET, "7", command()))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code()).isEqualTo(
                    "SOURCE_INTENT_FIDELITY_AUTHORIZATION_EMPTY"
                );
            })
            .verify();

        var refusal = org.mockito.ArgumentCaptor.forClass(
            PushGoldenSourceIntentFidelityAuditPort.Refusal.class
        );
        verify(audit, times(1)).refused(refusal.capture());
        assertThat(refusal.getValue().reasonCode()).isEqualTo(
            "SOURCE_INTENT_FIDELITY_AUTHORIZATION_EMPTY"
        );
        verifyNoInteractions(permissions, fidelity);
    }

    @Test
    void doesNotSwallowAnAuditFailureForAnAuthorizationDenial() {
        AccessDeniedException denied = new AccessDeniedException("denied");
        IllegalStateException auditFailure = new IllegalStateException("audit unavailable");
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.error(denied));
        when(audit.refused(any())).thenReturn(Mono.error(auditFailure));

        StepVerifier.create(service.record(PROJECT, DATASET, "7", command()))
            .expectErrorSatisfies(error -> assertThat(error).isSameAs(auditFailure))
            .verify();

        verify(audit, times(1)).refused(any());
        verifyNoInteractions(permissions, fidelity);
    }

    private static PushGoldenSourceIntentFidelity.Scope scope() {
        return new PushGoldenSourceIntentFidelity.Scope(
            PROJECT,
            PROGRAM,
            DATASET,
            "TOV_DISPUTED_WORD",
            WAVE
        );
    }

    private static PushGoldenSourceIntentFidelityCommandService
        .RecordObservationCommand command() {
        return new PushGoldenSourceIntentFidelityCommandService
            .RecordObservationCommand(
            PROGRAM,
            "TOV_DISPUTED_WORD",
            WAVE,
            SOURCE,
            INTENT_EVENT,
            PushGoldenSourceIntentFidelity.Verdict.MATCH,
            CONTENT_HASH,
            EVIDENCE_HASH,
            3
        );
    }
}
