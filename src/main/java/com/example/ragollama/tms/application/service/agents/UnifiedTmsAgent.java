package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.core.AgentConfiguration;
import com.example.ragollama.tms.application.service.agents.core.AgentDomain;
import com.example.ragollama.tms.application.service.agents.core.AgentMode;
import com.example.ragollama.tms.application.service.agents.execution.ExecutionMode;
import com.example.ragollama.tms.application.service.agents.execution.ExecutionStrategy;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentContext;
import com.example.ragollama.tms.application.service.agents.support.prompt.PromptEnrichmentService;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * L3-L4 Единый универсальный агент для всех TMS операций.
 * <p>
 * Ключевые особенности:
 * - Единая точка входа для всех операций с тест-кейсами
 * - Динамическая конфигурация через AgentConfiguration POJO
 * - Адаптивное обогащение промптов на основе контекста
 * - Автоматический выбор и выполнение skills через стратегии
 * - Поддержка режимов: SINGLE, COMBINED, AUTO, SEQUENTIAL, ADAPTIVE
 * <p>
 * Пример использования с конфигурацией:
 * <pre>
 * public class CustomAgent extends UnifiedTmsAgent {
 *     public CustomAgent(...) {
 *         super(..., AgentConfiguration.builder()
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

    @Autowired
    protected PromptEnrichmentService promptEnrichmentService;

    protected final AgentConfiguration configuration;
    protected final AgentDomain domain;

    // Флаги обогащения (для обратной совместимости)
    protected boolean adaptiveEnrichment = true;
    protected boolean ragEnabled = true;
    protected boolean historyEnabled = false;
    protected boolean examplesEnabled = true;
    protected boolean domainKnowledgeEnabled = true;
    protected int maxParallelSkills = 5;

    // Стратегии выполнения
    protected final Map<ExecutionMode, ExecutionStrategy> strategies = new EnumMap<>(ExecutionMode.class);

    // Кэш для результатов обогащения
    private final Map<String, EnrichmentContext> enrichmentCache = new ConcurrentHashMap<>();

    /**
     * Конструктор с явной конфигурацией.
     */
    public UnifiedTmsAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry,
            AgentConfiguration configuration) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry);

        this.configuration = configuration != null
                ? configuration
                : AgentConfiguration.defaultForDomain(AgentDomain.UNIVERSAL);
        this.domain = this.configuration.getDomain();

        applyConfiguration();
    }

    /**
     * Применяет конфигурацию к полям класса.
     */
    private void applyConfiguration() {
        this.adaptiveEnrichment = configuration.isAdaptiveEnrichment();
        this.ragEnabled = configuration.isRagEnabled();
        this.historyEnabled = configuration.isHistoryEnabled();
        this.examplesEnabled = configuration.isExamplesEnabled();
        this.domainKnowledgeEnabled = configuration.isDomainKnowledgeEnabled();
        this.maxParallelSkills = configuration.getMaxParallelSkills();
    }

    /**
     * Устанавливает стратегии выполнения.
     */
    @Autowired(required = false)
    public void setStrategies(List<ExecutionStrategy> strategyList) {
        for (ExecutionStrategy strategy : strategyList) {
            strategies.put(strategy.getMode(), strategy);
        }
        log.debug("Registered {} execution strategies for agent {}", strategies.size(), getAgentName());
    }

    @Override
    public AgentMetadata getMetadata() {
        // Сначала проверяем аннотацию @AgentMetadata на классе
        AgentMetadata annotation = this.getClass().getAnnotation(AgentMetadata.class);
        if (annotation != null) {
            return annotation;
        }

        // Используем конфигурацию
        return new AgentMetadataWrapper(
                configuration.getName() != null ? configuration.getName() : generateName(),
                configuration.getDescription() != null ? configuration.getDescription() : "Unified TMS Agent",
                configuration.getLevel() != null ? configuration.getLevel() : AgentLevel.L3,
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
        public Class<? extends java.lang.annotation.Annotation> annotationType() {
            return AgentMetadata.class;
        }
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID testCaseId = extractTestCaseId(context);
        UUID projectId = extractProjectId(context);

        // Определяем режим работы
        ExecutionMode mode = determineMode(context).toExecutionMode();

        // Создаём контекст обогащения
        EnrichmentContext enrichmentContext = createEnrichmentContext(context);

        log.info("UnifiedTmsAgent [{}]: domain={}, mode={}, testCaseId={}, projectId={}",
                getAgentName(), domain, mode, testCaseId, projectId);

        // Адаптивное обогащение контекста
        if (adaptiveEnrichment) {
            enrichmentContext = adaptEnrichmentContext(enrichmentContext, context);
        }

        // Получаем стратегию выполнения
        ExecutionStrategy strategy = strategies.get(mode);
        if (strategy == null) {
            log.warn("No strategy found for mode {}, using ADAPTIVE", mode);
            strategy = strategies.get(ExecutionMode.ADAPTIVE);
        }

        if (strategy == null) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "No execution strategy available for mode: " + mode));
        }

        // Создаём конфигурацию выполнения
        ExecutionStrategy.ExecutionConfig execConfig = buildExecutionConfig(testCaseId, projectId);

        // Выполняем через стратегию
        return strategy.execute(context, execConfig, enrichmentContext);
    }

    // ==================== Configuration Building ====================

    /**
     * Строит конфигурацию выполнения.
     */
    protected ExecutionStrategy.ExecutionConfig buildExecutionConfig(UUID testCaseId, UUID projectId) {
        return ExecutionStrategy.ExecutionConfig.builder()
                .agentName(getAgentName())
                .testCaseId(testCaseId)
                .projectId(projectId)
                .availableSkills(getAvailableSkillsForDomain())
                .skillRegistry(Map.of("skills", skillRegistry))
                .toolRegistry(Map.of("tools", toolRegistry))
                .maxParallelSkills(maxParallelSkills)
                .agent(this)
                .build();
    }

    /**
     * Возвращает доступные skills для домена.
     */
    protected List<String> getAvailableSkillsForDomain() {
        List<String> configured = configuration.getAvailableSkills();
        log.info("getAvailableSkillsForDomain: configured skills={}, skillRegistry keys={}",
                configured, skillRegistry != null ? skillRegistry.keySet() : "null");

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
        boolean hasTools = hasRequiredTools(skillName);
        if (!hasSkill) {
            log.info("Skill '{}' not found in registry. Available skills: {}", skillName, skillRegistry.keySet());
        } else if (!hasTools) {
            Set<String> missing = getMissingTools(skillName);
            log.info("Skill '{}' missing required tools: {}", skillName, missing);
        }
        return hasSkill && hasTools;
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
            case INTEGRATION -> domains.addAll(Set.of("jira", "confluence", "integrations"));
            case QUALITY -> domains.addAll(Set.of("quality", "testing", "best-practices"));
            case ANALYTICS -> domains.addAll(Set.of("analytics", "metrics", "reports"));
            case CHAT -> domains.addAll(Set.of("general", "test-cases"));
            case UNIVERSAL -> domains.add("test-cases");
        }

        // Добавляем домены из контекста
        String query = context.getUserQuery();
        if (query != null) {
            String lower = query.toLowerCase();
            if (lower.contains("jira")) domains.add("jira");
            if (lower.contains("confluence")) domains.add("confluence");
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
        String modeStr = (String) context.getInput("mode");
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

    // ==================== Getters ====================

    public AgentConfiguration getConfiguration() {
        return configuration;
    }

    public AgentDomain getDomain() {
        return domain;
    }

    // ==================== Setters for Configuration ====================

    public void setAdaptiveEnrichment(boolean enabled) {
        this.adaptiveEnrichment = enabled;
    }

    public void setRagEnabled(boolean enabled) {
        this.ragEnabled = enabled;
    }

    public void setHistoryEnabled(boolean enabled) {
        this.historyEnabled = enabled;
    }

    public void setExamplesEnabled(boolean enabled) {
        this.examplesEnabled = enabled;
    }

    public void setDomainKnowledgeEnabled(boolean enabled) {
        this.domainKnowledgeEnabled = enabled;
    }
}