package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .ExpectedReference;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.RemediationOutcome;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService
        .RemediationOutcomeState;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.SemanticProvenance;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageReceipt;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageStatus;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.AcceptedCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .AbstainReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationSelection;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ValidatedFindingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationReason;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationStatus;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushRowSemanticRemediationResultValidatorTest {

    private static final Instant NOW =
            Instant.parse("2026-07-29T15:00:00Z");
    private static final UUID EXECUTION_ID = UUID.fromString(
            "93000000-0000-0000-0000-000000000001"
    );
    private static final UUID BATCH_ID = UUID.fromString(
            "93000000-0000-0000-0000-000000000002"
    );
    private static final UUID RESULT_ID = UUID.fromString(
            "93000000-0000-0000-0000-000000000003"
    );

    @Test
    void reopensAndGroundsCanonicalRemediationOutput() {
        PushSemanticTaskContractRegistry contracts = contracts();
        EvaluationCommand command = command(contracts);
        String candidateRef = "8".repeat(64);
        AcceptedCandidate accepted = accepted(command, candidateRef);
        RemediationTaskInput input = new RemediationTaskInput(
                command.item(),
                accepted.validatedFinding()
        );
        PushSemanticBatchAccess access = access(
                command,
                candidateRef,
                input
        );
        StageReceipt receipt = receipt(access);
        RemediationOutcome outcome = outcome(
                command,
                candidateRef,
                receipt
        );
        RemediationPlanOutput output = new RemediationPlanOutput(
                access.versions().outputSchemaVersion(),
                List.of(new RemediationItemResult(
                        candidateRef,
                        ItemResultStatus.ABSTAIN,
                        null,
                        AbstainReason.INSUFFICIENT_CONTEXT
                ))
        );
        PushSemanticStageResultReadPort results =
                mock(PushSemanticStageResultReadPort.class);
        when(results.read(
                access,
                RESULT_ID,
                EXECUTION_ID,
                EXECUTION_ID,
                "9".repeat(64)
        )).thenReturn(Mono.just(output));
        var validator = new PushRowSemanticRemediationResultValidator(
                results,
                new PushSemanticOutputValidator(),
                new PushEvidenceGroundingValidator()
        );

        var validated = validator.validate(
                command,
                List.of(accepted),
                outcome
        ).block();

        assertThat(validated).isNotNull();
        assertThat(validated.stages())
                .singleElement()
                .satisfies(stage -> {
                    assertThat(stage.accepted()).isSameAs(accepted);
                    assertThat(stage.receipt()).isEqualTo(receipt);
                    assertThat(stage.grounded().validated().output())
                            .isInstanceOfSatisfying(
                                    RemediationPlanOutput.class,
                                    canonical -> assertThat(
                                            canonical.results()
                                                    .getFirst()
                                                    .selection()
                                                    .actionCode()
                                    ).isEqualTo(
                                            RemediationAction
                                                    .CLARIFY_BENEFIT_AND_ACTION
                                    )
                            );
                });
        assertThat(validated.toString())
                .doesNotContain(
                        command.item().title(),
                        command.item().description()
                )
                .contains("privateOutputs=[REDACTED]");
    }

    @Test
    void replacesNotApplicableSelectionFromValidatedFindingScope() {
        PushSemanticTaskContractRegistry contracts = contracts();
        EvaluationCommand command = command(contracts);
        String candidateRef = "8".repeat(64);
        AcceptedCandidate accepted = accepted(command, candidateRef);
        RemediationTaskInput input = new RemediationTaskInput(
                command.item(),
                accepted.validatedFinding()
        );
        PushSemanticBatchAccess access = access(
                command,
                candidateRef,
                input
        );
        RemediationPlanOutput output = new RemediationPlanOutput(
                access.versions().outputSchemaVersion(),
                List.of(new RemediationItemResult(
                        candidateRef,
                        ItemResultStatus.COMPLETED,
                        new RemediationSelection(
                                RemediationStatus.NOT_APPLICABLE,
                                RemediationReason.NO_ACTION_REQUIRED,
                                null,
                                List.of(),
                                List.of()
                        ),
                        null
                ))
        );
        PushSemanticStageResultReadPort results =
                mock(PushSemanticStageResultReadPort.class);
        when(results.read(
                access,
                RESULT_ID,
                EXECUTION_ID,
                EXECUTION_ID,
                "9".repeat(64)
        )).thenReturn(Mono.just(output));
        var validator = new PushRowSemanticRemediationResultValidator(
                results,
                new PushSemanticOutputValidator(),
                new PushEvidenceGroundingValidator()
        );

        var validated = validator.validate(
                command,
                List.of(accepted),
                outcome(command, candidateRef, receipt(access))
        ).block();

        assertThat(validated).isNotNull();
        assertThat(validated.stages().getFirst()
                .grounded().validated().output())
                .isInstanceOfSatisfying(
                        RemediationPlanOutput.class,
                        canonical -> assertThat(
                                canonical.results().getFirst()
                                        .selection().actionCode()
                        ).isEqualTo(
                                RemediationAction
                                        .CLARIFY_BENEFIT_AND_ACTION
                        )
                );
    }

    @Test
    void rejectsAcceptedCandidateSubstitutionBeforePrivateRead() {
        PushSemanticTaskContractRegistry contracts = contracts();
        EvaluationCommand command = command(contracts);
        String candidateRef = "8".repeat(64);
        AcceptedCandidate accepted = accepted(command, candidateRef);
        RemediationTaskInput input = new RemediationTaskInput(
                command.item(),
                accepted.validatedFinding()
        );
        RemediationOutcome outcome = outcome(
                command,
                candidateRef,
                receipt(access(command, candidateRef, input))
        );
        PushSemanticStageResultReadPort results =
                mock(PushSemanticStageResultReadPort.class);
        var validator = new PushRowSemanticRemediationResultValidator(
                results,
                new PushSemanticOutputValidator(),
                new PushEvidenceGroundingValidator()
        );

        assertThatThrownBy(() -> validator.validate(
                command,
                List.of(accepted(command, "7".repeat(64))),
                outcome
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("binding mismatch");
        verifyNoInteractions(results);
    }

    private static AcceptedCandidate accepted(
            EvaluationCommand command,
            String candidateRef
    ) {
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
                                8,
                                13,
                                "title"
                        ),
                        false
                )
        );
        return accepted;
    }

    private static EvaluationCommand command(
            PushSemanticTaskContractRegistry contracts
    ) {
        return new EvaluationCommand(
                UUID.fromString(
                        "93000000-0000-0000-0000-000000000004"
                ),
                UUID.fromString(
                        "93000000-0000-0000-0000-000000000005"
                ),
                UUID.fromString(
                        "93000000-0000-0000-0000-000000000006"
                ),
                UUID.fromString(
                        "93000000-0000-0000-0000-000000000007"
                ),
                "1".repeat(64),
                new SemanticContentItem(
                        "row-1",
                        "2".repeat(64),
                        "ru-RU",
                        "promo",
                        "android-v1",
                        "private title",
                        "private description",
                        List.of()
                ),
                versions(contracts),
                NOW.plusSeconds(3_600)
        );
    }

    private static PushSemanticBatchAccess access(
            EvaluationCommand command,
            String candidateRef,
            RemediationTaskInput input
    ) {
        return new PushSemanticBatchAccess(
                command.projectId(),
                command.runId(),
                EvaluationSubjectType.ROW_REVISION,
                command.rowEvaluationId(),
                BATCH_ID,
                UUID.fromString(
                        "93000000-0000-0000-0000-000000000008"
                ),
                SemanticTaskType.REMEDIATION_PLAN,
                command.configFingerprint(),
                PushSemanticTaskInputFingerprint.digest(input),
                command.taskVersions().get(
                        SemanticTaskType.REMEDIATION_PLAN
                ),
                command.retentionDeadline(),
                List.of(new ExpectedReference(
                        command.item().itemRef(),
                        command.item().contentHash(),
                        candidateRef
                ))
        );
    }

    private static StageReceipt receipt(
            PushSemanticBatchAccess access
    ) {
        return new StageReceipt(
                EXECUTION_ID,
                BATCH_ID,
                SemanticTaskType.REMEDIATION_PLAN,
                access,
                StageStatus.STORED,
                RESULT_ID,
                "9".repeat(64),
                "a".repeat(64),
                "b".repeat(64),
                1,
                false,
                true,
                null,
                false
        );
    }

    private static RemediationOutcome outcome(
            EvaluationCommand command,
            String candidateRef,
            StageReceipt receipt
    ) {
        return new RemediationOutcome(
                RemediationOutcomeState.REMEDIATION_OUTPUTS_READY,
                command.projectId(),
                command.runId(),
                command.rowEvaluationId(),
                command.item().itemRef(),
                command.item().contentHash(),
                List.of(candidateRef),
                new SemanticProvenance(
                        PushSemanticStagePlanner.VERSION,
                        1,
                        1,
                        new PushSemanticPlanningBudget.BudgetSnapshot(
                                1,
                                1,
                                1
                        ),
                        List.of(receipt)
                ),
                null,
                false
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
                    "3".repeat(64),
                    contract.rubric().rubricVersion(),
                    contract.rubric().rubricDigest(),
                    contract.outputSchema().outputContractVersion(),
                    contract.outputSchema().schemaDigest(),
                    "gpt-oss-20b-local-v1",
                    "4".repeat(64),
                    "gpt-oss-20b-ru-v1",
                    "push-remediation-v1",
                    PushSemanticBatchSanitizer.VERSION,
                    "content-only-v1"
            ));
        }
        return Map.copyOf(versions);
    }

    private static PushSemanticTaskContractRegistry contracts() {
        return new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
        );
    }
}
