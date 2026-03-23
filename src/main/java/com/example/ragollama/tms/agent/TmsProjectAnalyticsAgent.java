package com.example.ragollama.tms.agent;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.agent.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.agent.application.service.AgentCoverageService;
import com.example.ragollama.tms.agent.core.AgentDomain;
import com.example.ragollama.tms.agent.core.AgentMode;
import com.example.ragollama.tms.agent.core.TmsAgentConfiguration;
import com.example.ragollama.tms.agent.execution.StrategyResolver;
import com.example.ragollama.tms.agent.skills.AgentSkillRegistry;
import com.example.ragollama.tms.agent.tools.AgentToolRegistry;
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

    private final AgentCoverageService coverageService;

    public TmsProjectAnalyticsAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver,
            AgentCoverageService coverageService) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                TmsAgentConfiguration.builder()
                        .domain(AgentDomain.ANALYTICS)
                        .name("project-analytics")
                        .description("Универсальный агент для аналитики проекта: покрытие, техдолг, влияние, кластеризация")
                        .skills(List.of("ProjectCoverageAnalysisSkill", "TestDebtAnalysisSkill", "TrendAnalysisSkill", "ImpactAnalysisSkill", "TestClusteringSkill"))
                        .defaultMode(AgentMode.ADAPTIVE)
                        .enrichmentConfig(TmsAgentConfiguration.EnrichmentConfig.builder()
                                .adaptiveEnabled(true)
                                .ragEnabled(true)
                                .historyEnabled(true)
                                .examplesEnabled(true)
                                .build())
                        .executionConfig(TmsAgentConfiguration.ExecutionConfig.defaultConfig())
                        .build(),
                strategyResolver);
        this.coverageService = coverageService;
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID projectId = extractProjectId(context);
        String analysisType = (String) context.getInputOrDefault("analysisType", COVERAGE);

        log.info("TmsProjectAnalyticsAgent: projectId={}, analysisType={}", projectId, analysisType);

        // Определяем skill на основе типа анализа
        String skillName = resolveSkillNameFromAnalysisType(analysisType);
        context = enrichContextWithAnalysisType(context, analysisType);

        // Для анализа покрытия обогащаем контекст историческими данными
        Mono<AgentContext> enrichedContextMono = COVERAGE.equals(analysisType) && projectId != null
                ? enrichContextWithCoverageHistory(context, projectId)
                : Mono.just(context);

        return enrichedContextMono
                .flatMap(super::doExecute)
                .map(result -> enrichResultWithAnalysisType(result, analysisType));
    }

    /**
     * Обогащает контекст историческими данными о покрытии.
     */
    private Mono<AgentContext> enrichContextWithCoverageHistory(AgentContext context, UUID projectId) {
        return coverageService.getProjectCoverage(projectId)
                .collectList()
                .map(coverageHistory -> {
                    Map<String, Object> modifiedPayload = new HashMap<>(context.payload() != null ? context.payload() : Map.of());
                    modifiedPayload.put("coverageHistory", coverageHistory);
                    modifiedPayload.put("agentName", "project-analytics");

                    return AgentContext.builder()
                            .payload(modifiedPayload)
                            .build();
                })
                .onErrorResume(e -> {
                    log.warn("Failed to load coverage history: {}", e.getMessage());
                    return Mono.just(context);
                });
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