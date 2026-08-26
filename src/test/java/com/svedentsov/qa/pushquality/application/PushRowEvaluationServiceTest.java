package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact
        .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .SourceState;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .RowDetailSnapshot;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .CancelCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .CreateCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .EvaluationMode;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Request;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Resource;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .RetryCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticVersionSnapshot;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushRowEvaluationServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "71000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "71000000-0000-0000-0000-000000000002"
    );
    private static final UUID ROW_ID = UUID.fromString(
            "71000000-0000-0000-0000-000000000003"
    );
    private static final UUID EVALUATION_ID = UUID.fromString(
            "71000000-0000-0000-0000-000000000004"
    );
    private static final Instant NOW =
            Instant.parse("2026-07-29T08:00:00Z");

    private PushProjectScopeAuthorizer authorizer;
    private PushRunRepositoryPort runs;
    private PushRowDetailPort details;
    private PushArtifactStorePort artifacts;
    private PushRowEvaluationCommandPort evaluations;
    private PushRowSemanticVersionPinProvider semanticPins;
    private PushRowEvaluationService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        runs = mock(PushRunRepositoryPort.class);
        details = mock(PushRowDetailPort.class);
        artifacts = mock(PushArtifactStorePort.class);
        evaluations = mock(PushRowEvaluationCommandPort.class);
        semanticPins = mock(PushRowSemanticVersionPinProvider.class);
        when(semanticPins.capture()).thenReturn(Mono.just(
                semanticVersions()
        ));
        service = new PushRowEvaluationService(
                authorizer,
                runs,
                details,
                artifacts,
                evaluations,
                semanticPins,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void requiresStrongRowVersionAndIdempotencyKeyBeforeWork() {
        Request request = sameRequest();

        assertThatThrownBy(() -> service.create(
                RUN_ID,
                ROW_ID,
                null,
                "command-key",
                request
        )).isInstanceOfSatisfying(
                PushQualityFailure.class,
                error -> assertThat(error.kind())
                        .isEqualTo(FailureKind.PRECONDITION_REQUIRED)
        );

        assertThatThrownBy(() -> service.create(
                RUN_ID,
                ROW_ID,
                "\"push-row-4\"",
                null,
                request
        )).isInstanceOfSatisfying(
                PushQualityFailure.class,
                error -> assertThat(error.kind())
                        .isEqualTo(FailureKind.PRECONDITION_REQUIRED)
        );

        verifyNoInteractions(
                runs,
                authorizer,
                details,
                artifacts,
                evaluations,
                semanticPins
        );
    }

    @Test
    void normalizesEditedContentToNfcAndEnforcesUtf8ByteBoundary() {
        Request decomposed = new Request(
                EvaluationMode.EDITED_CONTENT,
                SemanticCachePolicy.ALLOW_REUSE,
                "Cafe\u0301",
                "Description",
                "Insight",
                "Insight description",
                "Manual correction"
        );

        Request normalized = PushRowEvaluationService.normalize(decomposed);

        assertThat(normalized.title()).isEqualTo("Café");
        assertThat(normalized.title()).isNotEqualTo(decomposed.title());
        assertThat(PushRowEvaluationService.normalize(new Request(
                EvaluationMode.EDITED_CONTENT,
                SemanticCachePolicy.ALLOW_REUSE,
                "€".repeat(10_922),
                "Description",
                "Insight",
                "Insight description",
                "Manual correction"
        )).title()).hasSize(10_922);
        assertThatThrownBy(() -> PushRowEvaluationService.normalize(
                new Request(
                        EvaluationMode.EDITED_CONTENT,
                        SemanticCachePolicy.ALLOW_REUSE,
                        "€".repeat(10_923),
                        "Description",
                        "Insight",
                        "Insight description",
                        "Manual correction"
                )
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1..32768 UTF-8 bytes");
    }

    @Test
    void exactReplayReturnsBeforeRowLookupArtifactWriteOrNewAdmission() {
        authorizeCompletedRun();
        Resource replay = resource();
        when(evaluations.findReplay(any())).thenReturn(Mono.just(replay));

        StepVerifier.create(service.create(
                        RUN_ID,
                        ROW_ID,
                        "\"push-row-4\"",
                        "push-op-v1:row-create:g3:"
                                + "71000000-0000-0000-0000-000000000013",
                        sameRequest()
                ))
                .expectNext(replay)
                .verifyComplete();

        verify(evaluations).findReplay(any());
        verify(evaluations, never()).create(any());
        verifyNoInteractions(details, artifacts);
    }

    @Test
    void expiredProtectedSourceReturnsGoneWithoutCreatingWork() {
        authorizeCompletedRun();
        when(evaluations.findReplay(any())).thenReturn(Mono.empty());
        RowDetailSnapshot snapshot = mock(RowDetailSnapshot.class);
        when(snapshot.sourceState()).thenReturn(SourceState.EXPIRED);
        when(snapshot.storedContentVisibility())
                .thenReturn(ContentVisibility.EXPIRED);
        when(details.find(
                eq(PROJECT_ID),
                eq(RUN_ID),
                eq(ROW_ID),
                isNull()
        )).thenReturn(Mono.just(snapshot));

        StepVerifier.create(service.create(
                        RUN_ID,
                        ROW_ID,
                        "\"push-row-4\"",
                        "push-op-v1:row-create:g3:"
                                + "71000000-0000-0000-0000-000000000013",
                        sameRequest()
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error)
                            .isInstanceOf(PushQualityFailure.class);
                    assertThat(((PushQualityFailure) error)
                            .kind()).isEqualTo(FailureKind.GONE);
                    assertThat(error.getMessage())
                            .contains("SOURCE_EXPIRED");
                })
                .verify();

        verify(evaluations, never()).create(any());
        verifyNoInteractions(artifacts);
    }

    @Test
    void persistsOnlyAPrivacySafeReferenceToTheUserReason() {
        authorizeCompletedRun();
        when(evaluations.findReplay(any())).thenReturn(Mono.empty());
        RowDetailSnapshot snapshot = availableCompletedSnapshot();
        when(details.find(
                eq(PROJECT_ID),
                eq(RUN_ID),
                eq(ROW_ID),
                isNull()
        )).thenReturn(Mono.just(snapshot));
        when(evaluations.create(any())).thenReturn(Mono.just(resource()));

        StepVerifier.create(service.create(
                        RUN_ID,
                        ROW_ID,
                        "\"push-row-4\"",
                        "push-op-v1:row-create:g3:"
                                + "71000000-0000-0000-0000-000000000013",
                        sameRequest()
                ))
                .expectNextCount(1)
                .verifyComplete();

        ArgumentCaptor<CreateCommand> command =
                ArgumentCaptor.forClass(CreateCommand.class);
        verify(evaluations).create(command.capture());
        assertThat(command.getValue().reason())
                .matches("USER_REASON_SHA256:[0-9a-f]{64}")
                .doesNotContain(sameRequest().reason());
        assertThat(command.getValue().semanticVersions())
                .isEqualTo(semanticVersions());
        assertThat(command.getValue().operationGeneration()).isEqualTo(3L);
        assertThat(command.getValue().requestFingerprint())
                .matches("[0-9a-f]{64}");
    }

    @Test
    void cancelledSourceRunAllowsIndividualReevaluationOfCompletedRow() {
        assertTerminalRunAllowsIndividualReevaluation(RunStatus.CANCELLED);
    }

    @Test
    void failedSourceRunAllowsIndividualReevaluationOfCompletedRow() {
        assertTerminalRunAllowsIndividualReevaluation(RunStatus.FAILED);
    }

    @Test
    void activeSourceRunStillRejectsIndividualReevaluation() {
        authorizeRun(RunStatus.EVALUATING);
        when(evaluations.findReplay(any())).thenReturn(Mono.empty());

        StepVerifier.create(service.create(
                        RUN_ID,
                        ROW_ID,
                        "\"push-row-4\"",
                        "push-op-v1:row-create:g3:"
                                + "71000000-0000-0000-0000-000000000013",
                        sameRequest()
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error)
                            .isInstanceOf(PushQualityFailure.class);
                    assertThat(((PushQualityFailure) error).kind())
                            .isEqualTo(FailureKind.CONFLICT);
                    assertThat(error.getMessage())
                            .contains("SOURCE_RUN_NOT_COMPLETED");
                })
                .verify();

        verify(evaluations, never()).create(any());
        verifyNoInteractions(details, artifacts, semanticPins);
    }

    @Test
    void technicalRetryCarriesVersionedOperationIdentity() {
        assertTechnicalRetryDelegatesForTerminalRun(RunStatus.COMPLETED);
    }

    @Test
    void technicalRetryDelegatesForCancelledSourceRun() {
        assertTechnicalRetryDelegatesForTerminalRun(RunStatus.CANCELLED);
    }

    @Test
    void technicalRetryDelegatesForFailedSourceRun() {
        assertTechnicalRetryDelegatesForTerminalRun(RunStatus.FAILED);
    }

    private void assertTechnicalRetryDelegatesForTerminalRun(
            RunStatus status
    ) {
        authorizeRun(status);
        when(evaluations.retry(any())).thenReturn(Mono.just(resource()));

        StepVerifier.create(service.retry(
                        RUN_ID,
                        ROW_ID,
                        EVALUATION_ID,
                        "push-op-v1:row-retry:g6:"
                                + "71000000-0000-0000-0000-000000000016"
                ))
                .expectNextCount(1)
                .verifyComplete();

        ArgumentCaptor<RetryCommand> command =
                ArgumentCaptor.forClass(RetryCommand.class);
        verify(evaluations).retry(command.capture());
        assertThat(command.getValue().projectId()).isEqualTo(PROJECT_ID);
        assertThat(command.getValue().sourceRunId()).isEqualTo(RUN_ID);
        assertThat(command.getValue().sourceRowId()).isEqualTo(ROW_ID);
        assertThat(command.getValue().rowEvaluationId())
                .isEqualTo(EVALUATION_ID);
        assertThat(command.getValue().operationGeneration()).isEqualTo(6L);
        assertThat(command.getValue().requestFingerprint())
                .matches("[0-9a-f]{64}");
    }

    @Test
    void cancellationCarriesVersionedOperationIdentity() {
        authorizeCompletedRun();
        when(evaluations.cancel(any())).thenReturn(Mono.just(resource()));

        StepVerifier.create(service.cancel(
                        RUN_ID,
                        ROW_ID,
                        EVALUATION_ID,
                        "push-op-v1:row-cancel:g4:"
                                + "71000000-0000-0000-0000-000000000014"
                ))
                .expectNextCount(1)
                .verifyComplete();

        ArgumentCaptor<CancelCommand> command =
                ArgumentCaptor.forClass(CancelCommand.class);
        verify(evaluations).cancel(command.capture());
        assertThat(command.getValue().projectId()).isEqualTo(PROJECT_ID);
        assertThat(command.getValue().sourceRunId()).isEqualTo(RUN_ID);
        assertThat(command.getValue().sourceRowId()).isEqualTo(ROW_ID);
        assertThat(command.getValue().rowEvaluationId())
                .isEqualTo(EVALUATION_ID);
        assertThat(command.getValue().operationGeneration()).isEqualTo(4L);
        assertThat(command.getValue().requestFingerprint())
                .matches("[0-9a-f]{64}");
    }

    private static SemanticVersionSnapshot semanticVersions() {
        return new SemanticVersionSnapshot(
                "push-semantic-initial-prompts-v1",
                "push-semantic-rubrics-v1",
                "gpt-oss-20b-local-v1",
                "e".repeat(64)
        );
    }

    private void authorizeCompletedRun() {
        authorizeRun(RunStatus.COMPLETED);
    }

    private void authorizeRun(RunStatus status) {
        Run run = mock(Run.class);
        when(run.id()).thenReturn(RUN_ID);
        when(run.projectId()).thenReturn(PROJECT_ID);
        when(run.status()).thenReturn(status);
        when(runs.findById(RUN_ID)).thenReturn(Mono.just(run));
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(
                Mono.just(new RequestIdentity(
                        "qa-owner",
                        "owner-1",
                        List.of(),
                        List.of()
                ))
        );
    }

    private void assertTerminalRunAllowsIndividualReevaluation(
            RunStatus status
    ) {
        authorizeRun(status);
        when(evaluations.findReplay(any())).thenReturn(Mono.empty());
        RowDetailSnapshot snapshot = availableCompletedSnapshot();
        when(details.find(
                eq(PROJECT_ID),
                eq(RUN_ID),
                eq(ROW_ID),
                isNull()
        )).thenReturn(Mono.just(snapshot));
        when(evaluations.create(any())).thenReturn(Mono.just(resource()));

        StepVerifier.create(service.create(
                        RUN_ID,
                        ROW_ID,
                        "\"push-row-4\"",
                        "push-op-v1:row-create:g3:"
                                + "71000000-0000-0000-0000-000000000013",
                        sameRequest()
                ))
                .expectNextCount(1)
                .verifyComplete();

        ArgumentCaptor<CreateCommand> command =
                ArgumentCaptor.forClass(CreateCommand.class);
        verify(evaluations).create(command.capture());
        assertThat(command.getValue().sourceRunId()).isEqualTo(RUN_ID);
        assertThat(command.getValue().sourceRowId()).isEqualTo(ROW_ID);
        assertThat(command.getValue().mode())
                .isEqualTo(EvaluationMode.SAME_CONTENT);
    }

    private static RowDetailSnapshot availableCompletedSnapshot() {
        RowDetailSnapshot snapshot = mock(RowDetailSnapshot.class);
        when(snapshot.sourceState()).thenReturn(SourceState.AVAILABLE);
        when(snapshot.storedContentVisibility())
                .thenReturn(ContentVisibility.AVAILABLE);
        when(snapshot.evaluationStatus())
                .thenReturn(RowEvaluationStatus.COMPLETED);
        when(snapshot.rowEvaluationId()).thenReturn(EVALUATION_ID);
        when(snapshot.latestRowEvaluationId()).thenReturn(EVALUATION_ID);
        return snapshot;
    }

    private static Request sameRequest() {
        return new Request(
                EvaluationMode.SAME_CONTENT,
                SemanticCachePolicy.ALLOW_REUSE,
                null,
                null,
                null,
                null,
                "Repeat after rule review"
        );
    }

    private static Resource resource() {
        return new Resource(
                EVALUATION_ID,
                RUN_ID,
                ROW_ID,
                ROW_ID,
                UUID.randomUUID(),
                2,
                RowEvaluationStatus.QUEUED,
                false,
                SemanticCachePolicy.ALLOW_REUSE,
                CacheStatus.MISS,
                5,
                0,
                0
        );
    }
}
