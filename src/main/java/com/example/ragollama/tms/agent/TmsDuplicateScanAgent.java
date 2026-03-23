package com.example.ragollama.tms.agent;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.agent.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.agent.core.AgentDomain;
import com.example.ragollama.tms.agent.core.AgentMode;
import com.example.ragollama.tms.agent.core.TmsAgentConfiguration;
import com.example.ragollama.tms.agent.execution.StrategyResolver;
import com.example.ragollama.tms.agent.skills.*;
import com.example.ragollama.tms.agent.tools.AgentToolRegistry;
import com.example.ragollama.tms.api.dto.DuplicateScanDtos;
import com.example.ragollama.tms.api.dto.DuplicateScanDtos.ActionType;
import com.example.ragollama.tms.api.dto.DuplicateScanDtos.DuplicatePair;
import com.example.ragollama.tms.application.service.DuplicateScanPersistenceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * L3 Агент для поиска дублирующихся тест-кейсов.
 * <p>
 * Анализирует список тест-кейсов на предмет дубликатов,
 * классифицирует их по степени схожести и предлагает действия.
 * <p>
 * Режимы работы:
 * 1. SCAN_ONLY - только поиск дубликатов
 * 2. SCAN_WITH_ACTIONS - поиск + генерация предложений
 * 3. APPLY_ACTION - применение конкретного действия
 * <p>
 * Особенности:
 * - Использует DuplicateDetectionSkill для анализа
 * - Использует DuplicateActionSkill для применения действий
 * - Сохраняет историю в DuplicateScanSession
 * - Отправляет события прогресса через SSE
 */
@Slf4j
@Component
public class TmsDuplicateScanAgent extends UnifiedTmsAgent {

    // Ключи контекста
    public static final String TEST_CASE_IDS_KEY = "testCaseIds";
    public static final String PROJECT_ID_KEY = "projectId";
    public static final String SIMILARITY_THRESHOLD_KEY = "similarityThreshold";
    public static final String INCLUDE_ACTIONS_KEY = "includeActions";
    public static final String AUTO_APPLY_KEY = "autoApply";
    public static final String ACTION_KEY = "action";
    public static final String PRIMARY_TEST_CASE_ID_KEY = "primaryTestCaseId";
    public static final String DUPLICATE_TEST_CASE_ID_KEY = "duplicateTestCaseId";
    public static final String REASON_KEY = "reason";

    private final DuplicateScanPersistenceService persistenceService;

    public TmsDuplicateScanAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            DuplicateScanPersistenceService persistenceService,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                TmsAgentConfiguration.builder()
                        .domain(AgentDomain.SIMILARITY)
                        .name("similarity")
                        .description("Находит дублирующиеся тест-кейсы и предлагает действия по их устранению")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "SIMILARITY", "DEDUPLICATION"))
                        .skills(List.of(DuplicateDetectionSkill.NAME, DuplicateActionSkill.NAME))
                        .defaultMode(AgentMode.SINGLE)
                        .enrichmentConfig(TmsAgentConfiguration.EnrichmentConfig.disabled())
                        .executionConfig(TmsAgentConfiguration.ExecutionConfig.defaultConfig())
                        .build(),
                strategyResolver);

        this.persistenceService = persistenceService;
    }

    @Override
    public boolean canHandle(AgentContext context) {
        // Поддерживаем два режима:
        // 1. Сканирование: наличие testCaseIds
        // 2. Применение действия: наличие action + primaryTestCaseId + duplicateTestCaseId
        return context.payload().containsKey(TEST_CASE_IDS_KEY)
                || (context.payload().containsKey(ACTION_KEY)
                && context.payload().containsKey(PRIMARY_TEST_CASE_ID_KEY)
                && context.payload().containsKey(DUPLICATE_TEST_CASE_ID_KEY));
    }

    @Override
    public Object createSkillContext(
            String skillName,
            AgentContext context,
            UUID testCaseId,
            UUID projectId) {

        // Определяем режим по наличию ключей
        if (DuplicateDetectionSkill.NAME.equals(skillName)) {
            return createDetectionContext(context);
        } else if (DuplicateActionSkill.NAME.equals(skillName)) {
            return createActionContext(context);
        }

        throw new IllegalArgumentException("Unknown skill: " + skillName);
    }

    /**
     * Создаёт контекст для обнаружения дубликатов.
     */
    private Object createDetectionContext(AgentContext context) {
        @SuppressWarnings("unchecked")
        List<String> testCaseIdsStr = (List<String>) context.payload().get(TEST_CASE_IDS_KEY);
        String projectIdStr = (String) context.payload().get(PROJECT_ID_KEY);
        Double similarityThreshold = (Double) context.payload().get(SIMILARITY_THRESHOLD_KEY);
        Boolean includeActions = (Boolean) context.payload().get(INCLUDE_ACTIONS_KEY);

        // Валидация
        if (testCaseIdsStr == null || testCaseIdsStr.isEmpty()) {
            throw new IllegalArgumentException("testCaseIds is required and cannot be empty");
        }

        List<UUID> testCaseIds = testCaseIdsStr.stream()
                .map(UUID::fromString)
                .toList();

        UUID projectId = projectIdStr != null ? UUID.fromString(projectIdStr) : null;
        double threshold = similarityThreshold != null ? similarityThreshold : 0.7;
        boolean actions = includeActions != null ? includeActions : true;

        log.info("TmsDuplicateScanAgent: режим SCAN для {} тест-кейсов (threshold={}, projectId={})",
                testCaseIds.size(), threshold, projectId);

        return DuplicateDetectionSkill.Context.fromIds(testCaseIds, threshold, actions);
    }

    /**
     * Создаёт контекст для применения действия.
     */
    private Object createActionContext(AgentContext context) {
        String primaryIdStr = (String) context.payload().get(PRIMARY_TEST_CASE_ID_KEY);
        String duplicateIdStr = (String) context.payload().get(DUPLICATE_TEST_CASE_ID_KEY);
        String projectIdStr = (String) context.payload().get(PROJECT_ID_KEY);
        String actionStr = (String) context.payload().get(ACTION_KEY);
        String reason = (String) context.payload().get(REASON_KEY);

        // Валидация
        if (primaryIdStr == null) {
            throw new IllegalArgumentException("primaryTestCaseId is required");
        }
        if (duplicateIdStr == null) {
            throw new IllegalArgumentException("duplicateTestCaseId is required");
        }
        if (actionStr == null) {
            throw new IllegalArgumentException("action is required");
        }

        UUID primaryId = UUID.fromString(primaryIdStr);
        UUID duplicateId = UUID.fromString(duplicateIdStr);
        UUID projectId = projectIdStr != null ? UUID.fromString(projectIdStr) : null;
        ActionType action = ActionType.valueOf(actionStr);

        log.info("TmsDuplicateScanAgent: режим APPLY_ACTION {} для пары {} <-> {}",
                action, primaryId, duplicateId);

        return DuplicateActionSkill.Context.of(primaryId, duplicateId, projectId, action, reason);
    }

    /**
     * Выполняет сканирование с сохранением сессии.
     */
    public Mono<DuplicateScanDtos.DuplicateScanResult> scanWithSession(
            List<UUID> testCaseIds,
            UUID projectId,
            double similarityThreshold,
            boolean includeActions,
            boolean autoApply) {

        long startTime = System.currentTimeMillis();

        // Создаём сессию
        return persistenceService.createSession(projectId, similarityThreshold, includeActions, autoApply)
                .flatMap(session -> {
                    UUID sessionId = session.getId();

                    // Запускаем сессию
                    return persistenceService.startSession(sessionId)
                            .then(Mono.defer(() -> {
                                // Создаём контекст для skill
                                DuplicateDetectionSkill.Context skillContext =
                                        DuplicateDetectionSkill.Context.withSession(
                                                testCaseIds, projectId, similarityThreshold,
                                                includeActions, sessionId);

                                // Получаем skill из реестра
                                @SuppressWarnings("unchecked")
                                AgentSkill<DuplicateDetectionSkill.Context> skill =
                                        (AgentSkill<DuplicateDetectionSkill.Context>)
                                                skillRegistry.getSkill(DuplicateDetectionSkill.NAME);

                                if (skill == null) {
                                    return Mono.error(new IllegalStateException("DuplicateDetectionSkill not found"));
                                }

                                // Выполняем сканирование
                                return skill.execute(skillContext, Map.of())
                                        .flatMap(result -> {
                                            if (!result.isSuccess()) {
                                                return persistenceService.failSession(sessionId, result.getErrorMessage())
                                                        .then(Mono.just(buildScanResult(result, startTime)));
                                            }

                                            @SuppressWarnings("unchecked")
                                            List<DuplicatePair> pairs = (List<DuplicatePair>) result.getData().get("duplicatePairs");

                                            // Сохраняем результаты
                                            return persistenceService.saveAllPairs(pairs, projectId, sessionId)
                                                    .collectList()
                                                    .flatMap(savedPairs -> {
                                                        // Завершаем сессию
                                                        int totalScanned = (Integer) result.getData().get("totalScanned");
                                                        return persistenceService.completeSession(
                                                                sessionId,
                                                                totalScanned,
                                                                pairs.size()
                                                        ).then(Mono.just(buildScanResult(result, startTime)));
                                                    });
                                        });
                            }))
                            .onErrorResume(e -> {
                                log.error("Ошибка сканирования: {}", e.getMessage());
                                return persistenceService.failSession(sessionId, e.getMessage())
                                        .then(Mono.just(new DuplicateScanDtos.DuplicateScanResult(
                                                sessionId,
                                                testCaseIds.size(),
                                                0,
                                                List.of(),
                                                Map.of(),
                                                "Ошибка: " + e.getMessage(),
                                                System.currentTimeMillis() - startTime
                                        )));
                            });
                });
    }

    /**
     * Формирует результат сканирования.
     */
    @SuppressWarnings("unchecked")
    private DuplicateScanDtos.DuplicateScanResult buildScanResult(
            AgentSkillResult result,
            long startTime) {
        Map<String, Object> data = result.getData();
        return new DuplicateScanDtos.DuplicateScanResult(
                data.get("sessionId") != null ? (UUID) data.get("sessionId") : null,
                (Integer) data.getOrDefault("totalScanned", 0),
                (Integer) data.getOrDefault("duplicateCount", 0),
                (List<DuplicatePair>) data.getOrDefault("duplicatePairs", List.of()),
                (Map<String, Long>) data.getOrDefault("byCategory", Map.of()),
                (String) data.getOrDefault("summary", ""),
                System.currentTimeMillis() - startTime
        );
    }
}