package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationMetadataPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationMetadataPort.DraftState;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationMetadataPort.UpdateMetadata;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.GONE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_FAILED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_REQUIRED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluationMetadataServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "5a000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
        "5a000000-0000-0000-0000-000000000002"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-26T09:00:00Z"
    );
    private static final String OWNER_ID = "auth0|audit-owner";

    private PushEvaluationMetadataPort metadata;
    private PushProjectScopeAuthorizer projects;
    private PushRunReadPort runReads;
    private PushEvaluationMetadataService service;

    @BeforeEach
    void setUp() {
        metadata = mock(PushEvaluationMetadataPort.class);
        projects = mock(PushProjectScopeAuthorizer.class);
        runReads = mock(PushRunReadPort.class);
        service = new PushEvaluationMetadataService(
            metadata,
            projects,
            runReads
        );
        when(metadata.findDraft(RUN_ID)).thenReturn(Mono.just(draft(
            RunStatus.UPLOADED,
            null,
            7,
            SourceState.AVAILABLE,
            NOW.plusSeconds(3_600),
            NOW
        )));
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(
            Mono.just(actor(OWNER_ID))
        );
    }

    @Test
    void updateTrimsMetadataAndReturnsTheFreshProjectionForTheNewEtag() {
        StatusProjection updated = status(
            8,
            "Launch readiness audit",
            "Checks for the launch notification"
        );
        when(metadata.updateMetadata(any())).thenReturn(Mono.just(true));
        when(runReads.findStatus(PROJECT_ID, RUN_ID))
            .thenReturn(Mono.just(updated));

        StatusProjection result = service.update(
            RUN_ID,
            "\"push-draft-7\"",
            "  Launch readiness audit  ",
            "  Checks for the launch notification  "
        ).block();

        assertThat(result).isSameAs(updated);
        assertThat(result.version()).isEqualTo(8);
        assertThat(result.auditName()).isEqualTo("Launch readiness audit");
        assertThat(result.auditDescription())
            .isEqualTo("Checks for the launch notification");

        org.mockito.ArgumentCaptor<UpdateMetadata> update =
            org.mockito.ArgumentCaptor.forClass(UpdateMetadata.class);
        verify(metadata).updateMetadata(update.capture());
        assertThat(update.getValue()).isEqualTo(new UpdateMetadata(
            RUN_ID,
            PROJECT_ID,
            OWNER_ID,
            7,
            "Launch readiness audit",
            "Checks for the launch notification"
        ));
    }

    @Test
    void blankOptionalDescriptionIsClearedAndNameIsRequired() {
        when(metadata.updateMetadata(any())).thenReturn(Mono.just(true));
        when(runReads.findStatus(PROJECT_ID, RUN_ID)).thenReturn(
            Mono.just(status(8, "Audit title", null))
        );

        service.update(
            RUN_ID,
            "\"push-draft-7\"",
            "Audit title",
            "  "
        ).block();

        verify(metadata).updateMetadata(new UpdateMetadata(
            RUN_ID,
            PROJECT_ID,
            OWNER_ID,
            7,
            "Audit title",
            null
        ));
        StepVerifier.create(service.update(
                RUN_ID,
                "\"push-draft-7\"",
                "  ",
                null
            ))
            .expectErrorSatisfies(error -> assertFailure(
                error,
                UNPROCESSABLE_ENTITY
            ))
            .verify();
    }

    @Test
    void ifMatchIsMandatoryAndMustBeTheStrongDraftEtag() {
        StepVerifier.create(service.update(RUN_ID, null, "Audit", null))
            .expectErrorSatisfies(error -> assertFailure(
                error,
                PRECONDITION_REQUIRED
            ))
            .verify();
        StepVerifier.create(service.update(
                RUN_ID,
                "W/\"push-draft-7\"",
                "Audit",
                null
            ))
            .expectErrorSatisfies(error -> assertFailure(
                error,
                PRECONDITION_FAILED
            ))
            .verify();
    }

    @Test
    void staleEtagFailsBeforeWriting() {
        StepVerifier.create(service.update(
                RUN_ID,
                "\"push-draft-6\"",
                "Audit",
                null
            ))
            .expectErrorSatisfies(error -> assertFailure(
                error,
                PRECONDITION_FAILED
            ))
            .verify();
        verify(metadata, never()).updateMetadata(any());
    }

    @Test
    void nonOwnerCannotChangeDraftMetadata() {
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(
            Mono.just(actor("auth0|another-user"))
        );

        StepVerifier.create(service.update(
                RUN_ID,
                "\"push-draft-7\"",
                "Audit",
                null
            ))
            .expectErrorSatisfies(error -> assertFailure(error, NOT_FOUND))
            .verify();
        verify(metadata, never()).updateMetadata(any());
    }

    @Test
    void expiredOrStartedDraftCannotBeChanged() {
        when(metadata.findDraft(RUN_ID)).thenReturn(Mono.just(draft(
            RunStatus.UPLOADED,
            null,
            7,
            SourceState.EXPIRED,
            NOW,
            NOW
        )));
        StepVerifier.create(service.update(
                RUN_ID,
                "\"push-draft-7\"",
                "Audit",
                null
            ))
            .expectErrorSatisfies(error -> assertFailure(error, GONE))
            .verify();

        when(metadata.findDraft(RUN_ID)).thenReturn(Mono.just(draft(
            RunStatus.EVALUATING,
            NOW.minusSeconds(1),
            8,
            SourceState.AVAILABLE,
            NOW.plusSeconds(3_600),
            NOW
        )));
        StepVerifier.create(service.update(
                RUN_ID,
                "\"push-draft-8\"",
                "Audit",
                null
            ))
            .expectErrorSatisfies(error -> assertFailure(error, CONFLICT))
            .verify();
        verify(metadata, never()).updateMetadata(any());
    }

    @Test
    void compareAndSetLoserGetsTheCurrentDraftVersionConflict() {
        when(metadata.findDraft(RUN_ID)).thenReturn(
            Mono.just(draft(
                RunStatus.UPLOADED,
                null,
                7,
                SourceState.AVAILABLE,
                NOW.plusSeconds(3_600),
                NOW
            )),
            Mono.just(draft(
                RunStatus.UPLOADED,
                null,
                8,
                SourceState.AVAILABLE,
                NOW.plusSeconds(3_600),
                NOW
            ))
        );
        when(metadata.updateMetadata(any())).thenReturn(Mono.just(false));

        StepVerifier.create(service.update(
                RUN_ID,
                "\"push-draft-7\"",
                "Audit",
                null
            ))
            .expectErrorSatisfies(error -> assertFailure(
                error,
                PRECONDITION_FAILED
            ))
            .verify();
    }

    private static DraftState draft(
        RunStatus status,
        Instant startedAt,
        long version,
        SourceState sourceState,
        Instant retentionDeadline,
        Instant observedAt
    ) {
        return new DraftState(
            RUN_ID,
            PROJECT_ID,
            OWNER_ID,
            status,
            startedAt,
            version,
            sourceState,
            retentionDeadline,
            observedAt
        );
    }

    private static PushActor actor(String userId) {
        return new PushActor(
            userId,
            Optional.empty(),
            PushActor.TrustLevel.AUTHENTICATED
        );
    }

    private static StatusProjection status(
        long version,
        String auditName,
        String auditDescription
    ) {
        return new StatusProjection(
            RUN_ID,
            PROJECT_ID,
            "a".repeat(64),
            "source.csv",
            SourceState.AVAILABLE,
            NOW.plusSeconds(3_600),
            new Preflight(
                PreflightStatus.READY,
                "UTF-8",
                ",",
                List.of(
                    "user_id",
                    "insight_title",
                    "insight_description",
                    "push_title",
                    "push_text"
                ),
                1,
                20,
                InputSchemaSnapshot.v2(),
                List.of()
            ),
            RunStatus.UPLOADED,
            0,
            1,
            0,
            0,
            null,
            null,
            0,
            RunType.INITIAL,
            null,
            null,
            version,
            NOW.minusSeconds(20),
            NOW.minusSeconds(20),
            null,
            NOW,
            null,
            null,
            null,
            List.of(),
            NOW,
            null,
            auditName,
            auditDescription
        );
    }

    private static void assertFailure(
        Throwable error,
        PushQualityFailure.FailureKind expected
    ) {
        assertThat(error)
            .isInstanceOf(PushQualityFailure.class);
        assertThat(((PushQualityFailure) error).kind())
            .isEqualTo(expected);
    }
}
