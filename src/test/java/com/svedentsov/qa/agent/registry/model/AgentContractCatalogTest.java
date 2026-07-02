package com.svedentsov.qa.agent.registry.model;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentContractCatalogTest {

    @Test
    void providesInputOverlaysForStabilizedChatSafeAgents() {
        assertThat(AgentContractCatalog.overlayAgentNames()).hasSizeGreaterThanOrEqualTo(30);

        AgentContract contract = AgentContractCatalog.enrich(
                "accessibility-auditor",
                AgentContract.defaultFor("accessibility-auditor")
        );

        assertThat(contract.inputSchema())
                .containsEntry("type", "object")
                .containsEntry("additionalProperties", true);
        List<?> required = (List<?>) contract.inputSchema().get("required");
        assertThat(required).hasSize(1);
        assertThat(required.getFirst()).isEqualTo("htmlContent");

        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) contract.inputSchema().get("properties");
        assertThat(properties).containsKey("htmlContent");
    }

    @Test
    void keepsDefaultContractWhenAgentHasNoOverlay() {
        AgentContract fallback = AgentContract.defaultFor("unknown-agent");

        assertThat(AgentContractCatalog.enrich("unknown-agent", fallback)).isSameAs(fallback);
    }

    @Test
    void readOnlyChecklistUsesTypedQuestionContextContract() {
        AgentContract contract = AgentContractCatalog.enrich(
                "read-only-checklist",
                AgentContract.defaultFor("read-only-checklist")
        );

        @SuppressWarnings("unchecked")
        List<String> required = (List<String>) contract.inputSchema().get("required");
        assertThat(required).containsExactly("question", "context");

        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) contract.inputSchema().get("properties");
        assertThat(properties).containsKeys("question", "context");
        assertThat(((Map<?, ?>) properties.get("question")).get("description").toString())
                .contains("Входное поле workflow", "read-only-checklist");
    }
}
