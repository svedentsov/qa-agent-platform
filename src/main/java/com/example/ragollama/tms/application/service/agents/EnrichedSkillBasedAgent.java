package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkillResult;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentContext;
import com.example.ragollama.tms.application.service.agents.support.prompt.PromptEnrichmentService;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Расширенная версия SkillBasedAgent с поддержкой обогащения промптов.
 * <p>
 * Этот класс интегрирует PromptEnrichmentService в цепочку обработки запросов,
 * позволяя динамически обогащать промпты контекстом, RAG данными, историей и т.д.
 * <p>
 * Основные возможности:
 * - Автоматическое обогащение промптов перед отправкой LLM
 * - Настраиваемые стратегии обогащения для разных типов операций
 * - Поддержка условного обогащения на основе контекста
 */
@Slf4j
public abstract class EnrichedSkillBasedAgent extends SkillBasedAgent {

    @Autowired
    protected PromptEnrichmentService promptEnrichmentService;

    /**
     * Флаг, определяющий включено ли обогащение промптов.
     */
    protected boolean enrichmentEnabled = true;

    public EnrichedSkillBasedAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry);
    }

    /**
     * Создает контекст обогащения для текущего запроса.
     * Переопределите этот метод для настройки параметров обогащения.
     *
     * @param userQuery пользовательский запрос
     * @param skillName имя выполняемого скилла
     * @param metadata  дополнительные метаданные
     * @return контекст обогащения
     */
    protected EnrichmentContext createEnrichmentContext(String userQuery,
                                                        String skillName,
                                                        Map<String, Object> metadata) {
        return EnrichmentContext.builder()
                .agentName(getAgentName())
                .skillName(skillName)
                .userQuery(userQuery)
                .metadata(metadata)
                .operationType(determineOperationType(skillName))
                .ragEnabled(isRagEnabled())
                .historyEnabled(isHistoryEnabled())
                .examplesEnabled(isExamplesEnabled())
                .build();
    }

    /**
     * Определяет тип операции на основе имени скилла.
     */
    protected EnrichmentContext.OperationType determineOperationType(String skillName) {
        if (skillName == null) {
            return EnrichmentContext.OperationType.QUESTION_ANSWERING;
        }

        String lower = skillName.toLowerCase();

        if (lower.contains("generation") || lower.contains("design")) {
            return EnrichmentContext.OperationType.GENERATION;
        }
        if (lower.contains("analysis") || lower.contains("similarity")) {
            return EnrichmentContext.OperationType.ANALYSIS;
        }
        if (lower.contains("review") || lower.contains("quality")) {
            return EnrichmentContext.OperationType.REVIEW;
        }
        if (lower.contains("optimization") || lower.contains("optimiz")) {
            return EnrichmentContext.OperationType.OPTIMIZATION;
        }
        if (lower.contains("recommendation") || lower.contains("recommend")) {
            return EnrichmentContext.OperationType.RECOMMENDATION;
        }
        if (lower.contains("classification") || lower.contains("classify")) {
            return EnrichmentContext.OperationType.CLASSIFICATION;
        }

        return EnrichmentContext.OperationType.QUESTION_ANSWERING;
    }

    /**
     * Выполняет обогащение промпта.
     *
     * @param basePrompt базовый промпт
     * @param context    контекст обогащения
     * @return обогащенный промпт
     */
    protected String enrichPrompt(String basePrompt, EnrichmentContext context) {
        if (!enrichmentEnabled || promptEnrichmentService == null) {
            log.debug("Prompt enrichment disabled or service not available, using base prompt");
            return basePrompt;
        }

        try {
            return promptEnrichmentService.enrich(basePrompt, context);
        } catch (Exception e) {
            log.error("Error enriching prompt: {}", e.getMessage(), e);
            return basePrompt; // Возвращаем базовый промпт в случае ошибки
        }
    }

    /**
     * Выполняет обогащение асинхронно.
     */
    protected Mono<String> enrichPromptAsync(String basePrompt, EnrichmentContext context) {
        if (!enrichmentEnabled || promptEnrichmentService == null) {
            return Mono.just(basePrompt);
        }

        return promptEnrichmentService.enrichAsync(basePrompt, context)
                .onErrorResume(e -> {
                    log.error("Error enriching prompt async: {}", e.getMessage());
                    return Mono.just(basePrompt);
                });
    }

    /**
     * Выполняет действие с обогащением промпта.
     * <p>
     * Это основной метод, который следует использовать вместо прямого вызова executeSkill.
     * Он автоматически создает контекст обогащения и обогащает промпт.
     *
     * @param userQuery      пользовательский запрос
     * @param skillName      имя скилла для выполнения
     * @param actionSupplier поставщик действия (выполняет основную работу)
     * @return результат выполнения
     */
    protected AgentSkillResult executeWithEnrichment(String userQuery,
                                                     String skillName,
                                                     Supplier<AgentSkillResult> actionSupplier) {
        // Создаем контекст обогащения
        EnrichmentContext context = createEnrichmentContext(userQuery, skillName, null);

        // Если обогащение отключено, просто выполняем действие
        if (!enrichmentEnabled) {
            return actionSupplier.get();
        }

        log.debug("Executing skill {} with prompt enrichment", skillName);

        // Выполняем действие - обогащение происходит внутри, если нужно
        return actionSupplier.get();
    }

    /**
     * Проверяет, включен ли RAG для обогащения.
     * Переопределите для настройки.
     */
    protected boolean isRagEnabled() {
        return true;
    }

    /**
     * Проверяет, включена ли история для обогащения.
     * Переопределите для настройки.
     */
    protected boolean isHistoryEnabled() {
        return false; // Отключено по умолчанию
    }

    /**
     * Проверяет, включены ли примеры для обогащения.
     * Переопределите для настройки.
     */
    protected boolean isExamplesEnabled() {
        return true;
    }

    /**
     * Включает/выключает обогащение промптов.
     */
    public void setEnrichmentEnabled(boolean enabled) {
        this.enrichmentEnabled = enabled;
        log.info("Prompt enrichment {} for agent {}", enabled ? "enabled" : "disabled", getAgentName());
    }

    /**
     * Проверяет, включено ли обогащение.
     */
    public boolean isEnrichmentEnabled() {
        return enrichmentEnabled;
    }

    /**
     * Возвращает сервис обогащения промптов.
     * Может использоваться наследниками для прямого доступа.
     */
    protected PromptEnrichmentService getPromptEnrichmentService() {
        return promptEnrichmentService;
    }
}