package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact
        .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts
        .StoredArtifact;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .AdmissionCommand;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .CorrectionSource;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.CreatedRun;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.Request;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushCorrectedRunServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "6b000000-0000-0000-0000-000000000001"
    );
    private static final UUID PARENT_RUN_ID = UUID.fromString(
            "6b000000-0000-0000-0000-000000000002"
    );
    private static final UUID ROOT_RUN_ID = UUID.fromString(
            "6b000000-0000-0000-0000-000000000003"
    );
    private static final UUID ROW_ID = UUID.fromString(
            "6b000000-0000-0000-0000-000000000004"
    );
    private static final UUID ROW_EVALUATION_ID = UUID.fromString(
            "6b000000-0000-0000-0000-000000000005"
    );
    private static final UUID ORIGIN_ROW_ID = UUID.fromString(
            "6b000000-0000-0000-0000-000000000006"
    );
    private static final Instant NOW =
            Instant.parse("2026-07-29T10:00:00Z");
    private static final NormalizedContent EDITED_CONTENT =
            new NormalizedContent("Edited title", "Edited description");
    private static final String EDITED_CONTENT_HASH =
            PushContentFingerprints.normalizedContentHash(EDITED_CONTENT);

    private PushProjectScopeAuthorizer authorizer;
    private PushRunRepositoryPort runs;
    private PushArtifactStorePort artifacts;
    private PushCorrectedRunPort correctedRuns;
    private PushCorrectedRunAuditPort audit;
    private PushCorrectedRunService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        runs = mock(PushRunRepositoryPort.class);
        artifacts = mock(PushArtifactStorePort.class);
        correctedRuns = mock(PushCorrectedRunPort.class);
        audit = mock(PushCorrectedRunAuditPort.class);
        service = new PushCorrectedRunService(
                authorizer,
                runs,
                artifacts,
                correctedRuns,
                audit,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        when(runs.findById(PARENT_RUN_ID)).thenReturn(Mono.just(parent()));
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
                RequestIdentity.authenticated(
                        "owner",
                        "auth0|owner",
                        List.of("USER"),
                        List.of(),
                        List.of(PROJECT_ID.toString()),
                        List.of()
                )
        ));
        when(audit.correctedRunAdmitted(any())).thenReturn(Mono.empty());
        when(artifacts.deleteSource(any(), any()))
                .thenReturn(Mono.empty());
        when(artifacts.deleteNormalizedRows(any(), any(), any()))
                .thenReturn(Mono.empty());
        when(correctedRuns.findCorrectionSource(
                PROJECT_ID,
                PARENT_RUN_ID,
                ROW_ID,
                ROW_EVALUATION_ID
        )).thenReturn(Mono.just(new CorrectionSource(
                UUID.randomUUID(),
                EDITED_CONTENT_HASH,
                "pushquality://projects/"
                        + PROJECT_ID
                        + "/runs/"
                        + PARENT_RUN_ID
                        + "/normalized/"
                        + ORIGIN_ROW_ID,
                NOW.plusSeconds(7_200),
                true
        )));
        when(artifacts.readContentRevision(
                eq(PROJECT_ID),
                eq(PARENT_RUN_ID),
                any(String.class)
        )).thenReturn(Mono.just(EDITED_CONTENT));
        when(artifacts.storeNormalizedRow(
                eq(PROJECT_ID),
                any(UUID.class),
                any(UUID.class),
                eq(EDITED_CONTENT)
        )).thenAnswer(invocation -> {
            UUID childRunId = invocation.getArgument(1);
            UUID artifactId = invocation.getArgument(2);
            return Mono.just(new StoredArtifact(
                    "pushquality://projects/"
                            + PROJECT_ID
                            + "/runs/"
                            + childRunId
                            + "/normalized/"
                            + artifactId,
                    "d".repeat(64),
                    128
            ));
        });
    }

    @Test
    void admitsClonedSourceWithExactDecisionAndSelection() {
        when(correctedRuns.findReplay(any())).thenReturn(Mono.empty());
        when(artifacts.cloneSource(
                eq(PROJECT_ID),
                eq(PARENT_RUN_ID),
                org.mockito.ArgumentMatchers.any(UUID.class)
        )).thenReturn(Mono.just(new StoredArtifact(
                "pushquality://corrected/source",
                "a".repeat(64),
                512
        )));
        when(correctedRuns.admit(any())).thenAnswer(invocation -> {
            AdmissionCommand command = invocation.getArgument(0);
            return Mono.just(new CreatedRun(
                    command.childRunId(),
                    command.parentRunId(),
                    ROOT_RUN_ID,
                    ORIGIN_ROW_ID,
                    RunType.ROW_CORRECTION,
                    RunStatus.VALIDATING,
                    false,
                    NOW
            ));
        });

        CreatedRun created = service.create(
                PARENT_RUN_ID,
                ROW_ID,
                "\"push-decision-7\"",
                "push-op-v1:corrected-run:g4:"
                        + "63000000-0000-0000-0000-000000000004",
                new Request(
                        ROW_EVALUATION_ID,
                        "  approved correction  "
                )
        ).block();

        assertThat(created).isNotNull();
        assertThat(created.runType()).isEqualTo(RunType.ROW_CORRECTION);
        ArgumentCaptor<AdmissionCommand> command =
                ArgumentCaptor.forClass(AdmissionCommand.class);
        verify(correctedRuns).admit(command.capture());
        assertThat(command.getValue().expectedParentDecisionVersion())
                .isEqualTo(7);
        assertThat(command.getValue().sourceRowId()).isEqualTo(ROW_ID);
        assertThat(command.getValue().rowEvaluationId())
                .isEqualTo(ROW_EVALUATION_ID);
        assertThat(command.getValue().actorId()).isEqualTo("auth0|owner");
        assertThat(command.getValue().sourceArtifactUri())
                .isEqualTo("pushquality://corrected/source");
        assertThat(command.getValue().selectedContentHash())
                .isEqualTo(EDITED_CONTENT_HASH);
        assertThat(command.getValue().correctionRetentionDeadline())
                .isEqualTo(NOW.plusSeconds(7_200));
        assertThat(command.getValue().correctionArtifactLocator())
                .contains("/runs/" + created.runId() + "/normalized/");
        assertThat(command.getValue().requestFingerprint())
                .matches("[0-9a-f]{64}");
        assertThat(command.getValue().operationGeneration()).isEqualTo(4L);
        assertThat(command.getValue().reasonFingerprint())
                .matches("[0-9a-f]{64}");
        ArgumentCaptor<PushCorrectedRunAuditPort.Event> auditEvent =
                ArgumentCaptor.forClass(
                        PushCorrectedRunAuditPort.Event.class
                );
        verify(audit).correctedRunAdmitted(auditEvent.capture());
        assertThat(auditEvent.getValue()).isEqualTo(
                new PushCorrectedRunAuditPort.Event(
                        PROJECT_ID,
                        created.runId(),
                        PARENT_RUN_ID,
                        ROW_ID,
                        ROW_EVALUATION_ID,
                        "auth0|owner",
                        NOW
                )
        );
    }

    @Test
    void exactReplayDoesNotCloneSource() {
        CreatedRun replay = new CreatedRun(
                UUID.randomUUID(),
                PARENT_RUN_ID,
                ROOT_RUN_ID,
                ORIGIN_ROW_ID,
                RunType.ROW_CORRECTION,
                RunStatus.COMPLETED,
                true,
                NOW
        );
        when(correctedRuns.findReplay(any())).thenReturn(Mono.just(replay));

        CreatedRun actual = service.create(
                PARENT_RUN_ID,
                ROW_ID,
                "7",
                "correct-run-replay",
                new Request(ROW_EVALUATION_ID, "approved correction")
        ).block();

        assertThat(actual).isEqualTo(replay);
        verify(artifacts, never()).cloneSource(any(), any(), any());
        verify(artifacts, never()).storeNormalizedRow(
                any(),
                any(),
                any(),
                any()
        );
        verify(correctedRuns, never()).admit(any());
        ArgumentCaptor<PushCorrectedRunAuditPort.Event> auditEvent =
                ArgumentCaptor.forClass(
                        PushCorrectedRunAuditPort.Event.class
                );
        verify(audit).correctedRunAdmitted(auditEvent.capture());
        assertThat(auditEvent.getValue().childRunId())
                .isEqualTo(replay.runId());
        assertThat(auditEvent.getValue().occurredAt()).isEqualTo(NOW);
    }

    @Test
    void rejectsNearExpirySelectionBeforePreparingArtifacts() {
        when(correctedRuns.findReplay(any())).thenReturn(Mono.empty());
        when(correctedRuns.findCorrectionSource(
                PROJECT_ID,
                PARENT_RUN_ID,
                ROW_ID,
                ROW_EVALUATION_ID
        )).thenReturn(Mono.just(new CorrectionSource(
                UUID.randomUUID(),
                EDITED_CONTENT_HASH,
                "pushquality://projects/"
                        + PROJECT_ID
                        + "/runs/"
                        + PARENT_RUN_ID
                        + "/normalized/"
                        + ORIGIN_ROW_ID,
                NOW.plusSeconds(29 * 60),
                true
        )));

        assertThatThrownBy(() -> service.create(
                PARENT_RUN_ID,
                ROW_ID,
                "7",
                "near-expiry",
                new Request(ROW_EVALUATION_ID, "approved correction")
        ).block())
                .isInstanceOf(PushQualityFailure.class)
                .satisfies(error -> assertThat(
                        ((PushQualityFailure) error)
                                .kind()
                ).isEqualTo(FailureKind.GONE))
                .hasMessageContaining(
                        "SOURCE_RETENTION_WINDOW_TOO_SHORT"
                );

        verify(artifacts, never()).cloneSource(any(), any(), any());
        verify(artifacts, never()).storeNormalizedRow(
                any(),
                any(),
                any(),
                any()
        );
        verify(correctedRuns, never()).admit(any());
    }

    @Test
    void failedAdmissionDeletesSourceAndExactChildCorrectionCopy() {
        when(correctedRuns.findReplay(any())).thenReturn(Mono.empty());
        when(artifacts.cloneSource(
                eq(PROJECT_ID),
                eq(PARENT_RUN_ID),
                any(UUID.class)
        )).thenReturn(Mono.just(new StoredArtifact(
                "pushquality://corrected/source",
                "a".repeat(64),
                512
        )));
        when(correctedRuns.admit(any())).thenReturn(Mono.error(
                new IllegalStateException("admission failed")
        ));

        assertThatThrownBy(() -> service.create(
                PARENT_RUN_ID,
                ROW_ID,
                "7",
                "failed-admission",
                new Request(ROW_EVALUATION_ID, "approved correction")
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("admission failed");

        ArgumentCaptor<AdmissionCommand> command =
                ArgumentCaptor.forClass(AdmissionCommand.class);
        verify(correctedRuns).admit(command.capture());
        verify(artifacts).deleteSource(
                PROJECT_ID,
                command.getValue().childRunId()
        );
        verify(artifacts).deleteNormalizedRows(
                PROJECT_ID,
                command.getValue().childRunId(),
                List.of(command.getValue().correctionArtifactId())
        );
    }

    @Test
    void requiresDecisionAndIdempotencyHeaders() {
        assertThatThrownBy(() -> service.create(
                PARENT_RUN_ID,
                ROW_ID,
                null,
                "key",
                new Request(ROW_EVALUATION_ID, "reason")
        )).isInstanceOf(PushQualityFailure.class)
                .satisfies(error -> assertThat(
                        ((PushQualityFailure) error).kind()
                ).isEqualTo(FailureKind.PRECONDITION_REQUIRED));

        assertThatThrownBy(() -> service.create(
                PARENT_RUN_ID,
                ROW_ID,
                "7",
                null,
                new Request(ROW_EVALUATION_ID, "reason")
        )).isInstanceOf(PushQualityFailure.class)
                .satisfies(error -> assertThat(
                        ((PushQualityFailure) error).kind()
                ).isEqualTo(FailureKind.PRECONDITION_REQUIRED));
    }

    private static Run parent() {
        return new Run(
                PARENT_RUN_ID,
                PROJECT_ID,
                "owner",
                "pushquality://parent/source",
                "a".repeat(64),
                new Preflight(
                        PreflightStatus.READY,
                        "UTF-8",
                        ",",
                        List.of("user_id", "title", "description"),
                        10,
                        20,
                        List.of(),
                        new ColumnMapping(
                                "user_id",
                                "title",
                                "description"
                        ),
                        List.of()
                ),
                UUID.randomUUID(),
                3,
                RunStatus.COMPLETED,
                1,
                10,
                10,
                91.0,
                "PASS",
                7,
                NOW.minusSeconds(60),
                NOW.minusSeconds(59),
                NOW.minusSeconds(50),
                NOW.minusSeconds(5),
                NOW.minusSeconds(5),
                null,
                ROOT_RUN_ID,
                ROOT_RUN_ID,
                RunType.FULL_RESCORE,
                4,
                "b".repeat(64),
                "c".repeat(64)
        );
    }
}
