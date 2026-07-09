package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.skills.TestStatisticsSkill;
import com.svedentsov.qa.tms.agent.skills.TrendAnalysisSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class TmsTestRunAnalyticsAliasAgent extends TmsAliasAgent {

    public TmsTestRunAnalyticsAliasAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver
    ) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                strategyResolver,
                analyticsConfig("test-run-analytics", "Test run analytics agent for trends and failure patterns",
                        "test-run-analytics", List.of(TestStatisticsSkill.NAME, TrendAnalysisSkill.NAME)));
    }
}
