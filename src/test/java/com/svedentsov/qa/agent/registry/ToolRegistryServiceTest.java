package com.svedentsov.qa.agent.registry;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ToolRegistryServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void exportsCompactContractsAndPolicyForPlanner() throws Exception {
        AgentRegistryService registryService = new AgentRegistryService();
        registryService.register(new AccessibilityAuditorDouble());
        ToolRegistryService toolRegistryService = new ToolRegistryService(registryService, objectMapper);

        List<Map<String, Object>> tools = objectMapper.readValue(
                toolRegistryService.getToolDescriptionsAsJson(),
                new TypeReference<>() {
                }
        );

        assertThat(tools).hasSize(1);
        Map<String, Object> tool = tools.getFirst();
        assertThat(tool).containsEntry("name", "accessibility-auditor");
        assertThat(tool).containsKeys("contract", "policy", "level", "category");

        @SuppressWarnings("unchecked")
        Map<String, Object> contract = (Map<String, Object>) tool.get("contract");
        List<?> requiredFields = (List<?>) contract.get("requiredFields");
        assertThat(requiredFields).hasSize(1);
        assertThat(requiredFields.getFirst()).isEqualTo("htmlContent");

        @SuppressWarnings("unchecked")
        Map<String, Object> fields = (Map<String, Object>) contract.get("fields");
        @SuppressWarnings("unchecked")
        Map<String, Object> htmlContent = (Map<String, Object>) fields.get("htmlContent");
        assertThat(htmlContent).containsEntry("type", "string");

        @SuppressWarnings("unchecked")
        Map<String, Object> policy = (Map<String, Object>) tool.get("policy");
        assertThat(policy)
                .containsEntry("riskLevel", "LOW")
                .containsEntry("requiresApproval", false);
    }

    @AgentMetadata(level = AgentLevel.L3, category = AgentCategory.UX_UI, tags = {"accessibility", "audit"})
    private static final class AccessibilityAuditorDouble implements ToolAgent {

        @Override
        public String getName() {
            return "accessibility-auditor";
        }

        @Override
        public String getDescription() {
            return "Audits HTML accessibility.";
        }

        @Override
        public boolean canHandle(AgentContext context) {
            return context.payload().containsKey("htmlContent");
        }

        @Override
        public Mono<AgentResult> execute(AgentContext context) {
            return Mono.just(AgentResult.success(getName(), Map.of()));
        }
    }
}
