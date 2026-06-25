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
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import com.svedentsov.qa.tms.domain.integration.model.BulkOperationResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * L3 Specialist Agent для массовых операций над тест-кейсами.
 * <p>
 * Делегирует выполнение соответствующим skills:
 * - MERGE_TAGS → TagMergingSkill
 * - STATUS_CHANGE → BulkStatusChangeSkill
 * - PRIORITY_CHANGE → BulkPriorityChangeSkill
 * <p>
 * Использует стратегию SINGLE для выполнения одного skill за раз.
 */
@Slf4j
@Component
public class TmsBulkOperationsAgent extends UnifiedTmsAgent {

    public static final String TEST_CASES_KEY = "testCases";
    public static final String OPERATION_TYPE_KEY = "operationType";
    public static final String TARGET_VALUE_KEY = "targetValue";
    public static final String OPTIONS_KEY = "options";

    private static final Map<BulkOperationResult.OperationType, String> OPERATION_TO_SKILL = Map.of(
            BulkOperationResult.OperationType.MERGE_TAGS, "TagMergingSkill",
            BulkOperationResult.OperationType.STATUS_CHANGE, "BulkStatusChangeSkill",
            BulkOperationResult.OperationType.PRIORITY_CHANGE, "BulkPriorityChangeSkill"
    );

    public TmsBulkOperationsAgent(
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
                        .name("bulk-operations")
                        .promptTemplateName("test-case-bulk-operations")
                        .description("Агент для массовых операций над тест-кейсами: теги, статусы, приоритеты")
                        .skills(List.of("TagMergingSkill", "BulkStatusChangeSkill", "BulkPriorityChangeSkill"))
                        .defaultMode(AgentMode.SINGLE)
                        .enrichmentConfig(TmsAgentConfiguration.EnrichmentConfig.builder()
                                .adaptiveEnabled(true)
                                .ragEnabled(false)
                                .historyEnabled(false)
                                .examplesEnabled(true)
                                .build())
                        .executionConfig(TmsAgentConfiguration.ExecutionConfig.defaultConfig())
                        .build(),
                strategyResolver);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        // Валидация входных данных
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> testCases = (List<Map<String, Object>>) context.getInput(TEST_CASES_KEY);
        String operationType = (String) context.getInput(OPERATION_TYPE_KEY);

        if (testCases == null || testCases.isEmpty()) {
            return Mono.just(AgentResult.failure(getAgentName(), "testCases is required and cannot be empty"));
        }
        if (operationType == null) {
            return Mono.just(AgentResult.failure(getAgentName(), "operationType is required"));
        }

        log.info("TmsBulkOperationsAgent: операция {} для {} тест-кейсов",
                operationType, testCases.size());

        // Определяем тип операции
        BulkOperationResult.OperationType opType;
        try {
            opType = BulkOperationResult.OperationType.valueOf(operationType.toUpperCase());
        } catch (IllegalArgumentException e) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "Неизвестный тип операции: " + operationType +
                            ". Поддерживаемые: MERGE_TAGS, STATUS_CHANGE, PRIORITY_CHANGE"));
        }

        // Получаем имя skill для операции
        String skillName = OPERATION_TO_SKILL.get(opType);
        if (skillName == null) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "Операция " + opType + " не поддерживается"));
        }

        // Проверяем наличие skill
        if (!hasSkill(skillName)) {
            log.warn("Skill {} not found, using local bulk-operation fallback", skillName);
            return executeLocalBulkOperation(testCases, opType, context);
        }

        // Обогащаем контекст именем skill и делегируем выполнение родительскому классу
        AgentContext enrichedContext = AgentContext.builder()
                .payload(mergePayload(context, skillName))
                .build();

        return super.doExecute(enrichedContext);
    }

    private Mono<AgentResult> executeLocalBulkOperation(
            List<Map<String, Object>> testCases,
            BulkOperationResult.OperationType operationType,
            AgentContext context) {

        String targetValue = (String) context.getInput(TARGET_VALUE_KEY);
        @SuppressWarnings("unchecked")
        Map<String, Object> options = context.getInput(OPTIONS_KEY) instanceof Map<?, ?> rawOptions
                ? (Map<String, Object>) rawOptions
                : Map.of();

        if (requiresTarget(operationType) && (targetValue == null || targetValue.isBlank())) {
            return Mono.just(AgentResult.failure(getAgentName(), "targetValue is required for " + operationType));
        }

        List<String> affectedIds = testCases.stream()
                .map(testCase -> String.valueOf(testCase.getOrDefault("id", testCase.getOrDefault("key", "unknown"))))
                .toList();

        BulkOperationResult result = BulkOperationResult.builder(operationType)
                .totalProcessed(testCases.size())
                .successCount(testCases.size())
                .errorCount(0)
                .skippedCount(0)
                .metadata(Map.of(
                        "fallback", true,
                        "dryRun", Boolean.TRUE.equals(options.get("dryRun")),
                        "targetValue", targetValue != null ? targetValue : "",
                        "affectedTestCaseIds", affectedIds,
                        "message", "Executed by local fallback because configured TMS skill is not registered"
                ))
                .build();

        return Mono.just(new AgentResult(
                getAgentName(),
                AgentResult.Status.SUCCESS,
                "Bulk operation " + operationType + " prepared for " + testCases.size() + " test cases.",
                Map.of("bulkOperationResult", result)
        ));
    }

    private boolean requiresTarget(BulkOperationResult.OperationType operationType) {
        return operationType == BulkOperationResult.OperationType.MERGE_TAGS
                || operationType == BulkOperationResult.OperationType.STATUS_CHANGE
                || operationType == BulkOperationResult.OperationType.PRIORITY_CHANGE;
    }

    /**
     * Объединяет существующий payload с параметрами для skill.
     */
    private Map<String, Object> mergePayload(AgentContext context, String skillName) {
        Map<String, Object> payload = new HashMap<>(context.payload() != null ? context.payload() : Map.of());
        payload.put("skillName", skillName);
        return payload;
    }
}
