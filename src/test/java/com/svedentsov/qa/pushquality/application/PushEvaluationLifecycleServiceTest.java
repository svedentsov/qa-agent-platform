package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.application.PushEvaluationCommandPort.DeleteTarget;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CancelRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.DeleteRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.Disposition;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.ExpireDraft;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.RetryTechnicalFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import com.svedentsov.qa.shared.exception.NotFoundException;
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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluationLifecycleServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "53000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "53000000-0000-0000-0000-000000000002"
    );
    private static final Instant NOW = Instant.parse("2026-07-28T08:00:00Z");

    private PushProjectScopeAuthorizer authorizer;
    private PushRunRepositoryPort runs;
    private PushEvaluationQueryPort queries;
    private PushEvaluationCommandPort commands;
    private PushEvaluationControlPort controls;
    private PushEvaluationLifecycleService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        runs = mock(PushRunRepositoryPort.class);
        queries = mock(PushEvaluationQueryPort.class);
        commands = mock(PushEvaluationCommandPort.class);
        controls = mock(PushEvaluationControlPort.class);
        service = new PushEvaluationLifecycleService(
                authorizer,
                runs,
                queries,
                commands,
                controls,
                Clock.fixed(NOW.minusSeconds(86_400), ZoneOffset.UTC)
        );
        when(runs.findById(RUN_ID)).thenReturn(Mono.just(run()));
        when(commands.findDeleteTarget(RUN_ID)).thenReturn(Mono.just(
                new DeleteTarget(RUN_ID, PROJECT_ID, 1)
        ));
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
                RequestIdentity.authenticated(
                        "owner",
                        "auth0|owner-1",
                        List.of("USER"),
                        List.of(),
                        List.of(PROJECT_ID.toString()),
                        List.of()
                )
        ));
    }

    @Test
    void statusAtomicallyExpiresDraftAtExactDeadlineAndRequeriesProjection() {
        StatusProjection due = status(RunStatus.UPLOADED, SourceState.EXPIRED, NOW);
        StatusProjection cancelled = status(
                RunStatus.CANCELLED,
                SourceState.EXPIRED,
                NOW
        );
        when(queries.findStatus(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(due), Mono.just(cancelled));
        when(commands.expireDraft(any())).thenReturn(Mono.just(new CommandResult(
                PROJECT_ID,
                RUN_ID,
                CommandType.DRAFT_EXPIRE,
                RunStatus.CANCELLED,
                null,
                null,
                "DRAFT_EXPIRED",
                NOW,
                Disposition.APPLIED
        )));

        StatusProjection result = service.status(RUN_ID).block();

        assertThat(result).isEqualTo(cancelled);
        ArgumentCaptor<ExpireDraft> command = ArgumentCaptor.forClass(ExpireDraft.class);
        verify(commands).expireDraft(command.capture());
        assertThat(command.getValue().actorId()).isEqualTo("push-quality-retention");
        assertThat(command.getValue().occurredAt()).isEqualTo(NOW);
    }

    @Test
    void missingAndUnauthorizedRunsUseTheSameSafeNotFoundResponse() {
        when(runs.findById(RUN_ID)).thenReturn(Mono.empty());
        Throwable missing = capture(service.status(RUN_ID));

        when(runs.findById(RUN_ID)).thenReturn(Mono.just(run()));
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.error(
                new NotFoundException("different project-specific message")
        ));
        Throwable unauthorized = capture(service.status(RUN_ID));

        assertThat(missing).isInstanceOf(NotFoundException.class);
        assertThat(unauthorized).isInstanceOf(NotFoundException.class);
        assertThat(missing.getMessage()).isEqualTo("Evaluation run not found");
        assertThat(unauthorized.getMessage()).isEqualTo(missing.getMessage());
    }

    @Test
    void cancelUsesTrustedHumanActorAndReturnsFreshStatus() {
        StatusProjection cancelled = status(
                RunStatus.CANCELLED,
                SourceState.AVAILABLE,
                NOW.plusSeconds(10)
        );
        when(commands.cancel(any())).thenReturn(Mono.just(new CommandResult(
                PROJECT_ID,
                RUN_ID,
                CommandType.CANCEL,
                RunStatus.CANCELLED,
                null,
                null,
                "USER_CANCELLED",
                NOW,
                Disposition.APPLIED
        )));
        when(queries.findStatus(PROJECT_ID, RUN_ID)).thenReturn(Mono.just(cancelled));

        assertThat(service.cancel(RUN_ID).block()).isEqualTo(cancelled);
        ArgumentCaptor<CancelRun> command = ArgumentCaptor.forClass(CancelRun.class);
        verify(commands).cancel(command.capture());
        assertThat(command.getValue().actorId()).isEqualTo("auth0|owner-1");
        assertThat(command.getValue().reasonCode()).isEqualTo("USER_CANCELLED");
    }

    @Test
    void pauseAndResumeUseTrustedActorAndReturnFreshStatus() {
        StatusProjection evaluating = status(
                RunStatus.EVALUATING,
                SourceState.AVAILABLE,
                NOW.plusSeconds(10)
        );
        when(controls.requestPause(any())).thenReturn(Mono.empty());
        when(controls.resume(any())).thenReturn(Mono.empty());
        when(queries.findStatus(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(evaluating));

        assertThat(service.pause(RUN_ID).block()).isEqualTo(evaluating);
        assertThat(service.resume(RUN_ID).block()).isEqualTo(evaluating);

        ArgumentCaptor<PushEvaluationControlPort.ControlCommand> command =
                ArgumentCaptor.forClass(
                        PushEvaluationControlPort.ControlCommand.class
                );
        verify(controls).requestPause(command.capture());
        verify(controls).resume(any());
        assertThat(command.getValue().actorId()).isEqualTo("auth0|owner-1");
        assertThat(command.getValue().projectId()).isEqualTo(PROJECT_ID);
        assertThat(command.getValue().runId()).isEqualTo(RUN_ID);
    }

    @Test
    void deleteUsesTrustedHumanActorAndDoesNotExposeDeletedProjection() {
        when(commands.delete(any())).thenReturn(Mono.just(new CommandResult(
                PROJECT_ID,
                RUN_ID,
                CommandType.DELETE,
                RunStatus.CANCELLED,
                null,
                null,
                "USER_DELETED",
                NOW,
                Disposition.APPLIED
        )));

        service.delete(RUN_ID).block();

        ArgumentCaptor<DeleteRun> command =
                ArgumentCaptor.forClass(DeleteRun.class);
        verify(commands).delete(command.capture());
        assertThat(command.getValue().actorId()).isEqualTo("auth0|owner-1");
        assertThat(command.getValue().occurredAt())
                .isEqualTo(NOW.minusSeconds(86_400));
        verify(queries, never()).findStatus(any(), any());
        verify(runs, never()).findById(RUN_ID);
    }

    @Test
    void deleteReplaysAfterTheActiveProductProjectionDisappears() {
        when(runs.findById(RUN_ID)).thenReturn(Mono.empty());
        when(commands.delete(any())).thenReturn(Mono.just(new CommandResult(
                PROJECT_ID,
                RUN_ID,
                CommandType.DELETE,
                RunStatus.COMPLETED,
                null,
                null,
                "USER_DELETED",
                NOW,
                Disposition.REPLAYED
        )));

        service.delete(RUN_ID).block();

        verify(commands).findDeleteTarget(RUN_ID);
        verify(commands).delete(any());
        verify(runs, never()).findById(RUN_ID);
    }

    @Test
    void retryRequiresBoundedKeyAndHashesItBeforePersistence() {
        when(commands.retryTechnicalFailure(any())).thenAnswer(invocation ->
                Mono.just(new CommandResult(
                        PROJECT_ID,
                        RUN_ID,
                        CommandType.TECHNICAL_RETRY,
                        RunStatus.EVALUATING,
                        "QUEUED",
                        17,
                        "USER_TECHNICAL_RETRY",
                        NOW,
                        Disposition.APPLIED
                )));

        assertThatThrownBy(() -> service.retry(RUN_ID, " "))
                .isInstanceOfSatisfying(
                        PushQualityFailure.class,
                        error -> assertThat(error.kind())
                                .isEqualTo(FailureKind.BAD_REQUEST)
                );
        verify(commands, never()).retryTechnicalFailure(any());

        service.retry(RUN_ID, "stable-retry-key").block();

        ArgumentCaptor<RetryTechnicalFailure> command =
                ArgumentCaptor.forClass(RetryTechnicalFailure.class);
        verify(commands).retryTechnicalFailure(command.capture());
        assertThat(command.getValue().idempotencyKeyHash())
                .isEqualTo("0be998341e3864b3a5531e122b703e435ba9b93dd7a8d7451269b574ecf9a984");
        assertThat(command.getValue().actorId()).isEqualTo("auth0|owner-1");
        assertThat(command.getValue().operationGeneration()).isZero();
        assertThat(command.getValue().requestFingerprint()).isEqualTo(
                com.svedentsov.qa.pushquality.domain.PushOperationContracts
                        .framedFingerprint(
                                "push-run-technical-retry-v1",
                                PROJECT_ID.toString(),
                                RUN_ID.toString(),
                                "USER_TECHNICAL_RETRY"
                        )
        );

        clearInvocations(commands);
        service.retry(
                RUN_ID,
                "push-op-v1:run-retry:g7:"
                        + "53000000-0000-0000-0000-000000000007"
        ).block();
        verify(commands).retryTechnicalFailure(command.capture());
        assertThat(command.getValue().operationGeneration()).isEqualTo(7L);
        assertThat(command.getValue().requestFingerprint())
                .matches("[0-9a-f]{64}");
    }

    @Test
    void invalidPageIsRejectedBeforeAuthorizationOrDatabaseRead() {
        assertThatThrownBy(() -> service.rows(RUN_ID, -1, 50))
                .isInstanceOf(PushQualityFailure.class);

        verify(queries, never()).findRows(any(), any(), anyInt(), anyInt());
    }

    @Test
    void historyIsProjectAuthorizedAndKeepsNewestFirstPage() {
        RunHistoryItem item = new RunHistoryItem(
                RUN_ID,
                "a".repeat(64),
                "push-quality-test.csv",
                SourceState.AVAILABLE,
                RunStatus.COMPLETED,
                1,
                3,
                3,
                153,
                153,
                 1200,
                 642,
                 3,
                 1_500,
                 3,
                 400L,
                 1_100L,
                 1_000.0,
                 194.5,
                 3,
                 1_600L,
                 100L,
                 300L,
                 500L,
                 400L,
                 800.0,
                 1_000.0,
                 80_000,
                 84.5,
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluationAggregationContracts.Verdict.REVIEW,
                RunType.INITIAL,
                NOW.minusSeconds(120),
                NOW.minusSeconds(100),
                NOW.minusSeconds(20),
                NOW.minusSeconds(20)
        );
        RunHistoryPage page = new RunHistoryPage(
                PROJECT_ID,
                0,
                20,
                1,
                1,
                List.of(item)
        );
        when(queries.findHistory(PROJECT_ID, 0, 20))
                .thenReturn(Mono.just(page));

        assertThat(service.history(PROJECT_ID, 0, 20).block())
                .isEqualTo(page);

        verify(authorizer).requireProjectAccess(PROJECT_ID);
        verify(queries).findHistory(PROJECT_ID, 0, 20);
    }

    @Test
    void historyAcceptsPublishedMaximumAndRejectsTheNextSize() {
        RunHistoryPage maximum = new RunHistoryPage(
                PROJECT_ID,
                0,
                PushEvaluationPageLimits.HISTORY_MAX_PAGE_SIZE,
                0,
                0,
                List.of()
        );
        when(queries.findHistory(
                PROJECT_ID,
                0,
                PushEvaluationPageLimits.HISTORY_MAX_PAGE_SIZE
        )).thenReturn(Mono.just(maximum));

        assertThat(service.history(
                PROJECT_ID,
                0,
                PushEvaluationPageLimits.HISTORY_MAX_PAGE_SIZE
        ).block()).isEqualTo(maximum);

        clearInvocations(authorizer, queries);
        assertThatThrownBy(() -> service.history(
                PROJECT_ID,
                0,
                PushEvaluationPageLimits.HISTORY_MAX_PAGE_SIZE + 1
        ))
                .isInstanceOf(PushQualityFailure.class)
                .hasMessageContaining("between one and 200");
        verify(authorizer, never()).requireProjectAccess(any());
        verify(queries, never()).findHistory(
                any(),
                anyInt(),
                anyInt()
        );
    }

    private static Throwable capture(Mono<?> source) {
        try {
            source.block();
            throw new AssertionError("Expected failure");
        } catch (Throwable error) {
            return error;
        }
    }

    private static Run run() {
        return new Run(
                RUN_ID,
                PROJECT_ID,
                "owner-1",
                "pushquality://private/source",
                "a".repeat(64),
                preflight(),
                null,
                null,
                RunStatus.UPLOADED,
                0,
                1,
                0,
                null,
                null,
                0,
                NOW.minusSeconds(60),
                NOW.minusSeconds(60),
                null,
                NOW.minusSeconds(60),
                null,
                null,
                RunType.INITIAL,
                0,
                null,
                null
        );
    }

    private static StatusProjection status(
            RunStatus status,
            SourceState sourceState,
            Instant deadline
    ) {
        return new StatusProjection(
                RUN_ID,
                PROJECT_ID,
                "a".repeat(64),
                sourceState,
                deadline,
                preflight(),
                status,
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
                status == RunStatus.UPLOADED ? 0 : 1,
                NOW.minusSeconds(60),
                NOW.minusSeconds(60),
                null,
                NOW,
                status == RunStatus.CANCELLED ? NOW : null,
                null,
                null,
                List.of(),
                NOW
        );
    }

    private static Preflight preflight() {
        return new Preflight(
                PreflightStatus.READY,
                "UTF-8",
                ",",
                List.of("user_id", "title", "description"),
                1,
                20,
                InputSchemaSnapshot.v2(),
                List.of()
        );
    }
}
