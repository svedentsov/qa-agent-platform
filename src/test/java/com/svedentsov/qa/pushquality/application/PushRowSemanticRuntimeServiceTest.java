package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.Outcome;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.OutcomeState;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.RemediationOutcome;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.RemediationOutcomeState;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.SemanticProvenance;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.VerificationOutcome;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.VerificationOutcomeState;
import com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.CapabilityDecision;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .SemanticState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfilePromptRunLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Resource;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationMetadata;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ReferenceEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushRowSemanticRuntimeServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-07-29T10:00:00Z");
    private static final String MODEL_FINGERPRINT = "d".repeat(64);
    private static final NormalizedContent CONTENT =
            new NormalizedContent("private title", "private description");

    @Test
    void compatibilityFacadeReturnsTheExactTypedWorkflowResult() {
        PushRowSemanticWorkflowFacade workflow = mock(
                PushRowSemanticWorkflowFacade.class
        );
        PushSemanticEvaluationRequest request = mock(
                PushSemanticEvaluationRequest.class
        );
        SemanticCompletion expected = mock(SemanticCompletion.class);
        List<RuleFinding> findings = List.of();
        List<ReferenceEvidence> references = List.of();
        PushSemanticPlanningBudget budget =
                PushSemanticPlanningBudget.startAt(NOW);
        when(workflow.evaluate(
                same(request),
                same(CONTENT),
                same(findings),
                same(references),
                same(budget)
        )).thenReturn(Mono.just(expected));
        var service = new PushRowSemanticRuntimeService(workflow);

        SemanticCompletion actual = service.evaluate(
                request,
                CONTENT,
                findings,
                references,
                budget
        ).block();

        assertThat(actual).isSameAs(expected);
        verify(workflow).evaluate(
                same(request),
                same(CONTENT),
                same(findings),
                same(references),
                same(budget)
        );
    }

    @Test
    void invokesProviderOnlyWithExactFrozenPinsAndRetentionDeadline() {
        PushRowSemanticInitialEvaluationService initial =
                mock(PushRowSemanticInitialEvaluationService.class);
        PushSemanticOllamaCapabilityProbe capabilities =
                mock(PushSemanticOllamaCapabilityProbe.class);
        PushRowSemanticInitialResultValidator initialResults =
                mock(PushRowSemanticInitialResultValidator.class);
        PushSemanticCandidateExtractor candidates =
                mock(PushSemanticCandidateExtractor.class);
        PushRowSemanticVerificationResultValidator verificationResults =
                mock(PushRowSemanticVerificationResultValidator.class);
        PushRowSemanticReductionService reductions =
                mock(PushRowSemanticReductionService.class);
        PushRowSemanticRemediationResultValidator remediationResults =
                mock(PushRowSemanticRemediationResultValidator.class);
        PushSemanticCalibrationRegistry calibrationRegistry =
                mock(PushSemanticCalibrationRegistry.class);
        PushRowSemanticFindingPersistenceService persistence =
                mock(PushRowSemanticFindingPersistenceService.class);
        PushRowSemanticCacheCoordinator semanticCache =
                mock(PushRowSemanticCacheCoordinator.class);
        var validated = mock(
                PushRowSemanticInitialResultValidator
                        .ValidatedInitialStages.class
        );
        PushSemanticTaskContractRegistry contracts = contracts();
        CapabilityDecision decision = new CapabilityDecision(
                PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                true,
                CalibrationStatus.UNCALIBRATED,
                GatingMode.ADVISORY_ONLY,
                List.of(),
                MODEL_FINGERPRINT
        );
        when(capabilities.probe()).thenReturn(Mono.just(decision));
        when(initialResults.validate(any(), any()))
                .thenReturn(Mono.just(validated));
        when(candidates.extract(any(), same(validated)))
                .thenReturn(List.of());
        when(initial.verifyCandidates(any(), any(), any()))
                .thenAnswer(invocation -> {
                    EvaluationCommand command = invocation.getArgument(0);
                    return Mono.just(new VerificationOutcome(
                            VerificationOutcomeState
                                    .VERIFIED_OUTPUTS_READY,
                            command.projectId(),
                            command.runId(),
                            command.rowEvaluationId(),
                            command.item().itemRef(),
                            command.item().contentHash(),
                            List.of(),
                            new SemanticProvenance(
                                    PushSemanticStagePlanner.VERSION,
                                    0,
                                    0,
                                    null,
                                    List.of()
                            ),
                            null,
                            false
                    ));
                });
        var validatedVerification = mock(
                PushRowSemanticVerificationResultValidator
                        .ValidatedVerificationStages.class
        );
        when(verificationResults.validate(any(), any(), any()))
                .thenReturn(Mono.just(validatedVerification));
        var reduction = new PushRowSemanticReductionService
                .ReductionBatch(List.of(), List.of());
        when(reductions.reduce(
                any(),
                any(),
                any(),
                any(),
                org.mockito.ArgumentMatchers.anyBoolean()
        ))
                .thenReturn(reduction);
        when(initial.planRemediation(any(), any(), any()))
                .thenAnswer(invocation -> {
                    EvaluationCommand command = invocation.getArgument(0);
                    return Mono.just(new RemediationOutcome(
                            RemediationOutcomeState
                                    .REMEDIATION_OUTPUTS_READY,
                            command.projectId(),
                            command.runId(),
                            command.rowEvaluationId(),
                            command.item().itemRef(),
                            command.item().contentHash(),
                            List.of(),
                            new SemanticProvenance(
                                    PushSemanticStagePlanner.VERSION,
                                    0,
                                    0,
                                    null,
                                    List.of()
                            ),
                            null,
                            false
                    ));
                });
        var validatedRemediation = mock(
                PushRowSemanticRemediationResultValidator
                        .ValidatedRemediationStages.class
        );
        when(remediationResults.validate(any(), any(), any()))
                .thenReturn(Mono.just(validatedRemediation));
        PushSemanticCalibrationReceipt calibration =
                new PushSemanticCalibrationReceipt(
                        new CalibrationMetadata(
                                CalibrationStatus.CALIBRATED,
                                new BigDecimal("0.990000"),
                                PushRowSemanticRuntimeService
                                        .CALIBRATION_PROFILE_VERSION
                        )
                );
        var bundle = mock(
                PushSemanticCalibrationRegistry.BundleDecision.class
        );
        when(bundle.gatingMode())
                .thenReturn(GatingMode.AUTOMATIC_GATE_ELIGIBLE);
        when(bundle.receipt()).thenReturn(calibration);
        when(calibrationRegistry.resolveAll(any()))
                .thenReturn(Mono.just(bundle));
        when(persistence.persist(
                any(PushSemanticEvaluationRequest.class),
                any(),
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenReturn(Mono.just(
                new PushRowSemanticFindingPersistenceService
                        .PersistenceOutcome(List.of())
        ));
        when(initial.evaluate(any(), any())).thenAnswer(invocation -> {
            EvaluationCommand command = invocation.getArgument(0);
            return Mono.just(new Outcome(
                    OutcomeState.UNTRUSTED_CANDIDATES_READY,
                    command.projectId(),
                    command.runId(),
                    command.rowEvaluationId(),
                    command.item().itemRef(),
                    command.item().contentHash(),
                    new SemanticProvenance(
                            PushSemanticStagePlanner.VERSION,
                            0,
                            0,
                            null,
                            List.of()
                    ),
                    0,
                    true,
                    true,
                    null,
                    false
            ));
        });
        when(semanticCache.admitCompleted(
                any(),
                same(validated),
                same(validatedVerification),
                same(validatedRemediation)
        )).thenReturn(new PushRowSemanticCacheCoordinator.CacheCompletion(
                CacheStatus.REUSED,
                3,
                3
        ));
        var service = new PushRowSemanticRuntimeService(
                initial,
                initialResults,
                candidates,
                verificationResults,
                reductions,
                remediationResults,
                calibrationRegistry,
                persistence,
                capabilities,
                contracts,
                semanticCache
        );
        ClaimedJob job = job(true);

        var result = service.evaluate(job, CONTENT, List.of()).block();

        assertThat(result).isNotNull();
        assertThat(result.state())
                .isEqualTo(SemanticState.COMPLETED);
        assertThat(result.calibrationStatus())
                .isEqualTo(CalibrationStatus.CALIBRATED);
        assertThat(result.calibratedReliability())
                .isEqualByComparingTo("0.990000");
        assertThat(result.acceptedFindingCount()).isZero();
        assertThat(result.freshVerificationRequired()).isFalse();
        assertThat(result.reviewRequired()).isFalse();
        assertThat(result.cacheStatus()).isEqualTo(CacheStatus.REUSED);
        ArgumentCaptor<EvaluationCommand> command =
                ArgumentCaptor.forClass(EvaluationCommand.class);
        ArgumentCaptor<PushSemanticPlanningBudget> budget =
                ArgumentCaptor.forClass(PushSemanticPlanningBudget.class);
        verify(initial).evaluate(command.capture(), budget.capture());
        verify(candidates).extract(any(), same(validated));
        verify(initial).verifyCandidates(
                same(command.getValue()),
                any(),
                same(budget.getValue())
        );
        verify(verificationResults).validate(
                same(command.getValue()),
                any(),
                any()
        );
        verify(reductions).reduce(
                same(validated),
                same(validatedVerification),
                any(),
                org.mockito.ArgumentMatchers.eq(
                        GatingMode.AUTOMATIC_GATE_ELIGIBLE
                ),
                org.mockito.ArgumentMatchers.eq(false)
        );
        verify(initial).planRemediation(
                same(command.getValue()),
                same(reduction.accepted()),
                same(budget.getValue())
        );
        verify(remediationResults).validate(
                same(command.getValue()),
                same(reduction.accepted()),
                any()
        );
        verify(calibrationRegistry).resolveAll(any());
        verify(persistence).persist(
                argThat((PushSemanticEvaluationRequest request) ->
                        request.projectId().equals(job.projectId())
                                && request.sourceRunId().equals(
                                job.resource().sourceRunId()
                        )
                                && request.sourceRowId().equals(
                                job.resource().sourceRowId()
                        )
                                && request.rowEvaluationId().equals(
                                job.resource().rowEvaluationId()
                        )
                                && request.evaluationSubjectType()
                                == PushSemanticBatchAccess
                                .EvaluationSubjectType.ROW_REVISION
                                && request.evaluationSubjectId().equals(
                                job.resource().rowEvaluationId()
                        )),
                same(command.getValue()),
                same(validated),
                same(validatedVerification),
                same(reduction),
                same(validatedRemediation),
                same(calibration)
        );
        assertThat(command.getValue().approvalId())
                .isEqualTo(job.approvalId());
        assertThat(command.getValue().retentionDeadline())
                .isEqualTo(job.retentionDeadline());
        assertThat(command.getValue().taskVersions().values())
                .allSatisfy(versions -> {
                    assertThat(versions.modelFingerprint())
                            .isEqualTo(job.modelFingerprint());
                    assertThat(
                            versions.modelCapabilityProfileVersion()
                    ).isEqualTo(
                            job.modelCapabilityProfileVersion()
                    );
                    assertThat(versions.calibrationProfileVersion())
                            .isEqualTo(job.calibrationProfileVersion());
                });
    }

    @Test
    void managedPromptProtectionDoesNotReplaceTheRuntimeModelProfile() {
        PushSemanticTaskContractRegistry contracts = contracts();
        PushRowSemanticWorkflowFacade workflow =
                new PushRowSemanticWorkflowFacade(
                        mock(PushRowSemanticInitialEvaluationService.class),
                        mock(PushRowSemanticInitialResultValidator.class),
                        mock(PushSemanticCandidateExtractor.class),
                        mock(PushRowSemanticVerificationResultValidator.class),
                        mock(PushRowSemanticReductionService.class),
                        mock(PushRowSemanticRemediationResultValidator.class),
                        mock(PushSemanticCalibrationRegistry.class),
                        mock(PushRowSemanticFindingPersistenceService.class),
                        mock(PushSemanticOllamaCapabilityProbe.class),
                        contracts
                );
        ClaimedJob job = job(true);
        PushSemanticEvaluationRequest request =
                PushSemanticEvaluationRequest.forRowRevision(
                        job,
                        managedProfile(contracts, job.profileVersion())
                );

        Map<PushSemanticRubricContracts.SemanticTaskType,
                PushSemanticBatchVersions> versions =
                workflow.versions(request);

        assertThat(versions).hasSize(
                PushSemanticRubricContracts.SemanticTaskType
                        .values().length
        );
        assertThat(versions.values()).allSatisfy(binding -> {
            assertThat(binding.modelCapabilityProfileVersion())
                    .isEqualTo(job.modelCapabilityProfileVersion());
            assertThat(binding.modelCapabilityProfileVersion())
                    .isNotEqualTo(
                            com.svedentsov.qa.pushquality.domain
                                    .PushProfilePromptContracts
                                    .MODEL_BINDING_VERSION
                    );
            assertThat(binding.promptVersion())
                    .startsWith("built-in:");
        });
    }

    @Test
    void missingFrozenPinsFailsClosedBeforeCapabilityOrProvider() {
        PushRowSemanticInitialEvaluationService initial =
                mock(PushRowSemanticInitialEvaluationService.class);
        PushSemanticOllamaCapabilityProbe capabilities =
                mock(PushSemanticOllamaCapabilityProbe.class);
        PushRowSemanticInitialResultValidator initialResults =
                mock(PushRowSemanticInitialResultValidator.class);
        PushSemanticCandidateExtractor candidates =
                mock(PushSemanticCandidateExtractor.class);
        PushRowSemanticVerificationResultValidator verificationResults =
                mock(PushRowSemanticVerificationResultValidator.class);
        PushRowSemanticReductionService reductions =
                mock(PushRowSemanticReductionService.class);
        PushRowSemanticRemediationResultValidator remediationResults =
                mock(PushRowSemanticRemediationResultValidator.class);
        PushSemanticCalibrationRegistry calibrationRegistry =
                mock(PushSemanticCalibrationRegistry.class);
        PushRowSemanticFindingPersistenceService persistence =
                mock(PushRowSemanticFindingPersistenceService.class);
        var service = new PushRowSemanticRuntimeService(
                initial,
                initialResults,
                candidates,
                verificationResults,
                reductions,
                remediationResults,
                calibrationRegistry,
                persistence,
                capabilities,
                contracts()
        );

        var result = service.evaluate(
                job(false),
                CONTENT,
                List.of()
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.state()).isEqualTo(SemanticState.PARTIAL);
        assertThat(result.failureCode())
                .isEqualTo(
                        PushRowSemanticRuntimeService
                                .PINNED_CONFIG_UNAVAILABLE
                );
        assertThat(result.reviewRequired()).isTrue();
        verifyNoInteractions(
                capabilities,
                initial,
                initialResults,
                candidates,
                verificationResults,
                reductions,
                remediationResults,
                calibrationRegistry,
                persistence
        );
    }

    private static PushSemanticTaskContractRegistry contracts() {
        return new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
        );
    }

    private static ProfileRuntimeSnapshot managedProfile(
            PushSemanticTaskContractRegistry contracts,
            int profileVersion
    ) {
        List<ProfilePromptRunLineage> prompts = new ArrayList<>();
        for (PushSemanticRubricContracts.SemanticTaskType taskType
                : PushSemanticRubricContracts.SemanticTaskType.values()) {
            var contract = contracts.require(taskType);
            PromptProtection protection = new PromptProtection(
                    "push-semantic-safety-envelope-v1",
                    contract.rubric().rubricVersion(),
                    contract.rubric().rubricDigest(),
                    contract.outputSchema().outputContractVersion(),
                    contract.outputSchema().schemaDigest(),
                    com.svedentsov.qa.pushquality.domain
                            .PushProfilePromptContracts
                            .MODEL_BINDING_VERSION,
                    List.of(
                            "title",
                            "description",
                            "locale",
                            "campaign_type"
                    ),
                    com.svedentsov.qa.pushquality.domain
                            .PushProfilePromptContracts
                            .MAX_PROMPT_CHARACTERS,
                    com.svedentsov.qa.pushquality.domain
                            .PushProfilePromptContracts
                            .PROMPT_TOKEN_BUDGET,
                    List.of("server-owned safety rule")
            );
            PromptBinding binding = new PromptBinding(
                    taskType,
                    PromptSource.BUILT_IN,
                    null,
                    null,
                    "managed-test-prompt-v1",
                    contract.rubric().rubricDigest(),
                    protection
            );
            prompts.add(new ProfilePromptRunLineage(
                    binding,
                    PromptQualityState.DEVELOPMENT_PASSED,
                    PromptQualityState.NEEDS_CHECK,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null
            ));
        }
        return new ProfileRuntimeSnapshot(
                "push-profile-run-lineage-v1",
                UUID.fromString(
                        "81000000-0000-0000-0000-000000000009"
                ),
                UUID.fromString(
                        "81000000-0000-0000-0000-000000000010"
                ),
                profileVersion,
                "push-evaluation-profile-v2",
                "e".repeat(64),
                "ADVISORY",
                "ADVISORY",
                prompts,
                NOW
        );
    }

    private static ClaimedJob job(boolean pinned) {
        UUID projectId = UUID.fromString(
                "81000000-0000-0000-0000-000000000001"
        );
        UUID runId = UUID.fromString(
                "81000000-0000-0000-0000-000000000002"
        );
        Resource resource = new Resource(
                UUID.fromString(
                        "81000000-0000-0000-0000-000000000003"
                ),
                runId,
                UUID.fromString(
                        "81000000-0000-0000-0000-000000000004"
                ),
                UUID.fromString(
                        "81000000-0000-0000-0000-000000000004"
                ),
                UUID.fromString(
                        "81000000-0000-0000-0000-000000000005"
                ),
                2,
                RowEvaluationStatus.EVALUATING,
                false,
                SemanticCachePolicy.ALLOW_REUSE,
                CacheStatus.MISS,
                1,
                1,
                1
        );
        return new ClaimedJob(
                projectId,
                runId,
                resource,
                1,
                "a".repeat(64),
                "b".repeat(64),
                UUID.fromString(
                        "81000000-0000-0000-0000-000000000006"
                ),
                runId,
                "private/content.enc",
                1,
                "push-deterministic-rules-v1",
                "c".repeat(64),
                pinned
                        ? PushRowSemanticRuntimeService
                        .INITIAL_PROMPT_SET_VERSION
                        : null,
                PushSemanticRubricContracts.REGISTRY_VERSION,
                PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                MODEL_FINGERPRINT,
                PushRowSemanticRuntimeService
                        .CALIBRATION_PROFILE_VERSION,
                "push-remediation-v1",
                UUID.fromString(
                        "81000000-0000-0000-0000-000000000007"
                ),
                "PROMO",
                "ru-RU",
                "android-v1",
                NOW.plusSeconds(3_600),
                "worker-1",
                UUID.fromString(
                        "81000000-0000-0000-0000-000000000008"
                ),
                NOW.plusSeconds(60),
                1,
                1
        );
    }
}
