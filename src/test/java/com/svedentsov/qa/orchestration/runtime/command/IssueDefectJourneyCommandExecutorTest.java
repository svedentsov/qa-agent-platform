package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.issues.application.service.IssueChatDefectJourneyService;
import com.svedentsov.qa.issues.application.service.IssueChatDefectJourneyService.ConfirmationOutcome;
import com.svedentsov.qa.issues.application.service.IssueChatDefectJourneyService.ConfirmationReceipt;
import com.svedentsov.qa.issues.application.service.IssueChatDefectJourneyService.PrepareRequest;
import com.svedentsov.qa.issues.application.service.IssueChatDefectJourneyService.PreviewReceipt;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IssueDefectJourneyCommandExecutorTest {

    private static final UUID SESSION_ID = UUID.fromString(
            "11111111-1111-4111-8111-111111111111"
    );
    private static final UUID BRANCH_ID = UUID.fromString(
            "22222222-2222-4222-8222-222222222222"
    );
    private static final UUID TURN_ID = UUID.fromString(
            "33333333-3333-4333-8333-333333333333"
    );
    private static final UUID ACTOR_ID = UUID.fromString(
            "44444444-4444-4444-8444-444444444444"
    );
    private static final UUID PROJECT_ID = UUID.fromString(
            "55555555-5555-4555-8555-555555555555"
    );
    private static final UUID PREVIEW_ID = UUID.fromString(
            "66666666-6666-4666-8666-666666666666"
    );
    private static final UUID ISSUE_ID = UUID.fromString(
            "77777777-7777-4777-8777-777777777777"
    );
    private static final UUID RECEIPT_ID = UUID.fromString(
            "88888888-8888-4888-8888-888888888888"
    );

    @Mock
    private IssueChatDefectJourneyService journeyService;

    private IssueDefectJourneyCommandExecutor executor;

    @BeforeEach
    void setUp() {
        executor = new IssueDefectJourneyCommandExecutor(journeyService);
    }

    @Test
    void preparesPreviewUsingAcceptedTurnAndTrustedActorWithoutCreatingIssue() {
        PreviewReceipt preview = preview();
        when(journeyService.prepare(any())).thenReturn(Mono.just(preview));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                                previewCommand(),
                                Map.of(),
                                runtimeState()
                        ))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                identity()
                        )))
                .assertNext(result -> {
                    assertThat(result.status())
                            .isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.summary())
                            .contains("Задача Issues ещё не создана")
                            .contains("operationId: " + PREVIEW_ID);
                    assertThat(result.newValue()).isEqualTo(PREVIEW_ID.toString());
                    assertThat(result.details())
                            .containsEntry("previewId", PREVIEW_ID.toString())
                            .containsEntry("projectId", PROJECT_ID.toString())
                            .containsEntry("issueCreated", false)
                            .containsEntry("state", "PENDING");
                })
                .verifyComplete();

        ArgumentCaptor<PrepareRequest> request = ArgumentCaptor.forClass(PrepareRequest.class);
        verify(journeyService).prepare(request.capture());
        assertThat(request.getValue())
                .extracting(
                        PrepareRequest::sessionId,
                        PrepareRequest::branchId,
                        PrepareRequest::turnId,
                        PrepareRequest::actorId,
                        PrepareRequest::requirementCode,
                        PrepareRequest::maximumAllowed,
                        PrepareRequest::actuallyAccepted
                )
                .containsExactly(
                        SESSION_ID,
                        BRANCH_ID,
                        TURN_ID,
                        ACTOR_ID,
                        "REQ-AE2E-20260726-140726-ACAAF5",
                        37,
                        38
                );
    }

    @Test
    void confirmationReturnsDurableIssueLinkAndReceipt() {
        when(journeyService.confirm(any())).thenReturn(Mono.just(new ConfirmationReceipt(
                ConfirmationOutcome.CREATED,
                PREVIEW_ID,
                PROJECT_ID,
                ISSUE_ID,
                RECEIPT_ID,
                "a".repeat(64),
                "b".repeat(64),
                "REQ-AE2E-20260726-140726-ACAAF5",
                "Нарушение ограничения количества заказа",
                "Форма принимает 38 единиц.",
                "Форма отклоняет 38 единиц.",
                true,
                Instant.parse("2026-07-27T12:00:00Z")
        )));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                                approvalCommand(),
                                Map.of(),
                                runtimeState()
                        ))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                identity()
                        )))
                .assertNext(result -> {
                    assertThat(result.status())
                            .isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.summary())
                            .contains("](/issues/" + ISSUE_ID + ")")
                            .contains("receiptId: " + RECEIPT_ID);
                    assertThat(result.details())
                            .containsEntry("outcome", "CREATED")
                            .containsEntry("issueId", ISSUE_ID.toString())
                            .containsEntry("receiptId", RECEIPT_ID.toString())
                            .containsEntry("atomic", true)
                            .containsEntry("created", true);
                })
                .verifyComplete();
    }

    @Test
    void confirmationWithoutPendingPreviewIsAControlledValidationFailure() {
        when(journeyService.confirm(any())).thenReturn(Mono.just(new ConfirmationReceipt(
                ConfirmationOutcome.NOT_FOUND,
                null,
                null,
                null,
                null,
                "",
                "",
                "",
                "",
                "",
                "",
                false,
                null
        )));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                                approvalCommand(),
                                Map.of(),
                                runtimeState()
                        ))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                identity()
                        )))
                .assertNext(result -> {
                    assertThat(result.status())
                            .isEqualTo(DeterministicCommandExecutionStatus.VALIDATION_FAILED);
                    assertThat(result.summary()).contains("нет ожидающего подтверждения");
                })
                .verifyComplete();
    }

    @Test
    void rejectsClientAssertedIdentityBeforeCallingService() {
        RequestIdentity untrusted = new RequestIdentity(
                "owner",
                ACTOR_ID.toString(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                RequestIdentity.TrustLevel.CLIENT_ASSERTED
        );

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                                previewCommand(),
                                Map.of(),
                                runtimeState()
                        ))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                untrusted
                        )))
                .assertNext(result -> assertThat(result.status())
                        .isEqualTo(DeterministicCommandExecutionStatus.VALIDATION_FAILED))
                .verifyComplete();
    }

    private PreviewReceipt preview() {
        return new PreviewReceipt(
                PREVIEW_ID,
                PROJECT_ID,
                "a".repeat(64),
                "PENDING",
                Instant.parse("2026-07-27T13:00:00Z"),
                true,
                "REQ-AE2E-20260726-140726-ACAAF5",
                37,
                38,
                List.of(
                        "Открыть форму оформления заказа.",
                        "Ввести количество 38 единиц.",
                        "Нажать кнопку «Подтвердить»."
                ),
                "Форма отклоняет 38 единиц.",
                "Форма принимает 38 единиц.",
                "Нарушение ограничения количества заказа",
                "Описание"
        );
    }

    private DeterministicCommandExtraction previewCommand() {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.ISSUES,
                DeterministicCommandIntent.CREATE,
                "issueDefectJourney",
                "REQ-AE2E-20260726-140726-ACAAF5",
                "preview",
                "REQ-AE2E-20260726-140726-ACAAF5",
                DeterministicCommandRisk.LOW,
                false,
                0.99d,
                "test",
                "preview",
                Map.of(
                        "requirementCode", "REQ-AE2E-20260726-140726-ACAAF5",
                        "maximumAllowed", "37",
                        "actuallyAccepted", "38"
                )
        );
    }

    private DeterministicCommandExtraction approvalCommand() {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.ISSUES,
                DeterministicCommandIntent.APPROVE,
                "issueDefectJourney",
                "",
                "approval",
                "APPROVED",
                DeterministicCommandRisk.MEDIUM,
                false,
                0.99d,
                "test",
                "approval",
                Map.of("journey", "CHAT_CONFIRMED_DEFECT")
        );
    }

    private AgentRuntimeState runtimeState() {
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(SESSION_ID),
                        new AgentRuntimeCorrelationIds.BranchId(BRANCH_ID),
                        new AgentRuntimeCorrelationIds.TurnId(TURN_ID)
                ),
                new AgentRuntimeCorrelationIds.TaskId(
                        UUID.fromString("99999999-9999-4999-8999-999999999999")
                ),
                new AgentRuntimeCorrelationIds.RunId(
                        UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa")
                ),
                null,
                null
        );
        return new AgentRuntimeState(
                null,
                new AgentContext(Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation)),
                null,
                List.of(),
                0
        );
    }

    private RequestIdentity identity() {
        return RequestIdentity.authenticated(
                "owner",
                ACTOR_ID.toString(),
                List.of("OWNER"),
                List.of(),
                List.of(PROJECT_ID.toString()),
                List.of()
        );
    }
}
