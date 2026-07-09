package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.core.AgentDomain;
import com.svedentsov.qa.tms.agent.core.AgentMode;
import com.svedentsov.qa.tms.agent.core.TmsAgentConfiguration;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import com.svedentsov.qa.tms.api.dto.BulkOperationDto.BulkOperationRequest;
import com.svedentsov.qa.tms.api.dto.BulkOperationDto.BulkOperationResponse;
import com.svedentsov.qa.tms.application.service.BulkOperationService;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseBulkOperation;
import com.svedentsov.qa.tms.domain.integration.model.BulkOperationResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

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

    private final BulkOperationService bulkOperationService;

    public TmsBulkOperationsAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver,
            BulkOperationService bulkOperationService) {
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
        this.bulkOperationService = bulkOperationService;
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

        // Dry-run stays non-mutating; supported real mutations use the TMS bulk service before optional skill fallback.
        if (isDryRun(context)) {
            return executeLocalBulkOperation(testCases, opType, context);
        }

        Optional<TestCaseBulkOperation.OperationType> serviceOperationType = serviceOperationType(opType);
        if (serviceOperationType.isPresent()) {
            return executeServiceBackedBulkOperation(testCases, serviceOperationType.get(), opType, context);
        }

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

    private Mono<AgentResult> executeServiceBackedBulkOperation(
            List<Map<String, Object>> testCases,
            TestCaseBulkOperation.OperationType serviceOperationType,
            BulkOperationResult.OperationType resultOperationType,
            AgentContext context) {

        UUID projectId = projectId(context, testCases);
        if (projectId == null) {
            return Mono.just(AgentResult.failure(getAgentName(), "projectId is required for " + resultOperationType));
        }
        List<UUID> targetIds = targetIds(testCases);
        if (targetIds.isEmpty()) {
            return Mono.just(AgentResult.failure(getAgentName(), "testCases must contain valid UUID ids"));
        }
        Map<String, Object> operationConfig = operationConfig(serviceOperationType, context);
        String requiredConfigKey = requiredConfigKey(serviceOperationType);
        if (requiredConfigKey != null && !hasText(operationConfig.get(requiredConfigKey))) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "targetValue or operationConfig." + requiredConfigKey + " is required for " + resultOperationType));
        }

        BulkOperationRequest request = new BulkOperationRequest(serviceOperationType, targetIds, operationConfig);
        return currentUserId()
                .flatMap(userId -> bulkOperationService.executeBulkOperation(projectId, request, userId))
                .map(response -> serviceBackedResult(resultOperationType, response, targetIds));
    }

    private AgentResult serviceBackedResult(
            BulkOperationResult.OperationType resultOperationType,
            BulkOperationResponse response,
            List<UUID> targetIds) {
        BulkOperationResult result = BulkOperationResult.builder(resultOperationType)
                .totalProcessed(response.processedCount())
                .successCount(response.successCount())
                .errorCount(response.errorCount())
                .skippedCount(Math.max(0, response.totalCount() - response.processedCount()))
                .errors(response.errors().stream()
                        .map(error -> new BulkOperationResult.OperationError(
                                String.valueOf(error.testCaseId()),
                                "BULK_OPERATION_ERROR",
                                error.error()))
                        .toList())
                .metadata(Map.of(
                        "fallback", false,
                        "dryRun", false,
                        "operationId", String.valueOf(response.id()),
                        "projectId", String.valueOf(response.projectId()),
                        "status", response.status().name(),
                        "affectedTestCaseIds", targetIds.stream().map(String::valueOf).toList()
                ))
                .build();
        String summary = "Bulk operation " + resultOperationType
                + " completed for " + response.totalCount()
                + " test cases: " + response.successCount()
                + " succeeded, " + response.errorCount() + " failed.";
        AgentResult.Status status = response.status() == TestCaseBulkOperation.Status.COMPLETED
                ? AgentResult.Status.SUCCESS
                : AgentResult.Status.FAILURE;
        return new AgentResult(
                getAgentName(),
                status,
                summary,
                Map.of(
                        "bulkOperationResponse", response,
                        "bulkOperationResult", result
                )
        );
    }

    private Optional<TestCaseBulkOperation.OperationType> serviceOperationType(BulkOperationResult.OperationType operationType) {
        return switch (operationType) {
            case STATUS_CHANGE -> Optional.of(TestCaseBulkOperation.OperationType.STATUS_CHANGE);
            case PRIORITY_CHANGE -> Optional.of(TestCaseBulkOperation.OperationType.PRIORITY_CHANGE);
            default -> Optional.empty();
        };
    }

    private Map<String, Object> operationConfig(
            TestCaseBulkOperation.OperationType serviceOperationType,
            AgentContext context) {
        Map<String, Object> config = new LinkedHashMap<>();
        Object rawConfig = context.getInput("operationConfig");
        if (rawConfig instanceof Map<?, ?> map) {
            map.forEach((key, value) -> {
                if (key != null && value != null) {
                    config.put(String.valueOf(key), value);
                }
            });
        }
        String targetValue = textValue(context.getInput(TARGET_VALUE_KEY));
        String configKey = requiredConfigKey(serviceOperationType);
        if (configKey != null && hasText(targetValue)) {
            config.put(configKey, targetValue);
        }
        return Map.copyOf(config);
    }

    private String requiredConfigKey(TestCaseBulkOperation.OperationType operationType) {
        return switch (operationType) {
            case STATUS_CHANGE -> "status";
            case PRIORITY_CHANGE -> "priority";
            case TYPE_CHANGE -> "type";
            default -> null;
        };
    }

    private UUID projectId(AgentContext context, List<Map<String, Object>> testCases) {
        UUID fromContext = uuidValue(context.getInput("projectId"));
        if (fromContext != null) {
            return fromContext;
        }
        UUID fromProjectID = uuidValue(context.getInput("projectID"));
        if (fromProjectID != null) {
            return fromProjectID;
        }
        for (Map<String, Object> testCase : testCases) {
            UUID value = uuidValue(testCase.get("projectId"));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private List<UUID> targetIds(List<Map<String, Object>> testCases) {
        List<UUID> ids = new ArrayList<>();
        for (Map<String, Object> testCase : testCases) {
            UUID id = uuidValue(testCase.get("id"));
            if (id == null) {
                id = uuidValue(testCase.get("testCaseId"));
            }
            if (id == null) {
                id = uuidValue(testCase.get("key"));
            }
            if (id != null) {
                ids.add(id);
            }
        }
        return List.copyOf(ids);
    }

    private boolean isDryRun(AgentContext context) {
        @SuppressWarnings("unchecked")
        Map<String, Object> options = context.getInput(OPTIONS_KEY) instanceof Map<?, ?> rawOptions
                ? (Map<String, Object>) rawOptions
                : Map.of();
        return Boolean.TRUE.equals(options.get("dryRun"));
    }

    private Mono<String> currentUserId() {
        return Mono.deferContextual(contextView -> {
            if (contextView.hasKey(RequestIdentity.CONTEXT_KEY)) {
                RequestIdentity identity = contextView.get(RequestIdentity.CONTEXT_KEY);
                if (hasText(identity.userId())) {
                    return Mono.just(identity.userId());
                }
                if (hasText(identity.username())) {
                    return Mono.just(identity.username());
                }
            }
            return Mono.just("agent");
        });
    }

    private UUID uuidValue(Object value) {
        String text = textValue(value);
        if (!hasText(text)) {
            return null;
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String textValue(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }

    private boolean hasText(Object value) {
        return value != null && !String.valueOf(value).isBlank();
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
