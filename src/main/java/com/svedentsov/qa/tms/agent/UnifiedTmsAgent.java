package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.core.AgentDomain;
import com.svedentsov.qa.tms.agent.core.AgentMode;
import com.svedentsov.qa.tms.agent.core.TmsAgentConfiguration;
import com.svedentsov.qa.tms.agent.execution.ExecutionMode;
import com.svedentsov.qa.tms.agent.execution.ExecutionStrategy;
import com.svedentsov.qa.tms.agent.execution.SkillExecutor;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.support.prompt.EnrichmentContext;
import com.svedentsov.qa.tms.agent.support.prompt.PromptEnrichmentService;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * L3-L4 Единый универсальный агент для всех TMS операций.
 * <p>
 * Ключевые особенности:
 * - Единая точка входа для всех операций с тест-кейсами
 * - Динамическая конфигурация через TmsAgentConfiguration POJO
 * - Адаптивное обогащение промптов на основе контекста
 * - Автоматический выбор и выполнение skills через стратегии
 * - Поддержка режимов: SINGLE, COMBINED, AUTO, SEQUENTIAL, ADAPTIVE
 * <p>
 * Пример использования с конфигурацией:
 * <pre>
 * public class CustomAgent extends UnifiedTmsAgent {
 *     public CustomAgent(...) {
 *         super(..., TmsAgentConfiguration.builder()
 *             .domain(AgentDomain.ANALYSIS)
 *             .name("custom-agent")
 *             .skills(List.of("CustomSkill"))
 *             .build());
 *     }
 * }
 * </pre>
 */
@Slf4j
public class UnifiedTmsAgent extends SkillBasedAgent {

    protected final PromptEnrichmentService promptEnrichmentService;
    protected final TmsAgentConfiguration configuration;
    protected final AgentDomain domain;

    // Флаги обогащения (для обратной совместимости)
    protected boolean adaptiveEnrichment = true;
    protected boolean ragEnabled = true;
    protected boolean historyEnabled = false;
    protected boolean examplesEnabled = true;
    protected boolean domainKnowledgeEnabled = true;
    protected int maxParallelSkills = 5;

    // Резолвер стратегий выполнения
    protected final StrategyResolver strategyResolver;

    /**
     * Конструктор с явной конфигурацией (без PromptEnrichmentService).
     * Для обратной совместимости.
     */
    public UnifiedTmsAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            TmsAgentConfiguration configuration,
            StrategyResolver strategyResolver) {
        this(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                configuration, null, strategyResolver);
    }

    /**
     * Полный конструктор с PromptEnrichmentService.
     * Рекомендуется использовать этот конструктор для полной инъекции зависимостей.
     */
    public UnifiedTmsAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            TmsAgentConfiguration configuration,
            PromptEnrichmentService promptEnrichmentService,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry);

        this.configuration = configuration != null
                ? configuration
                : TmsAgentConfiguration.defaultForDomain(AgentDomain.UNIVERSAL);
        this.domain = this.configuration.getDomain();
        this.promptEnrichmentService = promptEnrichmentService;
        this.strategyResolver = strategyResolver;

        applyConfiguration();
    }

    /**
     * Применяет конфигурацию к полям класса.
     */
    private void applyConfiguration() {
        TmsAgentConfiguration.EnrichmentConfig enrichmentConfig = configuration.getEnrichmentConfig();
        TmsAgentConfiguration.ExecutionConfig executionConfig = configuration.getExecutionConfig();

        if (enrichmentConfig != null) {
            this.adaptiveEnrichment = enrichmentConfig.isAdaptiveEnabled();
            this.ragEnabled = enrichmentConfig.isRagEnabled() && enrichmentConfig.isAdaptiveEnabled();
            this.historyEnabled = enrichmentConfig.isHistoryEnabled() && enrichmentConfig.isAdaptiveEnabled();
            this.examplesEnabled = enrichmentConfig.isExamplesEnabled();
            this.domainKnowledgeEnabled = enrichmentConfig.isDomainKnowledgeEnabled();
        }

        if (executionConfig != null) {
            this.maxParallelSkills = executionConfig.getMaxParallelSkills();
        }
    }

    @Override
    public AgentMetadata getMetadata() {
        // Сначала проверяем аннотации @AgentMetadata на классе
        AgentMetadata annotation = this.getClass().getAnnotation(AgentMetadata.class);
        if (annotation != null) {
            return annotation;
        }

        // Используем конфигурацию
        return new AgentMetadataWrapper(
                configuration.getName() != null ? configuration.getName() : generateName(),
                configuration.getDescription() != null ? configuration.getDescription() : "Unified TMS Agent",
                configuration.getLevel() != null ? configuration.getLevel() : AgentLevel.L3,
                configuration.getPromptTemplateName() != null ? configuration.getPromptTemplateName() : "",
                configuration.getCategories() != null
                        ? configuration.getCategories().toArray(new String[0])
                        : new String[]{"TESTING"}
        );
    }

    private String generateName() {
        String className = this.getClass().getSimpleName();
        String name = className.endsWith("Agent")
                ? className.substring(0, className.length() - 5)
                : className;
        return name.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase();
    }

    private record AgentMetadataWrapper(
            String name,
            String description,
            AgentLevel level,
            String promptTemplateName,
            String[] categories
    ) implements AgentMetadata {

        @Override
        public AgentCategory category() {
            return AgentCategory.ANALYTICS;
        }

        @Override
        public String[] tags() {
            return new String[0];
        }

        @Override
        public String promptTemplateName() {
            return promptTemplateName;
        }

        @Override
        public String version() {
            return "1.0.0";
        }

        @Override
        public String owner() {
            return "platform";
        }

        @Override
        public com.svedentsov.qa.agent.registry.model.AgentLifecycleStatus lifecycleStatus() {
            return com.svedentsov.qa.agent.registry.model.AgentLifecycleStatus.ACTIVE;
        }

        @Override
        public boolean requiresApproval() {
            return false;
        }

        @Override
        public String[] permissions() {
            return new String[0];
        }

        @Override
        public String[] tools() {
            return new String[0];
        }

        @Override
        public String[] readScopes() {
            return new String[0];
        }

        @Override
        public String[] writeScopes() {
            return new String[0];
        }

        @Override
        public String[] externalIntegrations() {
            return new String[0];
        }

        @Override
        public String riskLevel() {
            return "";
        }

        @Override
        public String contractId() {
            return "";
        }

        @Override
        public Class<? extends java.lang.annotation.Annotation> annotationType() {
            return AgentMetadata.class;
        }
    }

    @Override
    public boolean canHandle(AgentContext context) {
        if (super.canHandle(context)) {
            return true;
        }
        Map<String, Object> payload = context == null || context.payload() == null
                ? Map.of()
                : context.payload();
        if (isDryRun(payload)) {
            return true;
        }
        Object requestedAgent = payload.get("requestedAgent");
        Object explicitAgentCall = payload.get("explicitAgentCall");
        return (getAgentName().equals(String.valueOf(requestedAgent)) || Boolean.TRUE.equals(explicitAgentCall))
                && (hasText(payload.get("query"))
                || hasText(payload.get("task"))
                || hasText(payload.get("userQuery"))
                || hasText(payload.get("question")));
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        if (isDryRun(context.payload())) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("dryRun", true);
            details.put("domain", domain.name());
            details.put("mode", determineMode(context).name());
            details.put("query", getQueryFromContext(context));
            details.put("wouldResolveStrategy", true);
            details.put("wouldExecuteSkills", true);
            return Mono.just(new AgentResult(
                    getAgentName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: TMS agent strategy validated without executing skills.",
                    details
            ));
        }

        UUID testCaseId = extractTestCaseId(context);
        UUID projectId = extractProjectId(context);

        // Определяем режим работы
        ExecutionMode mode = determineMode(context).toExecutionMode();

        // Создаём контекст обогащения
        EnrichmentContext enrichmentContext = createEnrichmentContext(context);

        log.info("UnifiedTmsAgent [{}]: domain={}, mode={}, testCaseId={}, projectId={}", getAgentName(), domain, mode, testCaseId, projectId);

        // Адаптивное обогащение контекста
        if (adaptiveEnrichment) {
            enrichmentContext = adaptEnrichmentContext(enrichmentContext, context);
        }

        // Получаем стратегию выполнения через StrategyResolver
        AgentMode agentMode = AgentMode.fromExecutionMode(mode);
        ExecutionStrategy strategy = strategyResolver.resolve(agentMode);

        if (strategy == null) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "No execution strategy available for mode: " + mode));
        }

        // Создаём конфигурацию выполнения
        ExecutionStrategy.ExecutionConfig execConfig = buildExecutionConfig(testCaseId, projectId);

        // Выполняем через стратегию
        return strategy.execute(context, execConfig, enrichmentContext);
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private boolean hasText(Object value) {
        return value != null && !String.valueOf(value).isBlank();
    }

    // ==================== Configuration Building ====================

    /**
     * Строит конфигурацию выполнения.
     */
    protected ExecutionStrategy.ExecutionConfig buildExecutionConfig(UUID testCaseId, UUID projectId) {
        SkillExecutor executor = new SkillExecutor(skillRegistry, toolRegistry);

        return ExecutionStrategy.ExecutionConfig.builder()
                .agentName(getAgentName())
                .testCaseId(testCaseId)
                .projectId(projectId)
                .availableSkills(getAvailableSkillsForDomain())
                .maxParallelSkills(maxParallelSkills)
                .agent(this)
                .skillExecutor(executor)
                .build();
    }

    /**
     * Возвращает доступные skills для домена.
     */
    protected List<String> getAvailableSkillsForDomain() {
        List<String> configured = configuration.getAvailableSkills();
        log.info("getAvailableSkillsForDomain: configured skills={}, skillRegistry keys={}",
                configured, skillRegistry != null ? skillRegistry.getSkillNames() : "null");

        List<String> available = configured.stream()
                .filter(this::isSkillAvailable)
                .toList();

        log.info("getAvailableSkillsForDomain: available after filtering={}", available);
        return available;
    }

    /**
     * Проверяет доступность skill.
     */
    protected boolean isSkillAvailable(String skillName) {
        boolean hasSkill = hasSkill(skillName);
        boolean canExecute = canExecuteSkill(skillName);
        if (!hasSkill) {
            log.info("Skill '{}' not found in registry. Available skills: {}", skillName, skillRegistry.getSkillNames());
        } else if (!canExecute) {
            var missing = getMissingTools(skillName);
            log.info("Skill '{}' missing required tools: {}", skillName, missing);
        }
        return hasSkill && canExecute;
    }

    // ==================== Enrichment ====================

    protected EnrichmentContext createEnrichmentContext(AgentContext context) {
        return EnrichmentContext.builder()
                .agentName(getAgentName())
                .userQuery(getQueryFromContext(context))
                .projectId(extractProjectId(context) != null ? extractProjectId(context).toString() : null)
                .operationType(determineOperationType(context))
                .ragEnabled(ragEnabled)
                .historyEnabled(historyEnabled)
                .examplesEnabled(examplesEnabled)
                .metadata(context.payload())
                .build();
    }

    /**
     * Адаптивное обогащение контекста на основе анализа.
     */
    protected EnrichmentContext adaptEnrichmentContext(EnrichmentContext context, AgentContext agentContext) {
        EnrichmentContext.EnrichmentContextBuilder builder = context.toBuilder();

        // Определяем домены знаний для RAG
        Set<String> knowledgeDomains = determineKnowledgeDomains(context, agentContext);
        builder.knowledgeDomains(new HashSet<>(knowledgeDomains));

        // Определяем, нужна ли история
        if (shouldEnableHistory(context)) {
            builder.historyEnabled(true);
        }

        // Определяем, нужны ли примеры
        if (shouldEnableExamples(context)) {
            builder.examplesEnabled(true);
        }

        return builder.build();
    }

    /**
     * Определяет домены знаний для RAG на основе домена агента и запроса.
     */
    private Set<String> determineKnowledgeDomains(EnrichmentContext context, AgentContext agentContext) {
        Set<String> domains = new LinkedHashSet<>();

        // Добавляем домен на основе типа агента
        switch (domain) {
            case SIMILARITY -> domains.addAll(Set.of("test-cases", "similarity", "deduplication"));
            case ANALYSIS -> domains.addAll(Set.of("test-cases", "quality", "priority"));
            case GENERATION -> domains.addAll(Set.of("test-cases", "templates", "best-practices"));
            case INTEGRATION -> domains.addAll(Set.of("integrations"));
            case QUALITY -> domains.addAll(Set.of("quality", "testing", "best-practices"));
            case ANALYTICS -> domains.addAll(Set.of("analytics", "metrics", "reports"));
            case CHAT -> domains.addAll(Set.of("general", "test-cases"));
            case UNIVERSAL -> domains.add("test-cases");
        }

        // Добавляем домены из контекста
        String query = context.getUserQuery();
        if (query != null) {
            String lower = query.toLowerCase();
            if (lower.contains("api")) domains.add("api-testing");
            if (lower.contains("ui") || lower.contains("e2e")) domains.add("ui-testing");
        }

        return domains;
    }

    private boolean shouldEnableHistory(EnrichmentContext context) {
        String query = context.getUserQuery();
        if (query == null) return false;

        String lower = query.toLowerCase();
        return lower.contains("продолж") || lower.contains("ранее") ||
                lower.contains("previous") || lower.contains("continue") ||
                context.isHistoryEnabled();
    }

    private boolean shouldEnableExamples(EnrichmentContext context) {
        String query = context.getUserQuery();
        if (query == null) return true;

        String lower = query.toLowerCase();
        return !lower.contains("быстро") && !lower.contains("кратко");
    }

    protected EnrichmentContext.OperationType determineOperationType(AgentContext context) {
        String query = getQueryFromContext(context);

        if (query.contains("генерир") || query.contains("создай") || query.contains("generate")) {
            return EnrichmentContext.OperationType.GENERATION;
        }
        if (query.contains("анализ") || query.contains("analysis") || query.contains("провер")) {
            return EnrichmentContext.OperationType.ANALYSIS;
        }
        if (query.contains("ревью") || query.contains("review") || query.contains("качеств")) {
            return EnrichmentContext.OperationType.REVIEW;
        }
        if (query.contains("оптимиз") || query.contains("optimiz")) {
            return EnrichmentContext.OperationType.OPTIMIZATION;
        }
        if (query.contains("рекомендац") || query.contains("recommend")) {
            return EnrichmentContext.OperationType.RECOMMENDATION;
        }

        return EnrichmentContext.OperationType.QUESTION_ANSWERING;
    }

    // ==================== Helper Methods ====================

    protected AgentMode determineMode(AgentContext context) {
        String modeStr = firstModeValue(context, "executionMode", "agentMode", "tmsMode", "mode");
        if (modeStr != null) {
            try {
                return AgentMode.valueOf(modeStr.toUpperCase());
            } catch (IllegalArgumentException ignored) {
            }
        }

        @SuppressWarnings("unchecked")
        List<String> skillNames = (List<String>) context.getInput("skillNames");
        if (skillNames != null && skillNames.size() > 1) {
            return AgentMode.COMBINED;
        }

        return configuration.getDefaultMode() != null
                ? configuration.getDefaultMode()
                : AgentMode.ADAPTIVE;
    }

    private String firstModeValue(AgentContext context, String... keys) {
        if (context == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            Object value = context.getInput(key);
            if (value != null && !String.valueOf(value).isBlank()) {
                return String.valueOf(value).trim();
            }
        }
        return null;
    }

    protected String getQueryFromContext(AgentContext context) {
        Object query = context.getInput("query");
        if (query == null) {
            query = context.getInput("userQuery");
        }
        if (query == null) {
            query = context.getInput("question");
        }
        return query != null ? query.toString().toLowerCase() : "";
    }

    // ==================== Skill Context Creation ====================

    /**
     * Создаёт контекст для skill.
     * Переопределяется в подклассах для создания специфичного контекста.
     * Public для доступа из стратегий выполнения в другом пакете.
     */
    public Object createSkillContext(
            String skillName,
            AgentContext context,
            UUID testCaseId,
            UUID projectId) {
        // По умолчанию возвращаем Map с базовыми параметрами
        Map<String, Object> skillContext = new HashMap<>();
        if (testCaseId != null) {
            skillContext.put("testCaseId", testCaseId);
        }
        if (projectId != null) {
            skillContext.put("projectId", projectId);
        }
        // Копируем все параметры из контекста агента
        if (context.payload() != null) {
            context.payload().forEach((key, value) -> {
                if (!skillContext.containsKey(key)) {
                    skillContext.put(key, value);
                }
            });
        }
        // Важно: передаём testCaseIds из оригинального контекста для BATCH режима
        Object testCaseIds = context.getInput("testCaseIds");
        if (testCaseIds != null) {
            skillContext.putIfAbsent("testCaseIds", testCaseIds);
        }
        return skillContext;
    }

}
