package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeAgentResultDetailsTest {

    @Test
    void exportsStableAgentResultDetails() {
        AgentResult result = new AgentResult(
                "root-cause-analyzer",
                AgentResult.Status.SUCCESS,
                "Причина найдена",
                Map.of("answer", "Проблема в моках", "artifactId", "artifact-7")
        );

        Map<String, Object> details = AgentRuntimeAgentResultDetails.from(result).toMap();

        assertThat(details)
                .containsEntry("agentName", "root-cause-analyzer")
                .containsEntry("status", "SUCCESS")
                .containsEntry("summary", "Причина найдена");
        Map<?, ?> resultDetails = (Map<?, ?>) details.get("resultDetails");
        assertThat(resultDetails.get("answer")).isEqualTo(AgentRuntimeRedactor.REDACTED);
        assertThat(resultDetails.get("artifactId")).isEqualTo("artifact-7");
    }

    @Test
    void redactsDirectAgentResultDetailsBeforeExportingMap() {
        String secret = "TOKEN_SECRET_AGENT_RESULT_DETAILS_20260630";
        AgentResult result = new AgentResult(
                "root-cause-analyzer token=" + secret,
                AgentResult.Status.FAILURE,
                "summary token=" + secret,
                Map.of(
                        "authorization", "Bearer " + secret,
                        "notes", "token=" + secret,
                        "safeMetricCount", 2
                )
        );

        Map<String, Object> details = AgentRuntimeAgentResultDetails.from(result).toMap();

        assertThat(details.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("agentName").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("summary").toString()).contains(AgentRuntimeRedactor.REDACTED);
        Map<?, ?> resultDetails = (Map<?, ?>) details.get("resultDetails");
        assertThat(resultDetails.get("authorization")).isEqualTo(AgentRuntimeRedactor.REDACTED);
        assertThat(resultDetails.get("notes").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(resultDetails.get("safeMetricCount")).isEqualTo(2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedResultDetailsAndExportsImmutableMap() {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("score", 7);
        Map<String, Object> resultPayload = new LinkedHashMap<>();
        resultPayload.put("evidence", evidence);
        AgentResult result = new AgentResult(
                "root-cause-analyzer",
                AgentResult.Status.SUCCESS,
                "Готово",
                resultPayload
        );

        AgentRuntimeAgentResultDetails runtimeDetails = AgentRuntimeAgentResultDetails.from(result);
        evidence.put("score", 9);
        Map<String, Object> exported = runtimeDetails.toMap();
        Map<String, Object> resultDetails = (Map<String, Object>) exported.get("resultDetails");
        Map<String, Object> exportedEvidence = (Map<String, Object>) resultDetails.get("evidence");

        assertThat(exportedEvidence).containsEntry("score", 7);
        assertThatThrownBy(() -> exported.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedEvidence.put("score", 10))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
