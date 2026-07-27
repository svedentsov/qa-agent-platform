package com.svedentsov.qa.orchestration.runtime.planning;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class RuntimePlannerDeploymentContractTest {

    @Test
    void localOllamaPlannerHasColdStartBudgetBelowOverallRuntimeDeadline() throws IOException {
        AgentWorkflowProperties defaults = new AgentWorkflowProperties();
        String application = Files.readString(
                Path.of("src/main/resources/application.yml"),
                StandardCharsets.UTF_8
        );
        String compose = Files.readString(Path.of("docker-compose.yml"), StandardCharsets.UTF_8);

        assertThat(defaults.getRuntimePlannerCallTimeoutSeconds()).isEqualTo(90);
        assertThat(defaults.getRuntimePlannerCallTimeoutSeconds())
                .isLessThan(defaults.getRuntimeMaxDurationSeconds());
        assertThat(application).contains(
                "runtime-planner-call-timeout-seconds: "
                        + "${APP_AGENT_WORKFLOW_RUNTIME_PLANNER_CALL_TIMEOUT_SECONDS:90}"
        );
        assertThat(compose).contains(
                "APP_AGENT_WORKFLOW_RUNTIME_PLANNER_CALL_TIMEOUT_SECONDS="
                        + "${APP_AGENT_WORKFLOW_RUNTIME_PLANNER_CALL_TIMEOUT_SECONDS:-90}"
        );
    }
}
