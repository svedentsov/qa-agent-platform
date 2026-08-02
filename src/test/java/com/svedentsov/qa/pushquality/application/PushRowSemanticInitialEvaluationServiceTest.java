package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .ExpectedReference;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchService
        .CreateSemanticBatchCommand;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .Command;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .Result;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .FailureDetails;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .SuccessDetails;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .TokenUsage;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.OutcomeState;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.RemediationOutcomeState;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageStatus;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.VerificationOutcomeState;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .PlanningRejection;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .StagePlan;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .UnprocessedItem;
import com.svedentsov.qa.pushquality.application.PushSemanticResultReducer
        .AcceptedCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimension;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimensionSignal;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ValidatedFindingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushRowSemanticInitialEvaluationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-07-29T00:00:00Z");
    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID ROW_EVALUATION_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );
    private static final UUID APPROVAL_ID = UUID.fromString(
            "40000000-0000-0000-0000-000000000001"
    );
    private static final String PRIVATE_SENTINEL =
            "private-row-content-sentinel";

    @Test
    void invokesInitialStagesInOrderThroughTheDurableApproval() {
        PushSemanticBatchService batches =
                mock(PushSemanticBatchService.class);
        PushSemanticAgentInvoker invoker =
                mock(PushSemanticAgentInvoker.class);
        PushSemanticTaskContractRegistry contracts =
                contracts();
        PushSemanticStagePlanner planner = planner(batches, contracts);
        List<CreateSemanticBatchCommand> materialized =
                new ArrayList<>();
        AtomicInteger sequence = new AtomicInteger();
        when(batches.createBatch(any())).thenAnswer(invocation -> {
            CreateSemanticBatchCommand command =
                    invocation.getArgument(0);
            materialized.add(command);
            return Mono.just(access(
                    command,
                    sequence.incrementAndGet()
            ));
        });
        when(invoker.invoke(any())).thenAnswer(invocation -> {
            Command command = invocation.getArgument(0);
            return Mono.just(success(command));
        });
        InMemoryAttemptPort attempts = new InMemoryAttemptPort();
        var service = service(planner, invoker, attempts);

        var outcome = service.evaluate(command(contracts)).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.state())
                .isEqualTo(OutcomeState.UNTRUSTED_CANDIDATES_READY);
        assertThat(outcome.acceptedFindingCount()).isZero();
        assertThat(outcome.freshVerificationRequired()).isTrue();
        assertThat(outcome.reviewRequired()).isTrue();
        assertThat(outcome.failureCode()).isNull();
        assertThat(outcome.provenance().plannedCalls()).isEqualTo(3);
        assertThat(outcome.provenance().executedCalls()).isEqualTo(3);
        assertThat(outcome.provenance().stages())
                .extracting(receipt -> receipt.taskType())
                .containsExactly(
                        SemanticTaskType.CLAIM_EXTRACT,
                        SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                        SemanticTaskType.TONE_SAFETY_CLASSIFY
                );
        assertThat(outcome.provenance().stages())
                .allSatisfy(receipt -> {
                    assertThat(receipt.status())
                            .isEqualTo(StageStatus.STORED);
                    assertThat(receipt.stageResultId()).isNotNull();
                    assertThat(receipt.inputTokens()).isEqualTo(101);
                    assertThat(receipt.outputTokens()).isEqualTo(19);
                });
        assertThat(materialized)
                .extracting(CreateSemanticBatchCommand::evaluationSubjectId)
                .containsOnly(ROW_EVALUATION_ID);
        assertThat(attempts.values())
                .hasSize(3)
                .allSatisfy(attempt -> {
                    assertThat(attempt.attemptId())
                            .isEqualTo(attempt.semanticExecutionId());
                    assertThat(attempt.status())
                            .isEqualTo(PushSemanticStageAttempt
                                    .AttemptStatus.COMPLETED);
                    assertThat(attempt.inputTokens()).isEqualTo(101);
                    assertThat(attempt.outputTokens()).isEqualTo(19);
                });

        InOrder order = inOrder(invoker);
        for (var receipt : outcome.provenance().stages()) {
            order.verify(invoker).invoke(argThat(actual ->
                    APPROVAL_ID.equals(actual.approvalId())
                            && receipt.semanticExecutionId().equals(
                            actual.semanticExecutionId()
                    )
                            && receipt.semanticBatchId().equals(
                            actual.batchAccess().semanticBatchId()
                    )
                            && receipt.taskType()
                            == actual.batchAccess().taskType()
            ));
        }
    }

    @Test
    void preservesBatchRunSubjectWhileBindingResultsToTheRowEvaluation() {
        PushSemanticBatchService batches =
                mock(PushSemanticBatchService.class);
        PushSemanticAgentInvoker invoker =
                mock(PushSemanticAgentInvoker.class);
        PushSemanticTaskContractRegistry contracts =
                contracts();
        PushSemanticStagePlanner planner = planner(batches, contracts);
        List<CreateSemanticBatchCommand> materialized =
                new ArrayList<>();
        AtomicInteger sequence = new AtomicInteger();
        when(batches.createBatch(any())).thenAnswer(invocation -> {
            CreateSemanticBatchCommand command =
                    invocation.getArgument(0);
            materialized.add(command);
            return Mono.just(access(
                    command,
                    sequence.incrementAndGet()
            ));
        });
        when(invoker.invoke(any())).thenAnswer(invocation -> {
            Command command = invocation.getArgument(0);
            return Mono.just(success(command));
        });
        var service = service(planner, invoker);
        EvaluationCommand rowCommand = command(contracts);
        EvaluationCommand batchCommand = new EvaluationCommand(
                rowCommand.projectId(),
                rowCommand.runId(),
                rowCommand.rowEvaluationId(),
                rowCommand.approvalId(),
                rowCommand.configFingerprint(),
                rowCommand.item(),
                rowCommand.taskVersions(),
                rowCommand.retentionDeadline(),
                rowCommand.semanticCachePolicy(),
                EvaluationSubjectType.BATCH_RUN,
                RUN_ID
        );

        var outcome = service.evaluate(batchCommand).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.state())
                .isEqualTo(OutcomeState.UNTRUSTED_CANDIDATES_READY);
        assertThat(outcome.rowEvaluationId())
                .isEqualTo(ROW_EVALUATION_ID);
        assertThat(materialized)
                .extracting(CreateSemanticBatchCommand::evaluationSubjectType)
                .containsOnly(EvaluationSubjectType.BATCH_RUN);
        assertThat(materialized)
                .extracting(CreateSemanticBatchCommand::evaluationSubjectId)
                .containsOnly(RUN_ID);
    }

    @Test
    void invokesFreshCandidateVerifierThroughSeparateDurableAttempt() {
        PushSemanticBatchService batches =
                mock(PushSemanticBatchService.class);
        PushSemanticAgentInvoker invoker =
                mock(PushSemanticAgentInvoker.class);
        PushSemanticTaskContractRegistry contracts = contracts();
        AtomicInteger sequence = new AtomicInteger();
        when(batches.createBatch(any())).thenAnswer(invocation -> {
            CreateSemanticBatchCommand batch =
                    invocation.getArgument(0);
            return Mono.just(access(
                    batch,
                    sequence.incrementAndGet()
            ));
        });
        when(invoker.invoke(any())).thenAnswer(invocation ->
                Mono.just(success(invocation.getArgument(0))));
        InMemoryAttemptPort attempts = new InMemoryAttemptPort();
        var service = service(
                planner(batches, contracts),
                invoker,
                attempts
        );
        EvaluationCommand command = command(contracts);
        var candidate = new LanguageVerificationCandidate(
                "8".repeat(64),
                command.item().itemRef(),
                command.item().contentHash(),
                new LanguageDimensionSignal(
                        LanguageDimension.CLARITY,
                        1,
                        LanguageRuleCode.UNCLEAR_MESSAGE,
                        new EvidenceSpan(
                                SemanticContentField.TITLE,
                                0,
                                7,
                                "private"
                        ),
                        RationaleCode.LOCAL_LANGUAGE_DEFECT
                )
        );

        var outcome = service.verifyCandidates(
                command,
                List.of(candidate)
        ).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.state())
                .as("outcome=%s", outcome)
                .isEqualTo(
                        VerificationOutcomeState.VERIFIED_OUTPUTS_READY
                );
        assertThat(outcome.candidateRefs())
                .containsExactly(candidate.candidateRef());
        assertThat(outcome.failureCode()).isNull();
        assertThat(outcome.provenance().plannedCalls()).isEqualTo(1);
        assertThat(outcome.provenance().executedCalls()).isEqualTo(1);
        assertThat(outcome.provenance().stages())
                .singleElement()
                .satisfies(receipt -> {
                    assertThat(receipt.taskType())
                            .isEqualTo(
                                    SemanticTaskType.FINDING_VERIFY
                            );
                    assertThat(receipt.status())
                            .isEqualTo(StageStatus.STORED);
                    assertThat(receipt.access().expectedReferences())
                            .singleElement()
                            .satisfies(reference ->
                                    assertThat(reference.candidateRef())
                                            .isEqualTo(
                                                    candidate
                                                            .candidateRef()
                                            ));
                });
        assertThat(attempts.values())
                .singleElement()
                .satisfies(attempt -> {
                    assertThat(attempt.taskType())
                            .isEqualTo(
                                    SemanticTaskType.FINDING_VERIFY
                            );
                    assertThat(attempt.status())
                            .isEqualTo(PushSemanticStageAttempt
                                    .AttemptStatus.COMPLETED);
                });
        verify(invoker).invoke(argThat(actual ->
                actual.batchAccess().taskType()
                        == SemanticTaskType.FINDING_VERIFY
                        && actual.batchAccess().expectedReferences()
                        .getFirst().candidateRef()
                        .equals(candidate.candidateRef())
        ));
    }

    @Test
    void invokesRemediationOnlyForReducerAcceptedCandidate() {
        PushSemanticBatchService batches =
                mock(PushSemanticBatchService.class);
        PushSemanticAgentInvoker invoker =
                mock(PushSemanticAgentInvoker.class);
        PushSemanticTaskContractRegistry contracts = contracts();
        AtomicInteger sequence = new AtomicInteger();
        when(batches.createBatch(any())).thenAnswer(invocation -> {
            CreateSemanticBatchCommand batch =
                    invocation.getArgument(0);
            return Mono.just(access(
                    batch,
                    sequence.incrementAndGet()
            ));
        });
        when(invoker.invoke(any())).thenAnswer(invocation ->
                Mono.just(success(invocation.getArgument(0))));
        InMemoryAttemptPort attempts = new InMemoryAttemptPort();
        var service = service(
                planner(batches, contracts),
                invoker,
                attempts
        );
        EvaluationCommand command = command(contracts);
        String candidateRef = "9".repeat(64);
        AcceptedCandidate accepted = mock(AcceptedCandidate.class);
        when(accepted.candidateRef()).thenReturn(candidateRef);
        when(accepted.validatedFinding()).thenReturn(
                new ValidatedFindingInput(
                        "semantic:" + candidateRef,
                        candidateRef,
                        command.item().itemRef(),
                        command.item().contentHash(),
                        "UNCLEAR_MESSAGE",
                        new EvidenceSpan(
                                SemanticContentField.TITLE,
                                0,
                                7,
                                "private"
                        ),
                        false
                )
        );

        var outcome = service.planRemediation(
                command,
                List.of(accepted)
        ).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.state())
                .isEqualTo(
                        RemediationOutcomeState
                                .REMEDIATION_OUTPUTS_READY
                );
        assertThat(outcome.candidateRefs())
                .containsExactly(candidateRef);
        assertThat(outcome.failureCode()).isNull();
        assertThat(outcome.provenance().stages())
                .singleElement()
                .satisfies(receipt -> {
                    assertThat(receipt.taskType())
                            .isEqualTo(
                                    SemanticTaskType.REMEDIATION_PLAN
                            );
                    assertThat(receipt.status())
                            .isEqualTo(StageStatus.STORED);
                    assertThat(receipt.access().expectedReferences())
                            .singleElement()
                            .satisfies(reference ->
                                    assertThat(reference.candidateRef())
                                            .isEqualTo(candidateRef));
                });
        assertThat(attempts.values())
                .singleElement()
                .satisfies(attempt -> {
                    assertThat(attempt.taskType())
                            .isEqualTo(
                                    SemanticTaskType.REMEDIATION_PLAN
                            );
                    assertThat(attempt.candidateRef())
                            .isEqualTo(candidateRef);
                    assertThat(attempt.status())
                            .isEqualTo(PushSemanticStageAttempt
                                    .AttemptStatus.COMPLETED);
                });
    }

    @Test
    void retriesProviderFailureWithFreshExecutionAndCompletes() {
        PushSemanticBatchService batches =
                mock(PushSemanticBatchService.class);
        PushSemanticAgentInvoker invoker =
                mock(PushSemanticAgentInvoker.class);
        PushSemanticTaskContractRegistry contracts =
                contracts();
        AtomicInteger sequence = new AtomicInteger();
        when(batches.createBatch(any())).thenAnswer(invocation -> {
            CreateSemanticBatchCommand command =
                    invocation.getArgument(0);
            return Mono.just(access(
                    command,
                    sequence.incrementAndGet()
            ));
        });
        List<SemanticTaskType> invoked = new ArrayList<>();
        AtomicInteger languageAttempts = new AtomicInteger();
        when(invoker.invoke(any())).thenAnswer(invocation -> {
            Command command = invocation.getArgument(0);
            invoked.add(command.batchAccess().taskType());
            if (command.batchAccess().taskType()
                    == SemanticTaskType.LANGUAGE_RELATION_EVALUATE
                    && languageAttempts.incrementAndGet() == 1) {
                return Mono.just(failure(
                        "SEMANTIC_PROVIDER_UNAVAILABLE",
                        true
                ));
            }
            return Mono.just(success(command));
        });
        InMemoryAttemptPort attempts = new InMemoryAttemptPort();
        InMemoryBudgetLedger budgets = new InMemoryBudgetLedger();
        PushSemanticCircuitBreaker breaker =
                new PushSemanticCircuitBreaker();
        var service = service(
                planner(batches, contracts),
                invoker,
                attempts,
                budgets,
                breaker
        );

        var outcome = service.evaluate(command(contracts)).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.state())
                .isEqualTo(OutcomeState.UNTRUSTED_CANDIDATES_READY);
        assertThat(outcome.failureCode()).isNull();
        assertThat(outcome.retryable()).isFalse();
        assertThat(outcome.acceptedFindingCount()).isZero();
        assertThat(outcome.provenance().plannedCalls()).isEqualTo(3);
        assertThat(outcome.provenance().executedCalls()).isEqualTo(3);
        assertThat(invoked).containsExactly(
                SemanticTaskType.CLAIM_EXTRACT,
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                SemanticTaskType.TONE_SAFETY_CLASSIFY
        );
        assertThat(budgets.reservations()).hasSize(4);
        assertThat(budgets.reservations())
                .extracting(SemanticBudgetLedgerPort.ReservationCommand
                        ::attemptId)
                .containsExactlyInAnyOrderElementsOf(
                        attempts.values().stream()
                                .map(PushSemanticStageAttempt::attemptId)
                                .toList()
                );
        List<PushSemanticStageAttempt> language = attempts.values()
                .stream()
                .filter(attempt -> attempt.taskType()
                        == SemanticTaskType.LANGUAGE_RELATION_EVALUATE)
                .toList();
        assertThat(language).hasSize(2);
        assertThat(language)
                .filteredOn(attempt -> attempt.taskType()
                        == SemanticTaskType.LANGUAGE_RELATION_EVALUATE
                        && attempt.attemptNumber() == 1)
                .singleElement()
                .satisfies(attempt -> {
                    assertThat(attempt.status())
                            .isEqualTo(PushSemanticStageAttempt
                                    .AttemptStatus.RETRYABLE_FAILURE);
                    assertThat(attempt.failureReason())
                            .isEqualTo(PushSemanticStageAttempt
                                    .FailureReason
                                    .TRANSPORT_UNAVAILABLE);
                });
        PushSemanticStageAttempt completed = language.stream()
                .filter(attempt -> attempt.attemptNumber() == 2)
                .findFirst()
                .orElseThrow();
        assertThat(completed.status())
                .isEqualTo(PushSemanticStageAttempt
                        .AttemptStatus.COMPLETED);
        assertThat(completed.failureReason()).isNull();
        PushSemanticStageAttempt first = language.stream()
                .filter(attempt -> attempt.attemptNumber() == 1)
                .findFirst()
                .orElseThrow();
        assertThat(completed.semanticExecutionId())
                .isNotEqualTo(first.semanticExecutionId());
        assertThat(completed.attemptId())
                .isEqualTo(completed.semanticExecutionId());
        assertThat(outcome.provenance().stages())
                .filteredOn(receipt -> receipt.taskType()
                        == SemanticTaskType.LANGUAGE_RELATION_EVALUATE)
                .singleElement()
                .satisfies(receipt ->
                        assertThat(receipt.semanticExecutionId())
                                .isEqualTo(
                                        completed.semanticExecutionId()
                                ));
        assertThat(outcome.toString())
                .doesNotContain(PRIVATE_SENTINEL);
        assertThat(breaker.activePermitCount()).isZero();
    }

    @Test
    void retriesSchemaOutputFailureEvenWhenAgentMarksItNonRetryable() {
        PushSemanticBatchService batches =
                mock(PushSemanticBatchService.class);
        PushSemanticAgentInvoker invoker =
                mock(PushSemanticAgentInvoker.class);
        PushSemanticTaskContractRegistry contracts =
                contracts();
        AtomicInteger sequence = new AtomicInteger();
        when(batches.createBatch(any())).thenAnswer(invocation -> {
            CreateSemanticBatchCommand command =
                    invocation.getArgument(0);
            return Mono.just(access(
                    command,
                    sequence.incrementAndGet()
            ));
        });
        AtomicInteger claimAttempts = new AtomicInteger();
        when(invoker.invoke(any())).thenAnswer(invocation -> {
            Command command = invocation.getArgument(0);
            if (command.batchAccess().taskType()
                    == SemanticTaskType.CLAIM_EXTRACT
                    && claimAttempts.incrementAndGet() == 1) {
                return Mono.just(failure(
                        "SEMANTIC_PROVIDER_OUTPUT_REJECTED_"
                                + "DTO_CONTRACT_REJECTED",
                        false
                ));
            }
            return Mono.just(success(command));
        });
        InMemoryAttemptPort attempts = new InMemoryAttemptPort();
        var service = service(
                planner(batches, contracts),
                invoker,
                attempts
        );

        var outcome = service.evaluate(command(contracts)).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.state())
                .isEqualTo(OutcomeState.UNTRUSTED_CANDIDATES_READY);
        assertThat(claimAttempts).hasValue(2);
        assertThat(attempts.values())
                .filteredOn(attempt -> attempt.taskType()
                        == SemanticTaskType.CLAIM_EXTRACT)
                .hasSize(2)
                .filteredOn(attempt -> attempt.attemptNumber() == 1)
                .singleElement()
                .satisfies(attempt -> {
                    assertThat(attempt.status())
                            .isEqualTo(PushSemanticStageAttempt
                                    .AttemptStatus.RETRYABLE_FAILURE);
                    assertThat(attempt.failureReason())
                            .isEqualTo(PushSemanticStageAttempt
                                    .FailureReason
                                    .SCHEMA_OUTPUT_INVALID);
                });
    }

    @Test
    void doesNotRetrySecurityResponseViolation() {
        PushSemanticBatchService batches =
                mock(PushSemanticBatchService.class);
        PushSemanticAgentInvoker invoker =
                mock(PushSemanticAgentInvoker.class);
        PushSemanticTaskContractRegistry contracts =
                contracts();
        AtomicInteger sequence = new AtomicInteger();
        when(batches.createBatch(any())).thenAnswer(invocation -> {
            CreateSemanticBatchCommand command =
                    invocation.getArgument(0);
            return Mono.just(access(
                    command,
                    sequence.incrementAndGet()
            ));
        });
        AtomicInteger invocations = new AtomicInteger();
        when(invoker.invoke(any())).thenAnswer(invocation -> {
            invocations.incrementAndGet();
            return Mono.just(failure(
                    "SEMANTIC_PROVIDER_RESPONSE_REJECTED_"
                            + "MODEL_MISMATCH",
                    false
            ));
        });
        InMemoryAttemptPort attempts = new InMemoryAttemptPort();
        var service = service(
                planner(batches, contracts),
                invoker,
                attempts
        );

        var outcome = service.evaluate(command(contracts)).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.state())
                .isEqualTo(OutcomeState.REVIEW_REQUIRED);
        assertThat(outcome.failureCode())
                .isEqualTo(
                        "SEMANTIC_PROVIDER_RESPONSE_REJECTED_MODEL_MISMATCH"
                );
        assertThat(invocations).hasValue(1);
        assertThat(attempts.values())
                .singleElement()
                .satisfies(attempt -> {
                    assertThat(attempt.status())
                            .isEqualTo(PushSemanticStageAttempt
                                    .AttemptStatus
                                    .REJECTED_BY_VALIDATOR);
                    assertThat(attempt.failureReason())
                            .isEqualTo(PushSemanticStageAttempt
                                    .FailureReason.SECURITY_VIOLATION);
                });
    }

    @Test
    void reducesUnexpectedErrorsAndResultFieldsToSafeFailureCodes()
            throws Exception {
        PushSemanticBatchService batches =
                mock(PushSemanticBatchService.class);
        PushSemanticAgentInvoker invoker =
                mock(PushSemanticAgentInvoker.class);
        PushSemanticTaskContractRegistry contracts =
                contracts();
        AtomicInteger sequence = new AtomicInteger();
        when(batches.createBatch(any())).thenAnswer(invocation -> {
            CreateSemanticBatchCommand command =
                    invocation.getArgument(0);
            return Mono.just(access(
                    command,
                    sequence.incrementAndGet()
            ));
        });
        when(invoker.invoke(any())).thenReturn(Mono.just(Result.failed(
                new FailureDetails(
                        "SEMANTIC_AGENT_RESULT_INVALID",
                        false,
                        TokenUsage.unavailable()
                )
        )));
        EvaluationCommand command = command(contracts);
        var service = service(planner(batches, contracts), invoker);

        var outcome = service.evaluate(command).block();
        String json = new ObjectMapper().writeValueAsString(outcome);

        assertThat(outcome).isNotNull();
        assertThat(outcome.state())
                .isEqualTo(OutcomeState.REVIEW_REQUIRED);
        assertThat(outcome.failureCode())
                .isEqualTo("SEMANTIC_AGENT_RESULT_INVALID");
        assertThat(outcome.acceptedFindingCount()).isZero();
        assertThat(json)
                .doesNotContain(
                        PRIVATE_SENTINEL,
                        command.item().title(),
                        command.item().description(),
                        APPROVAL_ID.toString()
                );
        assertThat(command.toString())
                .doesNotContain(
                        PRIVATE_SENTINEL,
                        command.item().title(),
                        command.item().description(),
                        APPROVAL_ID.toString()
                )
                .contains("privateContent=[REDACTED]");
        assertThat(command.item().toString())
                .doesNotContain(
                        command.item().title(),
                        command.item().description()
                )
                .contains("privateContent=[REDACTED]");
    }

    @Test
    void failsClosedBeforeMaterializationWhenPlanningIsIncomplete() {
        PushSemanticStagePlanner planner =
                mock(PushSemanticStagePlanner.class);
        PushSemanticAgentInvoker invoker =
                mock(PushSemanticAgentInvoker.class);
        PushSemanticTaskContractRegistry contracts =
                contracts();
        StagePlan incomplete = new StagePlan(
                PushSemanticStagePlanner.VERSION,
                List.of(),
                List.of(new UnprocessedItem(
                        "row-1",
                        null,
                        SemanticTaskType.CLAIM_EXTRACT,
                        PlanningRejection.CONTEXT_LIMIT_EXCEEDED
                )),
                new PushSemanticPlanningBudget.BudgetSnapshot(
                        0,
                        0,
                        0
                )
        );
        when(planner.planInitialStages(
                any(),
                any(),
                any(),
                any()
        )).thenReturn(incomplete);
        var service = service(planner, invoker);

        var outcome = service.evaluate(command(contracts)).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.state())
                .isEqualTo(OutcomeState.REVIEW_REQUIRED);
        assertThat(outcome.failureCode())
                .isEqualTo("SEMANTIC_INITIAL_PLAN_INCOMPLETE");
        assertThat(outcome.acceptedFindingCount()).isZero();
        verify(planner, never()).materialize(any());
        verify(invoker, never()).invoke(any());
    }

    @Test
    void cancellationAbandonsTheOwnedCircuitPermit() {
        PushSemanticBatchService batches =
                mock(PushSemanticBatchService.class);
        PushSemanticAgentInvoker invoker =
                mock(PushSemanticAgentInvoker.class);
        PushSemanticTaskContractRegistry contracts = contracts();
        AtomicInteger sequence = new AtomicInteger();
        when(batches.createBatch(any())).thenAnswer(invocation -> {
            CreateSemanticBatchCommand materialize =
                    invocation.getArgument(0);
            return Mono.just(access(
                    materialize,
                    sequence.incrementAndGet()
            ));
        });
        when(invoker.invoke(any())).thenReturn(Mono.never());
        PushSemanticCircuitBreaker breaker =
                new PushSemanticCircuitBreaker();
        var service = service(
                planner(batches, contracts),
                invoker,
                new InMemoryAttemptPort(),
                new InMemoryBudgetLedger(),
                breaker
        );

        StepVerifier.create(service.evaluate(command(contracts)))
                .then(() -> assertThat(breaker.activePermitCount())
                        .isEqualTo(1))
                .thenCancel()
                .verify();

        assertThat(breaker.activePermitCount()).isZero();
        assertThat(breaker.terminalReceiptCount()).isEqualTo(1);
    }

    private static PushRowSemanticInitialEvaluationService service(
            PushSemanticStagePlanner planner,
            PushSemanticAgentInvoker invoker
    ) {
        return service(planner, invoker, new InMemoryAttemptPort());
    }

    private static PushRowSemanticInitialEvaluationService service(
            PushSemanticStagePlanner planner,
            PushSemanticAgentInvoker invoker,
            InMemoryAttemptPort attempts
    ) {
        return service(
                planner,
                invoker,
                attempts,
                new InMemoryBudgetLedger(),
                new PushSemanticCircuitBreaker()
        );
    }

    private static PushRowSemanticInitialEvaluationService service(
            PushSemanticStagePlanner planner,
            PushSemanticAgentInvoker invoker,
            InMemoryAttemptPort attempts,
            InMemoryBudgetLedger budgets
    ) {
        return service(
                planner,
                invoker,
                attempts,
                budgets,
                new PushSemanticCircuitBreaker()
        );
    }

    private static PushRowSemanticInitialEvaluationService service(
            PushSemanticStagePlanner planner,
            PushSemanticAgentInvoker invoker,
            InMemoryAttemptPort attempts,
            InMemoryBudgetLedger budgets,
            PushSemanticCircuitBreaker breaker
    ) {
        PushSemanticStageRuntimeCoordinator runtime =
                new PushSemanticStageRuntimeCoordinator(
                        attempts,
                        budgets,
                        new PushSemanticRetryPolicy(),
                        breaker,
                        com.svedentsov.qa.pushquality.infrastructure
                                .PushQualityOperationalMetrics.noop()
                );
        return new PushRowSemanticInitialEvaluationService(
                planner,
                invoker,
                runtime,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    private static PushSemanticStagePlanner planner(
            PushSemanticBatchService batches,
            PushSemanticTaskContractRegistry contracts
    ) {
        return new PushSemanticStagePlanner(
                batches,
                new PushSemanticPromptEnvelopeFactory(contracts),
                contracts
        );
    }

    private static PushSemanticTaskContractRegistry contracts() {
        return new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
        );
    }

    private static EvaluationCommand command(
            PushSemanticTaskContractRegistry contracts
    ) {
        return new EvaluationCommand(
                PROJECT_ID,
                RUN_ID,
                ROW_EVALUATION_ID,
                APPROVAL_ID,
                "3".repeat(64),
                new SemanticContentItem(
                        "row-1",
                        "4".repeat(64),
                        "ru-RU",
                        "promo",
                        "android-v1",
                        PRIVATE_SENTINEL + "-title",
                        PRIVATE_SENTINEL + "-description",
                        List.of("HAS_DISCOUNT_CLAIM")
                ),
                versions(contracts),
                NOW.plusSeconds(3_600)
        );
    }

    private static Map<SemanticTaskType, PushSemanticBatchVersions> versions(
            PushSemanticTaskContractRegistry contracts
    ) {
        EnumMap<SemanticTaskType, PushSemanticBatchVersions> versions =
                new EnumMap<>(SemanticTaskType.class);
        for (SemanticTaskType taskType : SemanticTaskType.values()) {
            var contract = contracts.require(taskType);
            versions.put(taskType, new PushSemanticBatchVersions(
                    "push-content-v1",
                    contract.rubric().promptVersion(),
                    "1".repeat(64),
                    contract.rubric().rubricVersion(),
                    contract.rubric().rubricDigest(),
                    contract.outputSchema().outputContractVersion(),
                    contract.outputSchema().schemaDigest(),
                    "gpt-oss-20b-local-v1",
                    "2".repeat(64),
                    "gpt-oss-20b-ru-v1",
                    "push-remediation-v1",
                    PushSemanticBatchSanitizer.VERSION,
                    "content-only-v1"
            ));
        }
        return Map.copyOf(versions);
    }

    private static PushSemanticBatchAccess access(
            CreateSemanticBatchCommand command,
            int sequence
    ) {
        SemanticTaskInput input = command.taskInput();
        List<ExpectedReference> references = switch (input) {
            case ContentTaskInput content -> content.items().stream()
                    .map(item -> new ExpectedReference(
                            item.itemRef(),
                            item.contentHash(),
                            null
                    ))
                    .toList();
            case FindingVerifyTaskInput verification ->
                    List.of(new ExpectedReference(
                            verification.item().itemRef(),
                            verification.item().contentHash(),
                            verification.candidate().candidateRef()
                    ));
            case RemediationTaskInput remediation ->
                    List.of(new ExpectedReference(
                    remediation.item().itemRef(),
                    remediation.item().contentHash(),
                    remediation.validatedFinding().candidateRef()
            ));
        };
        return new PushSemanticBatchAccess(
                command.projectId(),
                command.runId(),
                command.evaluationSubjectType(),
                command.evaluationSubjectId(),
                new UUID(10L, sequence),
                new UUID(20L, sequence),
                command.taskInput().taskType(),
                command.configFingerprint(),
                PushSemanticTaskInputFingerprint.digest(input),
                command.versions(),
                command.retentionDeadline(),
                references
        );
    }

    private static Result success(Command command) {
        return Result.succeeded(new SuccessDetails(
                command.semanticExecutionId(),
                command.batchAccess().semanticBatchId(),
                command.batchAccess().taskType(),
                new UUID(
                        30L,
                        command.batchAccess().semanticBatchId()
                                .getLeastSignificantBits()
                ),
                "5".repeat(64),
                1,
                false,
                "6".repeat(64),
                "6".repeat(64),
                "7".repeat(64),
                true,
                TokenUsage.confirmed(101, 19),
                com.svedentsov.qa.pushquality.domain
                        .PushRowDetailContracts.CacheStatus.MISS,
                "8".repeat(64),
                null,
                null
        ));
    }

    private static Result failure(String code, boolean retryable) {
        return Result.failed(new FailureDetails(
                code,
                retryable,
                TokenUsage.unavailable()
        ));
    }

    private static final class InMemoryAttemptPort
            implements PushSemanticStageAttemptPort {

        private final Map<UUID, PushSemanticStageAttempt> values =
                new ConcurrentHashMap<>();

        @Override
        public Mono<AttemptWriteResult> putQueuedIfAbsent(
                PushSemanticStageAttempt attempt
        ) {
            PushSemanticStageAttempt previous = values.putIfAbsent(
                    attempt.attemptId(),
                    attempt
            );
            PushSemanticStageAttempt stored = previous == null
                    ? attempt
                    : previous;
            if (!stored.sameImmutableIdentity(attempt)) {
                return Mono.error(new IllegalStateException(
                        "attempt identity mismatch"
                ));
            }
            return Mono.just(new AttemptWriteResult(
                    stored,
                    previous != null
            ));
        }

        @Override
        public Mono<PushSemanticStageAttempt> markRunning(
                PushSemanticStageAttempt running
        ) {
            values.put(running.attemptId(), running);
            return Mono.just(running);
        }

        @Override
        public Mono<PushSemanticStageAttempt> finish(
                PushSemanticStageAttempt terminal
        ) {
            values.put(terminal.attemptId(), terminal);
            return Mono.just(terminal);
        }

        @Override
        public Mono<PushSemanticStageAttempt> find(UUID attemptId) {
            return Mono.justOrEmpty(values.get(attemptId));
        }

        private List<PushSemanticStageAttempt> values() {
            return List.copyOf(values.values());
        }
    }

    private static final class InMemoryBudgetLedger
            implements SemanticBudgetLedgerPort {

        private final Map<UUID, ReservationCommand> reservations =
                new ConcurrentHashMap<>();
        private final Map<UUID, UsageTelemetry> usages =
                new ConcurrentHashMap<>();

        @Override
        public Mono<ReservationDecision> reserve(
                ReservationCommand command
        ) {
            ReservationCommand previous = reservations.putIfAbsent(
                    command.attemptId(),
                    command
            );
            if (previous != null && !previous.equals(command)) {
                return Mono.error(new IllegalStateException(
                        "budget reservation identity mismatch"
                ));
            }
            return Mono.just(new ReservationDecision(
                    true,
                    previous != null,
                    null,
                    currentSnapshot()
            ));
        }

        @Override
        public Mono<UsageWriteResult> recordUsage(
                UsageTelemetry telemetry
        ) {
            UsageTelemetry previous = usages.putIfAbsent(
                    telemetry.attemptId(),
                    telemetry
            );
            if (previous != null && !previous.equals(telemetry)) {
                return Mono.error(new IllegalStateException(
                        "budget usage identity mismatch"
                ));
            }
            return Mono.just(new UsageWriteResult(
                    telemetry.attemptId(),
                    telemetry.inputTokens(),
                    telemetry.outputTokens(),
                    previous != null,
                    NOW
            ));
        }

        @Override
        public Mono<BudgetSnapshot> snapshot(
                UUID projectId,
                UUID runId,
                UUID rowEvaluationId
        ) {
            return Mono.just(currentSnapshot());
        }

        private BudgetSnapshot currentSnapshot() {
            List<ReservationCommand> values = reservations();
            long tokens = values.stream()
                    .mapToLong(ReservationCommand::reservedTokens)
                    .sum();
            int verifier = (int) values.stream()
                    .filter(value -> value.taskType()
                            == SemanticTaskType.FINDING_VERIFY)
                    .count();
            int remediation = (int) values.stream()
                    .filter(value -> value.taskType()
                            == SemanticTaskType.REMEDIATION_PLAN)
                    .count();
            return new BudgetSnapshot(
                    NOW,
                    values.size(),
                    tokens,
                    0,
                    0,
                    usages.size(),
                    values.size(),
                    tokens,
                    verifier,
                    remediation,
                    0,
                    0,
                    usages.size()
            );
        }

        private List<ReservationCommand> reservations() {
            return List.copyOf(reservations.values());
        }
    }

}
