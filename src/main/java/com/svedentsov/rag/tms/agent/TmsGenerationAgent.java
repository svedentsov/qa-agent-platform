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
import com.svedentsov.rag.tms.agent.skills.ChecklistGenerationSkill;
import com.svedentsov.rag.tms.agent.skills.TestCaseGenerationSkill;
import com.svedentsov.rag.tms.agent.tools.AgentToolRegistry;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * L3 Универсальный агент для генерации тест-кейсов.
 * <p>
 * Заменяет:
 * - TestCaseGeneratorAgent
 * - TestChecklistAgent
 * <p>
 * Поддерживает генерацию различных типов тестов.
 * Использует адаптивное обогащение промптов через UnifiedTmsAgent.
 */
@Component
public class TmsGenerationAgent extends UnifiedTmsAgent {

    public TmsGenerationAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                TmsAgentConfiguration.builder()
                        .domain(AgentDomain.GENERATION)
                        .name("test-generator")
                        .description("Генерирует тест-кейсы и чек-листы на основе требований")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "GENERATION", "CHECKLIST"))
                        .skills(List.of(TestCaseGenerationSkill.NAME, ChecklistGenerationSkill.NAME))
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
