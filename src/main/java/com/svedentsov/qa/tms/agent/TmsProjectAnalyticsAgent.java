package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.core.AgentDomain;
import com.svedentsov.qa.tms.agent.core.AgentMode;
import com.svedentsov.qa.tms.agent.core.TmsAgentConfiguration;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.service.AgentCoverageService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.skills.ProjectCoverageAnalysisSkill;
import com.svedentsov.qa.tms.agent.skills.TestDebtAnalysisSkill;
import com.svedentsov.qa.tms.agent.skills.TrendAnalysisSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
    private static final Pattern UUID_PATTERN = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
    );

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
                        .promptTemplateName("test-coverage-analyzer")
                        .description("Универсальный агент для аналитики проекта: покрытие, техдолг, влияние, кластеризация")
                        .skills(List.of(ProjectCoverageAnalysisSkill.NAME, TestDebtAnalysisSkill.NAME, TrendAnalysisSkill.NAME))
                        .defaultMode(AgentMode.SINGLE)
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
        UUID projectId = resolveProjectId(context);
        String analysisType = (String) context.getInputOrDefault("analysisType", COVERAGE);

        log.info("TmsProjectAnalyticsAgent: projectId={}, analysisType={}", projectId, analysisType);

        // Определяем skill на основе типа анализа
        context = enrichContextWithAnalysisType(context, analysisType, projectId);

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
            case DEBT -> TestDebtAnalysisSkill.NAME;
            case TREND -> TrendAnalysisSkill.NAME;
            case COVERAGE, IMPACT, CLUSTERING -> ProjectCoverageAnalysisSkill.NAME;
            default -> ProjectCoverageAnalysisSkill.NAME;
        };
    }

    /**
     * Обогащает контекст типом анализа.
     */
    private AgentContext enrichContextWithAnalysisType(AgentContext context, String analysisType, UUID projectId) {
        Map<String, Object> modifiedPayload = new HashMap<>(context.payload() != null ? context.payload() : Map.of());
        modifiedPayload.put("skillName", resolveSkillNameFromAnalysisType(analysisType));
        modifiedPayload.put("analysisType", analysisType);
        modifiedPayload.putIfAbsent("agentMode", AgentMode.SINGLE.name());
        if (projectId != null) {
            modifiedPayload.put("projectId", projectId.toString());
        }

        return AgentContext.builder()
                .payload(modifiedPayload)
                .build();
    }

    /**
     * Обогащает результат типом анализа.
     */
    @Override
    public Object createSkillContext(String skillName, AgentContext context, UUID testCaseId, UUID projectId) {
        UUID resolvedProjectId = projectId != null ? projectId : resolveProjectId(context);
        if (ProjectCoverageAnalysisSkill.NAME.equals(skillName)) {
            return ProjectCoverageAnalysisSkill.Context.forProject(
                    resolvedProjectId,
                    requirementsMap(context == null ? null : context.getInput("requirements")),
                    getAgentName()
            );
        }
        return super.createSkillContext(skillName, context, testCaseId, projectId);
    }

    private UUID resolveProjectId(AgentContext context) {
        if (context == null) {
            return null;
        }
        UUID explicit = extractProjectId(context);
        if (explicit != null) {
            return explicit;
        }
        return firstUuidFromText(context.getInput("query"))
                .or(() -> firstUuidFromText(context.getInput("task")))
                .or(() -> firstUuidFromText(context.getInput("userQuery")))
                .or(() -> firstUuidFromText(context.getInput("question")))
                .or(() -> firstUuidFromRuntimeArguments(context.payload()))
                .orElse(null);
    }

    private Optional<UUID> firstUuidFromRuntimeArguments(Map<String, Object> payload) {
        if (payload == null || !(payload.get("runtimeArguments") instanceof Map<?, ?> arguments)) {
            return Optional.empty();
        }
        return uuidValue(arguments.get("projectId"))
                .or(() -> uuidValue(arguments.get("tmsProjectId")))
                .or(() -> firstUuidFromText(arguments.get("query")))
                .or(() -> firstUuidFromText(arguments.get("task")))
                .or(() -> firstUuidFromText(arguments.get("userQuery")))
                .or(() -> firstUuidFromText(arguments.get("question")));
    }

    private Optional<UUID> uuidValue(Object value) {
        if (value instanceof UUID uuid) {
            return Optional.of(uuid);
        }
        if (value == null || String.valueOf(value).isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(String.valueOf(value).trim()));
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }

    private Optional<UUID> firstUuidFromText(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = UUID_PATTERN.matcher(String.valueOf(value));
        if (!matcher.find()) {
            return Optional.empty();
        }
        return uuidValue(matcher.group());
    }

    private static Map<String, Integer> requirementsMap(Object value) {
        if (!(value instanceof Map<?, ?> map) || map.isEmpty()) {
            return null;
        }
        Map<String, Integer> result = new LinkedHashMap<>();
        map.forEach((key, rawValue) -> {
            String requirementId = key == null ? "" : String.valueOf(key).trim();
            Integer count = intValue(rawValue);
            if (!requirementId.isEmpty() && count != null) {
                result.put(requirementId, count);
            }
        });
        return result.isEmpty() ? null : result;
    }

    private static Integer intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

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
