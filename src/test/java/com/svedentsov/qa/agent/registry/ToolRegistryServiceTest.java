package com.svedentsov.qa.agent.registry;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.datageneration.domain.DataSubsetService;
import com.svedentsov.qa.agent.datageneration.impl.DataSubsetMaskerAgent;
import com.svedentsov.qa.agent.jira.domain.JiraTicketCreatorAgent;
import com.svedentsov.qa.optimization.CurationActionAgent;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.prompts.PromptService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class ToolRegistryServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void exportsCompactContractsAndPolicyForPlanner() throws Exception {
        AgentRegistryService registryService = new AgentRegistryService();
        registryService.register(new AccessibilityAuditorDouble());
        ToolRegistryService toolRegistryService = new ToolRegistryService(registryService, objectMapper);

        List<Map<String, Object>> descriptors = toolRegistryService.getToolDescriptors();
        List<Map<String, Object>> tools = objectMapper.readValue(
                toolRegistryService.getToolDescriptionsAsJson(),
                new TypeReference<>() {
                }
        );

        assertThat(descriptors).hasSize(1);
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

    @Test
    void exportsAgentsMdApprovalPolicyForWriteScopedTools() {
        AgentRegistryService registryService = new AgentRegistryService();
        registryService.register(new CurationActionAgent(mock(JiraTicketCreatorAgent.class), objectMapper));
        registryService.register(new DataSubsetMaskerAgent(
                mock(LlmClient.class),
                mock(PromptService.class),
                mock(DataSubsetService.class)
        ));
        ToolRegistryService toolRegistryService = new ToolRegistryService(registryService, objectMapper);

        List<Map<String, Object>> descriptors = toolRegistryService.getToolDescriptors();

        @SuppressWarnings("unchecked")
        Map<String, Object> curationPolicy = (Map<String, Object>) descriptor(descriptors, "curation-action").get("policy");
        assertThat(curationPolicy)
                .containsEntry("riskLevel", "HIGH")
                .containsEntry("requiresApproval", true);
        assertThat(policyList(curationPolicy, "permissions"))
                .contains("JIRA_WRITE", "KNOWLEDGE_CURATION_APPROVE");
        assertThat(policyList(curationPolicy, "writeScopes"))
                .contains("jira:issue", "knowledge-base:curation");
        assertThat(policyList(curationPolicy, "externalIntegrations"))
                .contains("jira");

        @SuppressWarnings("unchecked")
        Map<String, Object> maskingPolicy = (Map<String, Object>) descriptor(descriptors, "data-subset-masker").get("policy");
        assertThat(maskingPolicy)
                .containsEntry("riskLevel", "HIGH")
                .containsEntry("requiresApproval", true);
        assertThat(policyList(maskingPolicy, "permissions"))
                .contains("DATA_MASKING_APPROVE");
        assertThat(policyList(maskingPolicy, "writeScopes"))
                .contains("database:masked-subset");

        @SuppressWarnings("unchecked")
        Map<String, Object> maskingContract = (Map<String, Object>) descriptor(
                descriptors,
                "data-subset-masker"
        ).get("contract");
        @SuppressWarnings("unchecked")
        List<String> maskingRequiredFields = (List<String>) maskingContract.get("requiredFields");
        assertThat(maskingRequiredFields)
                .containsExactly("tableSchema", "goal");
        @SuppressWarnings("unchecked")
        Map<String, Object> maskingFields = (Map<String, Object>) maskingContract.get("fields");
        assertThat(maskingFields).containsKeys("tableSchema", "goal", "limit", "dryRun");
        @SuppressWarnings("unchecked")
        Map<String, Object> tableSchemaField = (Map<String, Object>) maskingFields.get("tableSchema");
        @SuppressWarnings("unchecked")
        Map<String, Object> limitField = (Map<String, Object>) maskingFields.get("limit");
        assertThat(tableSchemaField).containsEntry("type", "string");
        assertThat(limitField).containsEntry("type", "integer");
        @SuppressWarnings("unchecked")
        Map<String, Object> maskingInputSchema = (Map<String, Object>) maskingContract.get("inputSchema");
        assertThat(maskingInputSchema)
                .containsEntry("type", "object")
                .containsEntry("required", List.of("tableSchema", "goal"));
    }

    private Map<String, Object> descriptor(List<Map<String, Object>> descriptors, String name) {
        return descriptors.stream()
                .filter(descriptor -> name.equals(descriptor.get("name")))
                .findFirst()
                .orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private List<Object> policyList(Map<String, Object> policy, String key) {
        return (List<Object>) policy.get(key);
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
