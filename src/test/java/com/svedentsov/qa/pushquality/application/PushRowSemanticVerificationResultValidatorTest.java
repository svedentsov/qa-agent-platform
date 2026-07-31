package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .ExpectedReference;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.SemanticProvenance;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageReceipt;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageStatus;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.VerificationOutcome;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.VerificationOutcomeState;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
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
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushRowSemanticVerificationResultValidatorTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "92000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "92000000-0000-0000-0000-000000000002"
    );
    private static final UUID ROW_EVALUATION_ID = UUID.fromString(
            "92000000-0000-0000-0000-000000000003"
    );
    private static final UUID EXECUTION_ID = UUID.fromString(
            "92000000-0000-0000-0000-000000000004"
    );
    private static final UUID BATCH_ID = UUID.fromString(
            "92000000-0000-0000-0000-000000000005"
    );
    private static final UUID RESULT_ID = UUID.fromString(
            "92000000-0000-0000-0000-000000000006"
    );
    private static final Instant NOW =
            Instant.parse("2026-07-29T14:00:00Z");

    @Test
    void reopensAndGroundsExactFreshVerifierOutput() {
        PushSemanticTaskContractRegistry contracts = contracts();
        EvaluationCommand command = command(contracts);
        LanguageVerificationCandidate candidate =
                candidate(command.item(), "8".repeat(64));
        FindingVerifyTaskInput input = new FindingVerifyTaskInput(
                command.item(),
                candidate
        );
        PushSemanticBatchAccess access = access(
                command,
                candidate,
                input
        );
        StageReceipt receipt = receipt(access);
        VerificationOutcome outcome = outcome(
                command,
                candidate,
                receipt
        );
        FindingVerifyOutput output = new FindingVerifyOutput(
                access.versions().outputSchemaVersion(),
                candidate.candidateRef(),
                ItemResultStatus.COMPLETED,
                VerificationDecision.ACCEPT,
                VerificationReason.EVIDENCE_SUPPORTS_RULE
        );
        PushSemanticStageResultReadPort results =
                mock(PushSemanticStageResultReadPort.class);
        when(results.read(
                eq(access),
                eq(RESULT_ID),
                eq(EXECUTION_ID),
                eq(EXECUTION_ID),
                eq("9".repeat(64))
        )).thenReturn(Mono.just(output));
        var validator = new PushRowSemanticVerificationResultValidator(
                results,
                new PushSemanticOutputValidator(),
                new PushEvidenceGroundingValidator()
        );

        var validated = validator.validate(
                command,
                List.of(candidate),
                outcome
        ).block();

        assertThat(validated).isNotNull();
        assertThat(validated.stages())
                .singleElement()
                .satisfies(stage -> {
                    assertThat(stage.candidate()).isEqualTo(candidate);
                    assertThat(stage.receipt()).isEqualTo(receipt);
                    assertThat(stage.grounded().validated().output())
                            .isEqualTo(output);
                });
        assertThat(validated.toString())
                .doesNotContain(
                        command.item().title(),
                        command.item().description(),
                        candidate.evidence().excerpt()
                )
                .contains("privateOutputs=[REDACTED]");
        verify(results).read(
                access,
                RESULT_ID,
                EXECUTION_ID,
                EXECUTION_ID,
                "9".repeat(64)
        );
    }

    @Test
    void rejectsCandidateSubstitutionBeforePrivateResultRead() {
        PushSemanticTaskContractRegistry contracts = contracts();
        EvaluationCommand command = command(contracts);
        LanguageVerificationCandidate candidate =
                candidate(command.item(), "8".repeat(64));
        FindingVerifyTaskInput input = new FindingVerifyTaskInput(
                command.item(),
                candidate
        );
        StageReceipt receipt = receipt(access(
                command,
                candidate,
                input
        ));
        VerificationOutcome outcome = outcome(
                command,
                candidate,
                receipt
        );
        PushSemanticStageResultReadPort results =
                mock(PushSemanticStageResultReadPort.class);
        var validator = new PushRowSemanticVerificationResultValidator(
                results,
                new PushSemanticOutputValidator(),
                new PushEvidenceGroundingValidator()
        );
        LanguageVerificationCandidate substituted =
                candidate(command.item(), "7".repeat(64));

        assertThatThrownBy(() -> validator.validate(
                command,
                List.of(substituted),
                outcome
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("binding mismatch");
        verify(results, org.mockito.Mockito.never())
                .read(
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any()
                );
    }

    private static EvaluationCommand command(
            PushSemanticTaskContractRegistry contracts
    ) {
        return new EvaluationCommand(
                PROJECT_ID,
                RUN_ID,
                ROW_EVALUATION_ID,
                UUID.fromString(
                        "92000000-0000-0000-0000-000000000007"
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

    private static LanguageVerificationCandidate candidate(
            SemanticContentItem item,
            String candidateRef
    ) {
        return new LanguageVerificationCandidate(
                candidateRef,
                item.itemRef(),
                item.contentHash(),
                new LanguageDimensionSignal(
                        LanguageDimension.CLARITY,
                        1,
                        LanguageRuleCode.UNCLEAR_MESSAGE,
                        new EvidenceSpan(
                                SemanticContentField.TITLE,
                                8,
                                13,
                                "title"
                        ),
                        RationaleCode.LOCAL_LANGUAGE_DEFECT
                )
        );
    }

    private static PushSemanticBatchAccess access(
            EvaluationCommand command,
            LanguageVerificationCandidate candidate,
            FindingVerifyTaskInput input
    ) {
        return new PushSemanticBatchAccess(
                command.projectId(),
                command.runId(),
                EvaluationSubjectType.ROW_REVISION,
                command.rowEvaluationId(),
                BATCH_ID,
                UUID.fromString(
                        "92000000-0000-0000-0000-000000000008"
                ),
                SemanticTaskType.FINDING_VERIFY,
                command.configFingerprint(),
                PushSemanticTaskInputFingerprint.digest(input),
                command.taskVersions().get(
                        SemanticTaskType.FINDING_VERIFY
                ),
                command.retentionDeadline(),
                List.of(new ExpectedReference(
                        command.item().itemRef(),
                        command.item().contentHash(),
                        candidate.candidateRef()
                ))
        );
    }

    private static StageReceipt receipt(
            PushSemanticBatchAccess access
    ) {
        return new StageReceipt(
                EXECUTION_ID,
                BATCH_ID,
                SemanticTaskType.FINDING_VERIFY,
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

    private static VerificationOutcome outcome(
            EvaluationCommand command,
            LanguageVerificationCandidate candidate,
            StageReceipt receipt
    ) {
        return new VerificationOutcome(
                VerificationOutcomeState.VERIFIED_OUTPUTS_READY,
                command.projectId(),
                command.runId(),
                command.rowEvaluationId(),
                command.item().itemRef(),
                command.item().contentHash(),
                List.of(candidate.candidateRef()),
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
