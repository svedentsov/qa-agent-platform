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
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    private static final Pattern UUID_PATTERN = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
    );

    private final TestCaseRepository testCaseRepository;

    public TmsAnalyticsAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver,
            TestCaseRepository testCaseRepository) {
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
        this.testCaseRepository = testCaseRepository;
    }

    @Override
    public Object createSkillContext(String skillName, com.svedentsov.qa.agent.AgentContext context, UUID testCaseId, UUID projectId) {
        if (TestStatisticsSkill.NAME.equals(skillName)) {
            UUID resolvedProjectId = projectId != null ? projectId : resolveProjectIdForStatistics(context);
            if (resolvedProjectId == null) {
                return TestStatisticsSkill.Context.fromTestCases(List.of());
            }
            return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(resolvedProjectId)
                    .collectList()
                    .map(TestStatisticsSkill.Context::fromTestCases);
        }
        return super.createSkillContext(skillName, context, testCaseId, projectId);
    }

    private UUID resolveProjectIdForStatistics(com.svedentsov.qa.agent.AgentContext context) {
        if (context == null) {
            return null;
        }
        return uuidValue(context.getInput("projectId"))
                .or(() -> uuidValue(context.getInput("tmsProjectId")))
                .or(() -> firstUuidFromText(context.getInput("query")))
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
}
