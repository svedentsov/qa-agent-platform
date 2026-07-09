package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.core.AgentDomain;
import com.svedentsov.qa.tms.agent.core.AgentMode;
import com.svedentsov.qa.tms.agent.core.TmsAgentConfiguration;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;

import java.util.List;

abstract class TmsAliasAgent extends UnifiedTmsAgent {

    protected TmsAliasAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver,
            TmsAgentConfiguration configuration
    ) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                configuration, strategyResolver);
    }

    protected static TmsAgentConfiguration integrationConfig(String name, String description) {
        return TmsAgentConfiguration.builder()
                .domain(AgentDomain.INTEGRATION)
                .name(name)
                .promptTemplateName("agent-cicd-integration")
                .description(description)
                .level(AgentLevel.L3)
                .categories(List.of("INTEGRATION", "TESTING"))
                .skills(List.of())
                .defaultMode(AgentMode.SEQUENTIAL)
                .enrichmentConfig(TmsAgentConfiguration.EnrichmentConfig.disabled())
                .executionConfig(TmsAgentConfiguration.ExecutionConfig.sequential())
                .build();
    }

    protected static TmsAgentConfiguration analyticsConfig(
            String name,
            String description,
            String promptTemplateName,
            List<String> skills
    ) {
        return TmsAgentConfiguration.builder()
                .domain(AgentDomain.ANALYTICS)
                .name(name)
                .promptTemplateName(promptTemplateName)
                .description(description)
                .level(AgentLevel.L3)
                .categories(List.of("TESTING", "ANALYTICS"))
                .skills(skills)
                .defaultMode(AgentMode.SEQUENTIAL)
                .enrichmentConfig(TmsAgentConfiguration.EnrichmentConfig.disabled())
                .executionConfig(TmsAgentConfiguration.ExecutionConfig.sequential())
                .build();
    }
}
