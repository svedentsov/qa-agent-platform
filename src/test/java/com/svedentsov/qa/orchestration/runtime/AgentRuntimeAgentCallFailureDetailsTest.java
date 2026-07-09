package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.execution.AgentRuntimeAgentCallFailureDetails;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeAgentCallFailureDetailsTest {

    @Test
    void exportsMissingTargetDetails() {
        Map<String, Object> details = AgentRuntimeAgentCallFailureDetails.missingTarget().toMap();

        assertThat(details)
                .containsEntry("decisionType", "CALL_AGENT")
                .doesNotContainKey("target");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsUnavailableTargetDetails() {
        Map<String, Object> details = AgentRuntimeAgentCallFailureDetails
                .targetUnavailable("root-cause-analyzer")
                .toMap();

        assertThat(details)
                .containsEntry("target", "root-cause-analyzer")
                .doesNotContainKey("errorType");
    }

    @Test
    void exportsExecutionErrorDetails() {
        Map<String, Object> details = AgentRuntimeAgentCallFailureDetails
                .executionError(new IllegalStateException("boom"))
                .toMap();

        assertThat(details)
                .containsEntry("errorType", IllegalStateException.class.getSimpleName())
                .doesNotContainKey("customAgentId");
    }

    @Test
    void exportsRussianFallbackWhenExecutionErrorTypeIsUnknown() {
        Map<String, Object> details = AgentRuntimeAgentCallFailureDetails
                .executionError(null)
                .toMap();

        assertThat(details).containsEntry("errorType", "Неизвестный тип ошибки");
    }

    @Test
    void exportsCustomAgentErrorDetailsWithEmptyIdFallback() {
        Map<String, Object> details = AgentRuntimeAgentCallFailureDetails
                .customAgentExecutionError(new IllegalArgumentException("boom"), null)
                .toMap();

        assertThat(details)
                .containsEntry("errorType", IllegalArgumentException.class.getSimpleName())
                .containsEntry("customAgentId", "");
    }

    @Test
    void redactsTargetAndCustomAgentIdBeforeExportingFailureDetails() {
        Map<String, Object> targetDetails = AgentRuntimeAgentCallFailureDetails
                .targetUnavailable("agent TOKEN_SECRET_CALL_AGENT_FAILURE_20260630")
                .toMap();
        Map<String, Object> customDetails = AgentRuntimeAgentCallFailureDetails
                .customAgentExecutionError(
                        new IllegalArgumentException("boom"),
                        "custom TOKEN_SECRET_CALL_AGENT_FAILURE_20260630"
                )
                .toMap();

        assertThat(targetDetails.toString())
                .doesNotContain("TOKEN_SECRET_CALL_AGENT_FAILURE_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(customDetails.toString())
                .doesNotContain("TOKEN_SECRET_CALL_AGENT_FAILURE_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
    }
}
