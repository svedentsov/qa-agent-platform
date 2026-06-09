package com.svedentsov.qa.knowledge.agent.catalog;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KnowledgeAgentCatalogTest {

    private final KnowledgeAgentCatalog catalog = new KnowledgeAgentCatalog();

    @Test
    void containsEveryAgentPlannedForProductReadyDecomposition() {
        assertThat(catalog.definitions(KnowledgeAgentLevel.L4_ORCHESTRATOR)).hasSize(6);
        assertThat(catalog.definitions(KnowledgeAgentLevel.L3_SPECIALIST)).hasSize(28);
        assertThat(catalog.definitions(KnowledgeAgentLevel.L2_TOOL)).hasSize(17);

        assertThat(catalog.find("knowledge-analytics-decomposition-orchestrator")).isPresent();
        assertThat(catalog.find("document-structure-analyst")).isPresent();
        assertThat(catalog.find("human-review-assistant")).isPresent();
        assertThat(catalog.find("export-analysis-files-tool")).isPresent();
    }

    @Test
    void resolvesCamelCaseConfigKeysIntoCatalogInstructions() {
        var instructions = catalog.enabledAgentInstructions(Map.of("agents", Map.of(
                "apiContractSpecialist", true,
                "workflowExtractionSpecialist", true,
                "openQuestionDetector", false
        )));

        assertThat(instructions)
                .anyMatch(item -> item.startsWith("apiContractSpecialist:"))
                .anyMatch(item -> item.startsWith("workflowExtractionSpecialist:"))
                .noneMatch(item -> item.startsWith("openQuestionDetector:"));
    }
}
