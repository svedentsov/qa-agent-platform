package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.registry.model.AgentContract;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentLifecycleStatus;
import com.svedentsov.qa.agent.registry.model.AgentPolicy;
import com.svedentsov.qa.agent.registry.model.AgentRuntimeSummary;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentOutputContractValidatorTest {

    private final AgentOutputContractValidator validator = new AgentOutputContractValidator();

    @Test
    void keepsResultWhenDefaultContractMatches() {
        AgentResult result = AgentResult.success("reader", Map.of("summary", "done"));

        AgentResult validated = validator.validate(result, definition("reader", AgentContract.defaultFor("reader")));

        assertThat(validated).isSameAs(result);
    }

    @Test
    void convertsMissingRequiredDetailToFailure() {
        AgentResult result = AgentResult.success("artifact-agent", Map.of("other", "value"));

        AgentResult validated = validator.validate(result, definition("artifact-agent", contractRequiringDetail("artifact")));

        assertThat(validated.status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(validated.summary()).contains("output contract violation").contains("$.details.artifact");
        assertThat(validated.details())
                .containsEntry("contractId", "artifact-agent@test")
                .containsEntry("originalStatus", "SUCCESS");
    }

    private AgentContract contractRequiringDetail(String fieldName) {
        return new AgentContract(
                "artifact-agent@test",
                "https://json-schema.org/draft/2020-12/schema",
                AgentContract.defaultFor("artifact-agent").inputSchema(),
                Map.of(
                        "type", "object",
                        "required", List.of("agentName", "status", "summary", "details"),
                        "properties", Map.of(
                                "agentName", Map.of("type", "string"),
                                "status", Map.of("type", "string", "enum", List.of("SUCCESS", "FAILURE", "PENDING")),
                                "summary", Map.of("type", "string"),
                                "details", Map.of(
                                        "type", "object",
                                        "required", List.of(fieldName),
                                        "properties", Map.of(fieldName, Map.of("type", "string"))
                                )
                        )
                )
        );
    }

    private AgentDefinition definition(String name, AgentContract contract) {
        return new AgentDefinition(
                name,
                "Test agent",
                "test." + name,
                AgentLevel.L2,
                AgentCategory.ANALYTICS,
                List.of(),
                null,
                "1.0.0",
                "test",
                AgentLifecycleStatus.ACTIVE,
                contract,
                AgentPolicy.none(),
                List.of(),
                List.of(),
                false,
                AgentRuntimeSummary.empty(),
                null,
                null,
                null
        );
    }
}
