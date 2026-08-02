package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushEvidenceGroundingValidator.GroundedOutput;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageReceipt;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.GroundedInitialStage;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.ValidatedInitialStages;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticReductionService.ReductionBatch;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticRemediationResultValidator
        .GroundedRemediationStage;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticRemediationResultValidator
        .ValidatedRemediationStages;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticVerificationResultValidator
        .GroundedVerificationStage;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticVerificationResultValidator
        .ValidatedVerificationStages;
import com.svedentsov.qa.pushquality.application
        .PushSemanticFindingPort.SemanticFindingWriteResult;
import com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.CapabilityDecision;
import com.svedentsov.qa.pushquality.application
        .PushSemanticRemediationProjector.ServerValidatedFindingScope;
import com.svedentsov.qa.pushquality.application
        .PushSemanticRemediationProjector.ValidatedProjection;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.AcceptedCandidate;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.PersistenceContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .Severity;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Resource;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ValidatedFindingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushRowSemanticFindingPersistenceServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-07-29T16:00:00Z");

    @Test
    void projectsAndPersistsCompleteThreeStageLineage() {
        PushSemanticTaskContractRegistry contracts = contracts();
        EvaluationCommand command = command(contracts);
        String candidateRef = "8".repeat(64);
        AcceptedCandidate accepted = accepted(command, candidateRef);
        ValidatedInitialStages initial =
                mock(ValidatedInitialStages.class);
        ValidatedVerificationStages verification =
                mock(ValidatedVerificationStages.class);
        ValidatedRemediationStages remediation =
                mock(ValidatedRemediationStages.class);
        StageReceipt sourceReceipt = receipt(
                id("11"),
                id("12"),
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        );
        StageReceipt verificationReceipt = receipt(
                id("21"),
                id("22"),
                SemanticTaskType.FINDING_VERIFY
        );
        StageReceipt remediationReceipt = receipt(
                id("31"),
                id("32"),
                SemanticTaskType.REMEDIATION_PLAN
        );
        GroundedInitialStage sourceStage =
                mock(GroundedInitialStage.class);
        GroundedVerificationStage verifiedStage =
                mock(GroundedVerificationStage.class);
        GroundedRemediationStage remediationStage =
                mock(GroundedRemediationStage.class);
        when(sourceStage.receipt()).thenReturn(sourceReceipt);
        when(verifiedStage.receipt()).thenReturn(verificationReceipt);
        when(remediationStage.receipt()).thenReturn(remediationReceipt);
        when(initial.require(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        )).thenReturn(sourceStage);
        when(verification.require(candidateRef))
                .thenReturn(verifiedStage);
        when(remediation.require(candidateRef))
                .thenReturn(remediationStage);
        GroundedOutput grounded = mock(GroundedOutput.class);
        PushSemanticOutputValidator.ValidatedOutput validated =
                mock(PushSemanticOutputValidator.ValidatedOutput.class);
        RemediationPlanOutput output =
                mock(RemediationPlanOutput.class);
        when(remediationStage.grounded()).thenReturn(grounded);
        when(grounded.validated()).thenReturn(validated);
        when(validated.output()).thenReturn(output);

        PushSemanticRemediationProjector projector =
                mock(PushSemanticRemediationProjector.class);
        PushSemanticRemediationScopeRegistry scopes =
                mock(PushSemanticRemediationScopeRegistry.class);
        PushSemanticFindingPort findings =
                mock(PushSemanticFindingPort.class);
        ServerValidatedFindingScope scope =
                mock(ServerValidatedFindingScope.class);
        ValidatedProjection projection =
                mock(ValidatedProjection.class);
        when(scopes.require(accepted)).thenReturn(scope);
        when(projector.project(
                same(output),
                same(scope),
                any(),
                any(),
                any()
        )).thenReturn(projection);
        ReducerAcceptedSemanticFindingWrite write =
                mock(ReducerAcceptedSemanticFindingWrite.class);
        UUID expectedFindingId = PushStableIds.forFact(
                command.rowEvaluationId(),
                "semantic-finding-v1",
                candidateRef
        );
        when(write.findingId()).thenReturn(expectedFindingId);
        when(write.findingFingerprint())
                .thenReturn("9".repeat(64));
        when(accepted.persistenceWrite(any(), same(projection)))
                .thenReturn(write);
        when(findings.putIfAbsent(write)).thenReturn(Mono.just(
                new SemanticFindingWriteResult(
                        expectedFindingId,
                        "9".repeat(64),
                        true
                )
        ));
        PushSemanticEvaluationRequest job =
                mock(PushSemanticEvaluationRequest.class);
        UUID sourceRowId = id("41");
        when(job.sourceRowId()).thenReturn(sourceRowId);
        when(job.locale()).thenReturn("ru-RU");
        PushSemanticCalibrationReceipt calibration =
                mock(PushSemanticCalibrationReceipt.class);
        var service = new PushRowSemanticFindingPersistenceService(
                projector,
                scopes,
                findings,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        var result = service.persist(
                job,
                command,
                initial,
                verification,
                new ReductionBatch(List.of(accepted), List.of()),
                remediation,
                calibration
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.acceptedFindingCount()).isEqualTo(1);
        assertThat(result.replayCount()).isEqualTo(1);
        assertThat(result.findings())
                .singleElement()
                .satisfies(finding -> {
                    assertThat(finding.findingId())
                            .isEqualTo(expectedFindingId);
                    assertThat(finding.findingFingerprint())
                            .isEqualTo("9".repeat(64));
                });
        ArgumentCaptor<PersistenceContext> context =
                ArgumentCaptor.forClass(PersistenceContext.class);
        verify(accepted).persistenceWrite(
                context.capture(),
                same(projection)
        );
        assertThat(context.getValue().findingId())
                .isEqualTo(expectedFindingId);
        assertThat(context.getValue().rowId()).isEqualTo(sourceRowId);
        assertThat(context.getValue().sourceStageResultId())
                .isEqualTo(sourceReceipt.stageResultId());
        assertThat(context.getValue().verificationStageResultId())
                .isEqualTo(verificationReceipt.stageResultId());
        assertThat(context.getValue().remediationSemanticBatchId())
                .isEqualTo(remediationReceipt.semanticBatchId());
        assertThat(context.getValue().remediationStageResultId())
                .isEqualTo(remediationReceipt.stageResultId());
        assertThat(context.getValue().createdAt()).isEqualTo(NOW);
        verify(findings).putIfAbsent(write);
    }

    @Test
    void scopeAndUncalibratedReceiptAreBackendOwned() {
        PushSemanticTaskContractRegistry contracts = contracts();
        EvaluationCommand command = command(contracts);
        AcceptedCandidate accepted = accepted(
                command,
                "7".repeat(64)
        );
        var scope = new PushSemanticRemediationScopeRegistry()
                .require(accepted);

        assertThat(scope.allowedActionCodes())
                .containsExactly(
                        RemediationAction.CLARIFY_BENEFIT_AND_ACTION
                );
        assertThat(scope.targetFields())
                .containsExactly(SemanticContentField.TITLE);

        CapabilityDecision capability = new CapabilityDecision(
                PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                true,
                CalibrationStatus.UNCALIBRATED,
                GatingMode.ADVISORY_ONLY,
                List.of(),
                "a".repeat(64)
        );
        PushSemanticCalibrationReceipt receipt =
                new PushSemanticRuntimeCalibrationIssuer()
                        .issueUncalibrated(
                                capability,
                                "gpt-oss-20b-ru-v1"
                        );
        assertThat(receipt.metadata().calibrationStatus())
                .isEqualTo(CalibrationStatus.UNCALIBRATED);
        assertThat(receipt.metadata().calibratedReliability()).isNull();
        assertThat(receipt.metadata().calibrationProfileVersion())
                .isEqualTo("gpt-oss-20b-ru-v1");

        CapabilityDecision calibrated = new CapabilityDecision(
                PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                true,
                CalibrationStatus.CALIBRATED,
                GatingMode.AUTOMATIC_GATE_ELIGIBLE,
                List.of(),
                "a".repeat(64)
        );
        assertThatThrownBy(() ->
                new PushSemanticRuntimeCalibrationIssuer()
                        .issueUncalibrated(
                                calibrated,
                                "gpt-oss-20b-ru-v1"
                        ))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static AcceptedCandidate accepted(
            EvaluationCommand command,
            String candidateRef
    ) {
        AcceptedCandidate accepted = mock(AcceptedCandidate.class);
        when(accepted.candidateRef()).thenReturn(candidateRef);
        when(accepted.finding()).thenReturn(new RuleFinding(
                "UNCLEAR_MESSAGE",
                PushSemanticReductionPolicyRegistry.VERSION,
                Severity.MEDIUM,
                false,
                true,
                List.of(new RuleEvidence(
                        ContentField.TITLE,
                        8,
                        13,
                        "a".repeat(64)
                )),
                null,
                Map.of()
        ));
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

    private static StageReceipt receipt(
            UUID semanticBatchId,
            UUID stageResultId,
            SemanticTaskType taskType
    ) {
        StageReceipt receipt = mock(StageReceipt.class);
        when(receipt.semanticBatchId()).thenReturn(semanticBatchId);
        when(receipt.stageResultId()).thenReturn(stageResultId);
        when(receipt.taskType()).thenReturn(taskType);
        return receipt;
    }

    private static EvaluationCommand command(
            PushSemanticTaskContractRegistry contracts
    ) {
        return new EvaluationCommand(
                id("01"),
                id("02"),
                id("03"),
                id("04"),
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

    private static UUID id(String suffix) {
        return UUID.fromString(
                "94000000-0000-0000-0000-0000000000" + suffix
        );
    }
}
