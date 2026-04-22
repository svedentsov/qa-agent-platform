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
import com.svedentsov.qa.tms.agent.skills.PriorityAnalysisSkill;
import com.svedentsov.qa.tms.agent.skills.ReviewSkill;
import com.svedentsov.qa.tms.agent.skills.SmartTaggingSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * L3 Универсальный агент для анализа тест-кейсов.
 * <p>
 * Заменяет:
 * - TestCasePrioritizerAgent
 * - TestCaseAnalysisAgent
 * - TestQualityAgent
 * <p>
 * Использует адаптивное обогащение промптов через UnifiedTmsAgent.
 */
@Component
public class TmsAnalysisAgent extends UnifiedTmsAgent {

    public TmsAnalysisAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                TmsAgentConfiguration.builder()
                        .domain(AgentDomain.ANALYSIS)
                        .name("test-case-analyzer")
                        .promptTemplateName("test-case-prioritizer")
                        .description("Универсальный агент для анализа тест-кейсов: приоритет, ревью, тегирование")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "ANALYSIS", "REVIEW", "PRIORITY", "TAGGING"))
                        .skills(List.of(PriorityAnalysisSkill.NAME, ReviewSkill.NAME, SmartTaggingSkill.NAME))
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
