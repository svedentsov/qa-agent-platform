package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ReferenceEvidence;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;

/**
 * Canonical evaluation-worker facade over the typed semantic workflow owned
 * by {@link PushRowSemanticWorkflowFacade}.
 */
@Component
public final class PushRowSemanticRuntimeService {

    public static final String INITIAL_PROMPT_SET_VERSION =
            PushRowSemanticWorkflowFacade.INITIAL_PROMPT_SET_VERSION;
    public static final String CALIBRATION_PROFILE_VERSION =
            PushRowSemanticWorkflowFacade.CALIBRATION_PROFILE_VERSION;
    public static final String REFERENCE_SNAPSHOT_VERSION =
            PushRowSemanticWorkflowFacade.REFERENCE_SNAPSHOT_VERSION;
    public static final String CALIBRATION_TAXONOMY_VERSION =
            PushRowSemanticWorkflowFacade.CALIBRATION_TAXONOMY_VERSION;
    public static final String RUNTIME_UNAVAILABLE =
            PushRowSemanticWorkflowFacade.RUNTIME_UNAVAILABLE;
    public static final String CAPABILITY_MISMATCH =
            PushRowSemanticWorkflowFacade.CAPABILITY_MISMATCH;
    public static final String PINNED_CONFIG_UNAVAILABLE =
            PushRowSemanticWorkflowFacade.PINNED_CONFIG_UNAVAILABLE;
    public static final String INITIAL_RESULT_REJECTED =
            PushRowSemanticWorkflowFacade.INITIAL_RESULT_REJECTED;
    public static final String VERIFICATION_RESULT_REJECTED =
            PushRowSemanticWorkflowFacade.VERIFICATION_RESULT_REJECTED;
    public static final String REMEDIATION_RESULT_REJECTED =
            PushRowSemanticWorkflowFacade.REMEDIATION_RESULT_REJECTED;
    public static final String FINDING_PERSISTENCE_FAILED =
            PushRowSemanticWorkflowFacade.FINDING_PERSISTENCE_FAILED;

    private final PushRowSemanticWorkflowFacade workflow;

    @Autowired
    PushRowSemanticRuntimeService(
            PushRowSemanticWorkflowFacade workflow
    ) {
        this.workflow = Objects.requireNonNull(workflow, "workflow");
    }

    public PushRowSemanticRuntimeService(
            PushRowSemanticInitialEvaluationService initial,
            PushRowSemanticInitialResultValidator initialResults,
            PushSemanticCandidateExtractor candidates,
            PushRowSemanticVerificationResultValidator verificationResults,
            PushRowSemanticReductionService reductions,
            PushRowSemanticRemediationResultValidator remediationResults,
            PushSemanticCalibrationRegistry calibrationRegistry,
            PushRowSemanticFindingPersistenceService persistence,
            PushSemanticOllamaCapabilityProbe capabilities,
            PushSemanticTaskContractRegistry contracts,
            PushRowSemanticCacheCoordinator semanticCache
    ) {
        this(new PushRowSemanticWorkflowFacade(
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
        ));
    }

    public PushRowSemanticRuntimeService(
            PushRowSemanticInitialEvaluationService initial,
            PushRowSemanticInitialResultValidator initialResults,
            PushSemanticCandidateExtractor candidates,
            PushRowSemanticVerificationResultValidator verificationResults,
            PushRowSemanticReductionService reductions,
            PushRowSemanticRemediationResultValidator remediationResults,
            PushSemanticCalibrationRegistry calibrationRegistry,
            PushRowSemanticFindingPersistenceService persistence,
            PushSemanticOllamaCapabilityProbe capabilities,
            PushSemanticTaskContractRegistry contracts
    ) {
        this(new PushRowSemanticWorkflowFacade(
                initial,
                initialResults,
                candidates,
                verificationResults,
                reductions,
                remediationResults,
                calibrationRegistry,
                persistence,
                capabilities,
                contracts
        ));
    }

    public Mono<SemanticCompletion> evaluate(
            ClaimedJob job,
            NormalizedContent content,
            List<RuleFinding> deterministicFindings
    ) {
        return workflow.evaluate(job, content, deterministicFindings);
    }

    public Mono<SemanticCompletion> evaluate(
            ClaimedJob job,
            NormalizedContent content,
            List<RuleFinding> deterministicFindings,
            List<ReferenceEvidence> referenceEvidence
    ) {
        return workflow.evaluate(
                job,
                content,
                deterministicFindings,
                referenceEvidence
        );
    }

    public Mono<SemanticCompletion> evaluate(
            PushSemanticEvaluationRequest request,
            NormalizedContent content,
            List<RuleFinding> deterministicFindings
    ) {
        return workflow.evaluate(request, content, deterministicFindings);
    }

    public Mono<SemanticCompletion> evaluate(
            PushSemanticEvaluationRequest request,
            NormalizedContent content,
            List<RuleFinding> deterministicFindings,
            List<ReferenceEvidence> referenceEvidence
    ) {
        return workflow.evaluate(
                request,
                content,
                deterministicFindings,
                referenceEvidence
        );
    }

    public Mono<SemanticCompletion> evaluate(
            PushSemanticEvaluationRequest request,
            NormalizedContent content,
            List<RuleFinding> deterministicFindings,
            List<ReferenceEvidence> referenceEvidence,
            PushSemanticPlanningBudget budget
    ) {
        return workflow.evaluate(
                request,
                content,
                deterministicFindings,
                referenceEvidence,
                budget
        );
    }
}
