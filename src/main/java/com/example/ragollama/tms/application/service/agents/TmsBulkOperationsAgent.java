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
import com.example.ragollama.tms.domain.model.BulkOperationResult;
import com.fasterxml.jackson.databind.ObjectMapper;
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
 * - DUPLICATE_DETECTION → DuplicateDetectionSkill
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
            BulkOperationResult.OperationType.DUPLICATE_DETECTION, "DuplicateDetectionSkill",
            BulkOperationResult.OperationType.MERGE_TAGS, "TagMergingSkill",
            BulkOperationResult.OperationType.STATUS_CHANGE, "BulkStatusChangeSkill",
            BulkOperationResult.OperationType.PRIORITY_CHANGE, "BulkPriorityChangeSkill"
    );

    public TmsBulkOperationsAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                AgentConfiguration.builder()
                        .domain(AgentDomain.ANALYSIS)
                        .name("test-case-bulk-operations")
                        .description("Агент для массовых операций над тест-кейсами: дубликаты, теги, статусы, приоритеты")
                        .skills(List.of("DuplicateDetectionSkill", "TagMergingSkill", "BulkStatusChangeSkill", "BulkPriorityChangeSkill"))
                        .defaultMode(AgentMode.SINGLE)
                        .adaptiveEnrichment(true)
                        .ragEnabled(false)
                        .historyEnabled(false)
                        .examplesEnabled(true)
                        .build());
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
                            ". Поддерживаемые: DUPLICATE_DETECTION, MERGE_TAGS, STATUS_CHANGE, PRIORITY_CHANGE"));
        }

        // Получаем имя skill для операции
        String skillName = OPERATION_TO_SKILL.get(opType);
        if (skillName == null) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "Операция " + opType + " не поддерживается"));
        }

        // Проверяем наличие skill
        if (!hasSkill(skillName)) {
            log.warn("Skill {} not found, operation will fail", skillName);
            return Mono.just(AgentResult.failure(getAgentName(),
                    "Skill " + skillName + " не зарегистрирован"));
        }

        // Обогащаем контекст именем skill и делегируем выполнение родительскому классу
        AgentContext enrichedContext = AgentContext.builder()
                .payload(mergePayload(context, skillName))
                .build();

        return super.doExecute(enrichedContext);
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
