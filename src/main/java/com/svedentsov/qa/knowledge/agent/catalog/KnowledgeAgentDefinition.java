package com.svedentsov.qa.knowledge.agent.catalog;

public record KnowledgeAgentDefinition(
        String id,
        String configKey,
        KnowledgeAgentLevel level,
        String category,
        String name,
        String purpose,
        String output,
        String instruction,
        boolean enabledByDefault
) {
}
