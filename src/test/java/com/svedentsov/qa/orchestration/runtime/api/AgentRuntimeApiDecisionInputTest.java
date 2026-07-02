package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import reactor.util.context.Context;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeApiDecisionInputTest {

    @Test
    void asyncDecisionUsesReasonThenCommentThenDefault() {
        assertThat(AgentRuntimeApiDecisionInput
                .from(new AgentRuntimeAsyncDelegationApiDtos.DecisionRequest(null, null, "Комментарий", "Причина"))
                .asyncReasonOr("По умолчанию"))
                .isEqualTo("Причина");

        assertThat(AgentRuntimeApiDecisionInput
                .from(new AgentRuntimeAsyncDelegationApiDtos.DecisionRequest(null, null, "Комментарий", " "))
                .asyncReasonOr("По умолчанию"))
                .isEqualTo("Комментарий");

        assertThat(AgentRuntimeApiDecisionInput
                .from((AgentRuntimeAsyncDelegationApiDtos.DecisionRequest) null)
                .asyncReasonOr("По умолчанию"))
                .isEqualTo("По умолчанию");
    }

    @Test
    void approvalDecisionUsesSecurityIdentityBeforeRequestActor() {
        Context context = Context.of(
                RequestIdentity.CONTEXT_KEY,
                new RequestIdentity("security-user", "security-id", List.of(), List.of())
        );

        assertThat(AgentRuntimeApiDecisionInput
                .from(new AgentRuntimeApprovalDecisionRequest(
                        "request-user-id",
                        "request-actor",
                        "Комментарий",
                        null,
                        null
                ))
                .actor(context))
                .isEqualTo("security-id");
    }

    @Test
    void approvalRejectionUsesRejectionReasonThenReasonThenCommentThenDefault() {
        assertThat(AgentRuntimeApiDecisionInput
                .from(new AgentRuntimeApprovalDecisionRequest(
                        null,
                        null,
                        "Комментарий",
                        "Причина",
                        "Причина отклонения"
                ))
                .rejectionReasonOr("По умолчанию"))
                .isEqualTo("Причина отклонения");

        assertThat(AgentRuntimeApiDecisionInput
                .from(new AgentRuntimeApprovalDecisionRequest(
                        null,
                        null,
                        "Комментарий",
                        "Причина",
                        " "
                ))
                .rejectionReasonOr("По умолчанию"))
                .isEqualTo("Причина");
    }

    @Test
    void proposalDecisionUsesSameReasonChainAsRejection() {
        assertThat(AgentRuntimeApiDecisionInput
                .from(new AgentRuntimeUpdateProposalApiDtos.DecisionRequest(
                        null,
                        null,
                        "Комментарий",
                        "Причина",
                        "Причина отклонения"
                ))
                .decisionReasonOr("По умолчанию"))
                .isEqualTo("Причина отклонения");
    }

    @Test
    void checkpointDecisionUsesRequestActorWhenSecurityIdentityIsMissing() {
        assertThat(AgentRuntimeApiDecisionInput
                .from(new AgentRuntimeCheckpointApiDtos.ResumeRequest("reviewer-1", "fallback-actor", "Комментарий"))
                .actor(Context.empty()))
                .isEqualTo("reviewer-1");
    }

    @Test
    void decisionCommentIsTrimmedAndBlankCommentBecomesNull() {
        assertThat(AgentRuntimeApiDecisionInput
                .from(new AgentRuntimeCheckpointApiDtos.ResumeRequest(null, null, "  Комментарий  "))
                .comment())
                .isEqualTo("Комментарий");

        assertThat(AgentRuntimeApiDecisionInput
                .from(new AgentRuntimeCheckpointApiDtos.ResumeRequest(null, null, "   "))
                .comment())
                .isNull();
    }

    @Test
    void emptyDecisionFallsBackToRuntimeUser() {
        assertThat(AgentRuntimeApiDecisionInput
                .from((AgentRuntimeCheckpointApiDtos.ResumeRequest) null)
                .actor(Context.empty()))
                .isEqualTo("agent-runtime-user");
    }
}
