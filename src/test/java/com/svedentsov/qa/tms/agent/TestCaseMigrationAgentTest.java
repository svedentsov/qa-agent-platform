package com.svedentsov.qa.tms.agent;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TestCaseMigrationAgentTest {

    private final TestCaseMigrationAgent agent = new TestCaseMigrationAgent();

    @Test
    void migratesTestCasesInDryRunMode() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "sourceFormat", "legacy-xray",
                "targetFormat", "qa-agent-platform",
                "dryRun", true,
                "testCases", List.of(
                        Map.of(
                                "key", "TC-17",
                                "name", "Payment authorization success",
                                "steps", List.of("POST /payments with valid token", "Verify AUTHORIZED status"),
                                "expected", "Payment is authorized",
                                "priority", "High",
                                "tags", List.of("payment", "authorization")
                        )
                )
        ))).block();

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.details()).containsEntry("dryRun", true);
        assertThat(result.summary())
                .contains("dryRun=true")
                .contains("writeAction=validate-only")
                .contains("Payment authorization success(id=TC-17, steps=2)");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> migrated = (List<Map<String, Object>>) result.details().get("migratedTestCases");
        assertThat(migrated).hasSize(1);
        assertThat(migrated.get(0))
                .containsEntry("id", "TC-17")
                .containsEntry("title", "Payment authorization success")
                .containsEntry("expectedResult", "Payment is authorized");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> steps = (List<Map<String, Object>>) migrated.get(0).get("steps");
        assertThat(steps).hasSize(2);
        assertThat(steps.get(0)).containsEntry("action", "POST /payments with valid token");
    }

    @Test
    void returnsWarningsForIncompleteCases() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "sourceFormat", "csv",
                "targetFormat", "qa-agent-platform",
                "testCases", List.of(Map.of("description", "Missing title and steps"))
        ))).block();

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);

        @SuppressWarnings("unchecked")
        List<String> warnings = (List<String>) result.details().get("validationWarnings");
        assertThat(warnings)
                .anySatisfy(warning -> assertThat(warning).contains("title was missing"))
                .anySatisfy(warning -> assertThat(warning).contains("expected result is missing"))
                .anySatisfy(warning -> assertThat(warning).contains("steps are missing"));
    }
}
