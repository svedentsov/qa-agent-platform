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
import com.svedentsov.rag.tms.agent.skills.QualityGateSkill;
import com.svedentsov.rag.tms.agent.skills.ReviewSkill;
import com.svedentsov.rag.tms.agent.skills.TestStatisticsSkill;
import com.svedentsov.rag.tms.agent.tools.AgentToolRegistry;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * L4 Универсальный агент для Quality Gate.
 * <p>
 * Заменяет:
 * - TestCaseQualityGateAgent
 * - TestQualityAgent
 * - TestVerificationAgent
 * <p>
 * Оценивает качество тестирования и принимает решение о готовности релиза.
 * Использует адаптивное обогащение промптов через UnifiedTmsAgent.
 */
@Component
public class TmsQualityGateAgent extends UnifiedTmsAgent {

    public TmsQualityGateAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                TmsAgentConfiguration.builder()
                        .domain(AgentDomain.QUALITY)
                        .name("quality-gate")
                        .description("Универсальный агент для оценки качества тестирования, верификации и принятия решений о готовности релиза")
                        .level(AgentLevel.L4)
                        .categories(List.of("TESTING", "QUALITY", "RELEASE", "VERIFICATION"))
                        .skills(List.of(QualityGateSkill.NAME, ReviewSkill.NAME, TestStatisticsSkill.NAME))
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
