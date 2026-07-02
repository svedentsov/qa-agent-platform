package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AgentModeE2eScenarioMatrixTest {

    private final ObjectMapper objectMapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Test
    void uiE2eScenarioMatrixKeepsMinimumRolloutGate() throws IOException {
        Matrix matrix = objectMapper.readValue(
                Path.of("docs/agent-mode-improvement/ui-e2e-scenario-matrix.json").toFile(),
                Matrix.class
        );

        assertThat(matrix.minimumRequiredScenarios()).isGreaterThanOrEqualTo(50);
        assertThat(matrix.scenarios()).hasSize(matrix.scenarioCount());
        assertThat(matrix.scenarios()).hasSizeGreaterThanOrEqualTo(matrix.minimumRequiredScenarios());
        assertThat(matrix.scenarios())
                .extracting(Scenario::id)
                .doesNotHaveDuplicates()
                .contains("E2E-001", "E2E-023", "E2E-037", "E2E-060");
        assertThat(matrix.scenarios())
                .extracting(Scenario::block)
                .contains(
                        "Routing",
                        "Context",
                        "Capabilities",
                        "Approval",
                        "Control Plane",
                        "Subagents",
                        "Scheduled Jobs",
                        "Task Board",
                        "Skills/Memory",
                        "Security/Trace"
                );
        assertThat(matrix.scenarios())
                .allSatisfy(scenario -> {
                    assertThat(scenario.title()).isNotBlank();
                    assertThat(scenario.automationTier()).isNotBlank();
                    assertThat(scenario.status()).isNotBlank();
                    assertThat(scenario.signals()).isNotEmpty();
                });
    }

    private record Matrix(
            int schemaVersion,
            int minimumRequiredScenarios,
            int scenarioCount,
            String executionStatus,
            List<Scenario> scenarios
    ) {
    }

    private record Scenario(
            String id,
            String block,
            String title,
            String automationTier,
            String status,
            List<String> signals
    ) {
    }
}
