package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.core.AgentConfiguration;
import com.example.ragollama.tms.application.service.agents.core.AgentDomain;
import com.example.ragollama.tms.application.service.agents.core.AgentMode;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * L3 Универсальный агент для аналитики проекта.
 * <p>
 * Объединяет функциональность:
 * - Coverage Analyzer - анализ покрытия
 * - Debt Analyzer - анализ техдолга
 * - Impact Analysis - анализ влияния
 * - Clustering - кластеризация тест-кейсов
 * <p>
 * Режимы работы:
 * - SINGLE - один тип анализа
 * - DASHBOARD - сводка для дашборда
 * - FULL - полный анализ
 */
@Slf4j
@Component
public class TmsProjectAnalyticsAgent extends UnifiedTmsAgent {

    // Типы анализа
    public static final String COVERAGE = "COVERAGE";
    public static final String DEBT = "DEBT";
    public static final String IMPACT = "IMPACT";
    public static final String CLUSTERING = "CLUSTERING";
    public static final String TREND = "TREND";

    // Режимы анализа (для обратной совместимости с контроллерами)
    public static final String MODE_SINGLE = "SINGLE";
    public static final String MODE_DASHBOARD = "DASHBOARD";
    public static final String MODE_FULL = "FULL";

    public TmsProjectAnalyticsAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                AgentConfiguration.builder()
                        .domain(AgentDomain.ANALYTICS)
                        .name("project-analytics")
                        .description("Универсальный агент для аналитики проекта: покрытие, техдолг, влияние, кластеризация")
                        .skills(List.of("ProjectCoverageAnalysisSkill", "TestDebtAnalysisSkill", "TrendAnalysisSkill", "ImpactAnalysisSkill", "TestClusteringSkill"))
                        .defaultMode(AgentMode.ADAPTIVE)
                        .adaptiveEnrichment(true)
                        .ragEnabled(true)
                        .historyEnabled(true)
                        .examplesEnabled(true)
                        .build());
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID projectId = extractProjectId(context);
        String analysisType = (String) context.getInputOrDefault("analysisType", COVERAGE);

        log.info("TmsProjectAnalyticsAgent: projectId={}, analysisType={}", projectId, analysisType);

        // Определяем skill на основе типа анализа
        String skillName = resolveSkillNameFromAnalysisType(analysisType);
        context = enrichContextWithAnalysisType(context, analysisType);

        return super.doExecute(context)
                .map(result -> enrichResultWithAnalysisType(result, analysisType));
    }

    /**
     * Определяет имя skill на основе типа анализа.
     */
    private String resolveSkillNameFromAnalysisType(String analysisType) {
        return switch (analysisType.toUpperCase()) {
            case COVERAGE -> "ProjectCoverageAnalysisSkill";
            case DEBT -> "TestDebtAnalysisSkill";
            case IMPACT -> "ImpactAnalysisSkill";
            case CLUSTERING -> "TestClusteringSkill";
            case TREND -> "TrendAnalysisSkill";
            default -> "ProjectCoverageAnalysisSkill";
        };
    }

    /**
     * Обогащает контекст типом анализа.
     */
    private AgentContext enrichContextWithAnalysisType(AgentContext context, String analysisType) {
        Map<String, Object> modifiedPayload = new HashMap<>(context.payload() != null ? context.payload() : Map.of());
        modifiedPayload.put("skillName", resolveSkillNameFromAnalysisType(analysisType));
        modifiedPayload.put("analysisType", analysisType);

        return AgentContext.builder()
                .payload(modifiedPayload)
                .build();
    }

    /**
     * Обогащает результат типом анализа.
     */
    private AgentResult enrichResultWithAnalysisType(AgentResult result, String analysisType) {
        if (result.data() != null) {
            @SuppressWarnings("unchecked")
            Map<String, Object> data = new HashMap<>(result.data());
            data.put("analysisType", analysisType);
            return new AgentResult(
                    result.agentName(),
                    result.status(),
                    result.summary(),
                    data
            );
        }
        return result;
    }
}