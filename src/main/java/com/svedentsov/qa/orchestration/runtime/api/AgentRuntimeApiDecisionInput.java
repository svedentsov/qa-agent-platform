package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRequestInputValues;
import reactor.util.context.ContextView;

/**
 * Нормализованный вход API-решений агентского runtime.
 */
final class AgentRuntimeApiDecisionInput {

    private final String actorUserId;
    private final String actor;
    private final String comment;
    private final String reason;
    private final String rejectionReason;

    private AgentRuntimeApiDecisionInput(
            String actorUserId,
            String actor,
            String comment,
            String reason,
            String rejectionReason
    ) {
        this.actorUserId = actorUserId;
        this.actor = actor;
        this.comment = comment;
        this.reason = reason;
        this.rejectionReason = rejectionReason;
    }

    static AgentRuntimeApiDecisionInput from(AgentRuntimeAsyncDelegationApiDtos.DecisionRequest request) {
        return request == null
                ? empty()
                : new AgentRuntimeApiDecisionInput(request.actorUserId(), request.actor(), request.comment(), request.reason(), null);
    }

    static AgentRuntimeApiDecisionInput from(AgentRuntimeApprovalDecisionRequest request) {
        return request == null
                ? empty()
                : new AgentRuntimeApiDecisionInput(
                        request.actorUserId(),
                        request.actor(),
                        request.comment(),
                        request.reason(),
                        request.rejectionReason()
                );
    }

    static AgentRuntimeApiDecisionInput from(AgentRuntimeUpdateProposalApiDtos.DecisionRequest request) {
        return request == null
                ? empty()
                : new AgentRuntimeApiDecisionInput(
                        request.actorUserId(),
                        request.actor(),
                        request.comment(),
                        request.reason(),
                        request.rejectionReason()
                );
    }

    static AgentRuntimeApiDecisionInput from(AgentRuntimeCheckpointApiDtos.ResumeRequest request) {
        return request == null
                ? empty()
                : new AgentRuntimeApiDecisionInput(request.actorUserId(), request.actor(), request.comment(), null, null);
    }

    String actor(ContextView contextView) {
        return AgentRuntimeApiSupport.actor(actorUserId, actor, contextView);
    }

    String authenticatedActor(ContextView contextView) {
        return AgentRuntimeApiSupport.authenticatedActor(contextView);
    }

    String comment() {
        return AgentRuntimeRequestInputValues.firstNonBlankOrNull(comment);
    }

    String asyncReasonOr(String defaultReason) {
        return AgentRuntimeRequestInputValues.firstNonBlank(reason, comment, defaultReason);
    }

    String rejectionReasonOr(String defaultReason) {
        return AgentRuntimeRequestInputValues.firstNonBlank(rejectionReason, reason, comment, defaultReason);
    }

    String decisionReasonOr(String defaultReason) {
        return rejectionReasonOr(defaultReason);
    }

    private static AgentRuntimeApiDecisionInput empty() {
        return new AgentRuntimeApiDecisionInput(null, null, null, null, null);
    }
}
