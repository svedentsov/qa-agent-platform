package com.svedentsov.rag.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.AgentLevel;
import com.svedentsov.rag.shared.llm.UnifiedLlmClient;
import com.svedentsov.rag.shared.util.JsonExtractorUtil;
import com.svedentsov.rag.tms.agent.application.service.AgentCollaborationEventService;
import com.svedentsov.rag.tms.agent.core.AgentDomain;
import com.svedentsov.rag.tms.agent.core.AgentMode;
import com.svedentsov.rag.tms.agent.core.TmsAgentConfiguration;
import com.svedentsov.rag.tms.agent.execution.StrategyResolver;
import com.svedentsov.rag.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.rag.tms.agent.skills.ProjectCoverageAnalysisSkill;
import com.svedentsov.rag.tms.agent.skills.TestStatisticsSkill;
import com.svedentsov.rag.tms.agent.skills.TrendAnalysisSkill;
import com.svedentsov.rag.tms.agent.tools.AgentToolRegistry;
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
