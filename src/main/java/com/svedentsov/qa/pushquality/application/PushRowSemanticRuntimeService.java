package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ReferenceEvidence;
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
    public static final String REFERENCE_SNAPSHOT_VERSION =
        PushRowSemanticWorkflowFacade.REFERENCE_SNAPSHOT_VERSION;
    public static final String RUNTIME_UNAVAILABLE =
        PushRowSemanticWorkflowFacade.RUNTIME_UNAVAILABLE;
    public static final String CAPABILITY_MISMATCH =
        PushRowSemanticWorkflowFacade.CAPABILITY_MISMATCH;
    public static final String PINNED_CONFIG_UNAVAILABLE =
        PushRowSemanticWorkflowFacade.PINNED_CONFIG_UNAVAILABLE;
    private final PushRowSemanticWorkflowFacade workflow;

    @Autowired
    PushRowSemanticRuntimeService(
        PushRowSemanticWorkflowFacade workflow
    ) {
        this.workflow = Objects.requireNonNull(workflow, "workflow");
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

    /**
     * Recalculates a profile over persisted evaluator outputs. This path is
     * deliberately separate from {@link #evaluate} so a full profile rescore
     * cannot accidentally dispatch another provider call.
     */
    public Mono<SemanticCompletion> reuse(
        PushSemanticEvaluationRequest request,
        NormalizedContent content,
        List<RuleFinding> deterministicFindings,
        List<ReferenceEvidence> referenceEvidence,
        List<EvaluatorResultEnvelope> savedResults
    ) {
        return workflow.reuse(
            request,
            content,
            deterministicFindings,
            referenceEvidence,
            savedResults
        );
    }
}
