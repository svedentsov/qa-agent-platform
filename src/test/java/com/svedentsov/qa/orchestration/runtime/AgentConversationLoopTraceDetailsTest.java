package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentConversationLoopTraceDetailsTest {

    @Test
    void exportsControlledFallbackDetails() {
        Map<String, Object> details = AgentConversationLoopTraceDetails
                .controlledFallback("Ответ", "не выбран инструмент")
                .toMap();

        assertThat(details)
                .containsEntry("answerLength", "Ответ".length())
                .containsEntry("workflowFallbackSkipped", true)
                .containsEntry("rationale", "не выбран инструмент");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsPendingApprovalDetails() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "curation-action",
                AgentRuntimeObservation.Status.PENDING_APPROVAL,
                "Нужно подтверждение",
                Map.of("approvalId", 42)
        );

        Map<String, Object> details = AgentConversationLoopTraceDetails
                .pendingApproval("Нужно подтверждение", observation)
                .toMap();

        assertThat(details)
                .containsEntry("answerLength", "Нужно подтверждение".length())
                .containsEntry("pendingApproval", true)
                .containsEntry("capabilityName", "curation-action")
                .containsEntry("approvalId", "42");
    }

    @Test
    void exportsDeterministicDirectAnswerDetails() {
        assertThat(AgentConversationLoopTraceDetails.deterministicDecision("exactReply").toMap())
                .containsEntry("type", AgentRuntimeDecisionType.FINAL_ANSWER.name())
                .containsEntry("directAnswer", true)
                .containsEntry("deterministicDirectAnswer", true)
                .containsEntry("source", "exactReply");

        assertThat(AgentConversationLoopTraceDetails.deterministicFinalAnswer("OK", "exactReply").toMap())
                .containsEntry("answerLength", 2)
                .containsEntry("directAnswer", true)
                .containsEntry("deterministicDirectAnswer", true)
                .containsEntry("source", "exactReply");
    }

    @Test
    void exportsRuntimeUpdateProposalDetails() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "MEMORY_PROPOSE",
                AgentRuntimeObservation.Status.SUCCESS,
                "Предложение создано",
                Map.of("proposalId", 84)
        );

        Map<String, Object> details = AgentConversationLoopTraceDetails
                .runtimeUpdateProposal("Предложение создано", observation)
                .toMap();

        assertThat(details)
                .containsEntry("answerLength", "Предложение создано".length())
                .containsEntry("pendingRuntimeUpdateProposal", true)
                .containsEntry("capabilityName", "MEMORY_PROPOSE")
                .containsEntry("proposalId", "84");
    }

    @Test
    void exportsPlannerRepairAndTimeoutDetails() {
        assertThat(AgentConversationLoopTraceDetails.plannerRepairLeakSuppressed("Безопасный ответ").toMap())
                .containsEntry("answerLength", "Безопасный ответ".length())
                .containsEntry("plannerRepairLeakSuppressed", true);

        assertThat(AgentConversationLoopTraceDetails.timeout(15).toMap())
                .containsEntry("timeout", true)
                .containsEntry("runtimeMaxDurationSeconds", 15);
    }

    @Test
    void redactsDiagnosticTextBeforeExportingTraceDetails() {
        String secret = "TOKEN_SECRET_CONVERSATION_TRACE_20260630";
        AgentRuntimeObservation approvalObservation = new AgentRuntimeObservation(
                "curation-action token=" + secret,
                AgentRuntimeObservation.Status.PENDING_APPROVAL,
                "summary token=" + secret,
                Map.of("approvalId", "approval-" + secret)
        );
        AgentRuntimeObservation proposalObservation = new AgentRuntimeObservation(
                "MEMORY_PROPOSE token=" + secret,
                AgentRuntimeObservation.Status.SUCCESS,
                "proposal token=" + secret,
                Map.of("proposalId", "proposal-" + secret)
        );

        String exported = String.join(
                "\n",
                AgentConversationLoopTraceDetails
                        .controlledFallback("answer token=" + secret, "rationale token=" + secret)
                        .toMap()
                        .toString(),
                AgentConversationLoopTraceDetails
                        .pendingApproval("answer token=" + secret, approvalObservation)
                        .toMap()
                        .toString(),
                AgentConversationLoopTraceDetails
                        .runtimeUpdateProposal("answer token=" + secret, proposalObservation)
                        .toMap()
                        .toString(),
                AgentConversationLoopTraceDetails
                        .deterministicDecision("exactReply token=" + secret)
                        .toMap()
                        .toString()
        );

        assertThat(exported)
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }
}
