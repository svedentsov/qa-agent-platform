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
import com.svedentsov.qa.tms.agent.skills.ProjectCoverageAnalysisSkill;
import com.svedentsov.qa.tms.agent.skills.TestStatisticsSkill;
import com.svedentsov.qa.tms.agent.skills.TrendAnalysisSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * L3 Агент для аналитики проекта.
 * <p>
 * Заменяет:
 * - UniversalProjectAnalyticsAgent
 * - TestCaseAnalyticsAgent
 * <p>
 * Использует адаптивное обогащение промптов через UnifiedTmsAgent.
 */
@Component
public class TmsAnalyticsAgent extends UnifiedTmsAgent {

    public TmsAnalyticsAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                TmsAgentConfiguration.builder()
                        .domain(AgentDomain.ANALYTICS)
                        .name("project-statistics")
                        .promptTemplateName("test-metrics-analyzer")
                        .description("Агент для статистики проекта: статистика тестов, покрытие, тренды")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "ANALYTICS", "COVERAGE", "STATISTICS"))
                        .skills(List.of(TestStatisticsSkill.NAME, ProjectCoverageAnalysisSkill.NAME, TrendAnalysisSkill.NAME))
                        .defaultMode(AgentMode.ADAPTIVE)
                        .enrichmentConfig(TmsAgentConfiguration.EnrichmentConfig.builder()
                                .adaptiveEnabled(true)
                                .ragEnabled(true)
                                .examplesEnabled(true)
                                .historyEnabled(true)
                                .build())
                        .executionConfig(TmsAgentConfiguration.ExecutionConfig.defaultConfig())
                        .build(),
                strategyResolver);
    }
}
