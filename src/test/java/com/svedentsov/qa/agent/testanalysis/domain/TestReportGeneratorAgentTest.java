package com.svedentsov.qa.agent.testanalysis.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TestReportGeneratorAgentTest {

    private final TestReportGeneratorAgent agent = new TestReportGeneratorAgent();

    @Test
    void summarizesTestResults() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "testResults", List.of(
                        Map.of("name", "TC-1", "status", "PASSED"),
                        Map.of("name", "TC-2", "status", "FAILED"),
                        Map.of("name", "TC-3", "status", "SKIPPED")
                )
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        @SuppressWarnings("unchecked")
        Map<String, Object> report = (Map<String, Object>) result.details().get("testReport");
        assertThat(report).containsEntry("failed", 1L).containsEntry("risk", "HIGH");
    }
}
