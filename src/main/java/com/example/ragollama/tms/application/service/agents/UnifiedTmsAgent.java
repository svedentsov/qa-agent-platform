package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.support.AgentResultBuilder;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentContext;
import com.example.ragollama.tms.application.service.agents.support.prompt.PromptEnrichmentService;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Mono;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * L3-L4 Единый универсальный агент для всех TMS операций.
 * <p>
 * Ключевые особенности:
 * - Единая точка входа для всех операций с тест-кейсами
 * - Динамическая конфигурация через @UnifiedAgentConfig
 * - Адаптивное обогащение промптов на основе контекста
 * - Автоматический выбор и выполнение skills
 * - Поддержка режимов: SINGLE, COMBINED, AUTO, SEQUENTIAL, ADAPTIVE
 * <p>
 * Пример использования:
 * <pre>
 * &#64;Component
 * &#64;UnifiedAgentConfig(
 *     domain = AgentDomain.SIMILARITY,
 *     skills = {"SimilarityDetectionSkill", "DeduplicationSkill"},
 *     adaptiveEnrichment = true
 * )
 * public class SimilarityUnifiedAgent extends UnifiedTmsAgent {
 * }
 * </pre>
 */
@Slf4j
public class UnifiedTmsAgent extends SkillBasedAgent {

    /**
     * Домены агентов - определяют набор skills по умолчанию и стратегии обогащения.
     */
    public enum AgentDomain {
        SIMILARITY("similarity-detection", "deduplication", "clustering", "recommendation"),
        ANALYSIS("priority-analysis", "review", "smart-tagging"),
        GENERATION("test-case-generation", "checklist-generation"),
        INTEGRATION("jira-integration", "confluence-integration"),
        QUALITY("quality-gate", "review", "test-statistics"),
        ANALYTICS("test-suite-analysis", "test-debt-analysis", "trend-analysis", "test-report"),
        CHAT("chat-intent", "chat-context", "chat-response"),
        UNIVERSAL; // Универсальный домен - skills определяются динамически

        private final String[] defaultSkills;

        AgentDomain(String... defaultSkills) {
            this.defaultSkills = defaultSkills;
        }

        public String[] getDefaultSkills() {
            return defaultSkills;
        }
    }

    /**
     * Аннотация для конфигурации единого агента.
     */
    @Target(ElementType.TYPE)
    @Retention(RetentionPolicy.RUNTIME)
    public @interface UnifiedAgentConfig {
        /**
         * Домен агента - определяет набор skills по умолчанию.
         */
        AgentDomain domain() default AgentDomain.UNIVERSAL;

        /**
         * Имя агента (если не указано, генерируется из имени класса).
         */
        String name() default "";

        /**
         * Описание агента.
         */
        String description() default "";

        /**
         * Уровень агента.
         */
        AgentLevel level() default AgentLevel.L3;

        /**
         * Категории агента.
         */
        String[] categories() default {};

        /**
         * Skills агента (переопределяют skills домена).
         */
        String[] skills() default {};

        /**
         * Режим по умолчанию.
         */
        Mode defaultMode() default Mode.ADAPTIVE;

        /**
         * Включить адаптивное обогащение промптов.
         */
        boolean adaptiveEnrichment() default true;

        /**
         * Включить RAG обогащение.
         */
        boolean ragEnabled() default true;

        /**
         * Включить обогащение историей.
         */
        boolean historyEnabled() default false;

        /**
         * Включить примеры (few-shot).
         */
        boolean examplesEnabled() default true;

        /**
         * Включить обогащение доменными знаниями.
         */
        boolean domainKnowledgeEnabled() default true;

        /**
         * Максимальное количество параллельных skills.
         */
        int maxParallelSkills() default 5;
    }

    /**
     * Режимы работы агента.
     */
    public enum Mode {
        SINGLE,      // Выполнение одного указанного skill
        COMBINED,    // Параллельное выполнение нескольких skills
        AUTO,        // Автоматический выбор skills на основе контекста
        SEQUENTIAL,  // Последовательное выполнение с передачей контекста
        ADAPTIVE     // Адаптивный режим - агент сам определяет стратегию
    }

    @Autowired
    protected PromptEnrichmentService promptEnrichmentService;

    protected final UnifiedAgentConfig config;
    protected final AgentDomain domain;

    // Флаги обогащения
    protected boolean adaptiveEnrichment = true;
    protected boolean ragEnabled = true;
    protected boolean historyEnabled = false;
    protected boolean examplesEnabled = true;
    protected boolean domainKnowledgeEnabled = true;
    protected int maxParallelSkills = 5;

    // Кэш для результатов обогащения
    private final Map<String, EnrichmentContext> enrichmentCache = new ConcurrentHashMap<>();

    /**
     * Конструктор с автоматическим извлечением конфигурации из аннотации.
     */
    public UnifiedTmsAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry);

        // Извлекаем конфигурацию из аннотации
        this.config = this.getClass().getAnnotation(UnifiedAgentConfig.class);

        if (this.config != null) {
            this.domain = config.domain();
            this.adaptiveEnrichment = config.adaptiveEnrichment();
            this.ragEnabled = config.ragEnabled();
            this.historyEnabled = config.historyEnabled();
            this.examplesEnabled = config.examplesEnabled();
            this.domainKnowledgeEnabled = config.domainKnowledgeEnabled();
            this.maxParallelSkills = config.maxParallelSkills();
        } else {
            this.domain = AgentDomain.UNIVERSAL;
        }
    }

    @Override
    public AgentMetadata getMetadata() {
        // Сначала проверяем аннотацию @AgentMetadata на классе
        AgentMetadata annotation = this.getClass().getAnnotation(AgentMetadata.class);
        if (annotation != null) {
            return annotation;
        }

        // Затем проверяем конфигурацию
        if (config != null) {
            String name = config.name().isBlank() ? generateName() : config.name();
            return new AgentMetadataWrapper(
                    name,
                    config.description(),
                    config.level(),
                    config.categories()
            );
        }

        // Возвращаем дефолтную
        return new AgentMetadataWrapper(generateName(), "Unified TMS Agent", AgentLevel.L3, new String[]{"TESTING"});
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
        Mode mode = determineMode(context);

        // Создаём контекст обогащения
        EnrichmentContext enrichmentContext = createEnrichmentContext(context);

        log.info("UnifiedTmsAgent [{}]: domain={}, mode={}, testCaseId={}, projectId={}",
                getAgentName(), domain, mode, testCaseId, projectId);

        // Адаптивное обогащение контекста
        if (adaptiveEnrichment) {
            enrichmentContext = adaptEnrichmentContext(enrichmentContext, context);
        }

        return switch (mode) {
            case SINGLE -> executeSingleMode(context, testCaseId, projectId, enrichmentContext);
            case COMBINED -> executeCombinedMode(context, testCaseId, projectId, enrichmentContext);
            case AUTO -> executeAutoMode(context, testCaseId, projectId, enrichmentContext);
            case SEQUENTIAL -> executeSequentialMode(context, testCaseId, projectId, enrichmentContext);
            case ADAPTIVE -> executeAdaptiveMode(context, testCaseId, projectId, enrichmentContext);
        };
    }

    // ==================== Mode Execution ====================

    private Mono<AgentResult> executeSingleMode(
            AgentContext context,
            UUID testCaseId,
            UUID projectId,
            EnrichmentContext enrichmentContext) {

        String skillName = resolveSkillName(context);

        if (skillName == null) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "skillName or analysisType is required for SINGLE mode"));
        }

        final String finalSkillName = skillName;
        return executeSkillWithEnrichment(finalSkillName, context, testCaseId, projectId, enrichmentContext)
                .map(result -> buildResult(testCaseId, projectId, Map.of(finalSkillName, result), Mode.SINGLE))
                .onErrorResume(e -> handleSkillError(finalSkillName, e));
    }

    @SuppressWarnings("unchecked")
    private Mono<AgentResult> executeCombinedMode(
            AgentContext context,
            UUID testCaseId,
            UUID projectId,
            EnrichmentContext enrichmentContext) {

        List<String> skillNames = resolveSkillNames(context);

        if (skillNames.isEmpty()) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "skillNames or analysisTypes is required for COMBINED mode"));
        }

        // Ограничиваем количество параллельных skills
        List<String> limitedSkills = skillNames.stream()
                .limit(maxParallelSkills)
                .filter(this::isSkillAvailable)
                .collect(Collectors.toList());

        if (limitedSkills.isEmpty()) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "No available skills found. Requested: " + skillNames));
        }

        List<Mono<Map.Entry<String, Object>>> monos = limitedSkills.stream()
                .map(skillName -> executeSkillWithEnrichment(skillName, context, testCaseId, projectId, enrichmentContext)
                        .map(result -> Map.<String, Object>entry(skillName, result))
                        .onErrorResume(e -> {
                            log.warn("Skill {} failed: {}", skillName, e.getMessage());
                            return Mono.just(Map.entry(skillName, (Object) Map.of("error", e.getMessage())));
                        }))
                .collect(Collectors.toList());

        return Mono.zip(monos, results -> {
                    Map<String, Object> combined = new LinkedHashMap<>();
                    for (Object result : results) {
                        Map.Entry<String, Object> entry = (Map.Entry<String, Object>) result;
                        combined.put(entry.getKey(), entry.getValue());
                    }
                    return combined;
                })
                .map(combined -> buildResult(testCaseId, projectId, combined, Mode.COMBINED));
    }

    private Mono<AgentResult> executeAutoMode(
            AgentContext context,
            UUID testCaseId,
            UUID projectId,
            EnrichmentContext enrichmentContext) {

        List<String> autoSkills = determineAutoSkills(context);

        if (autoSkills.isEmpty()) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "No skills could be automatically determined"));
        }

        log.debug("Auto-determined skills: {}", autoSkills);

        // Выполняем как COMBINED с автоматически определёнными skills
        Map<String, Object> modifiedPayload = new HashMap<>(context.payload());
        modifiedPayload.put("skillNames", autoSkills);
        AgentContext modifiedContext = AgentContext.builder()
                .payload(modifiedPayload)
                .build();
        return executeCombinedMode(modifiedContext, testCaseId, projectId, enrichmentContext);
    }

    @SuppressWarnings("unchecked")
    private Mono<AgentResult> executeSequentialMode(
            AgentContext context,
            UUID testCaseId,
            UUID projectId,
            EnrichmentContext enrichmentContext) {

        List<String> skillNames = resolveSkillNames(context);

        if (skillNames.isEmpty()) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "skillNames is required for SEQUENTIAL mode"));
        }

        Mono<Map<String, Object>> pipeline = Mono.just(new LinkedHashMap<String, Object>());

        for (String skillName : skillNames) {
            if (!isSkillAvailable(skillName)) {
                log.warn("Skill {} not available, skipping", skillName);
                continue;
            }

            final String finalSkillName = skillName;
            final EnrichmentContext currentContext = enrichmentContext;

            pipeline = pipeline.flatMap(accumulatedResults ->
                    executeSkillWithEnrichment(finalSkillName, context, testCaseId, projectId, currentContext)
                            .map(result -> {
                                accumulatedResults.put(finalSkillName, result);
                                return accumulatedResults;
                            })
                            .onErrorResume(e -> {
                                log.warn("Sequential skill {} failed: {}", finalSkillName, e.getMessage());
                                accumulatedResults.put(finalSkillName, Map.of("error", e.getMessage()));
                                return Mono.just(accumulatedResults);
                            })
            );
        }

        return pipeline.map(combined -> buildResult(testCaseId, projectId, combined, Mode.SEQUENTIAL));
    }

    /**
     * Адаптивный режим - агент сам определяет стратегию выполнения.
     */
    private Mono<AgentResult> executeAdaptiveMode(
            AgentContext context,
            UUID testCaseId,
            UUID projectId,
            EnrichmentContext enrichmentContext) {

        // Анализируем контекст и определяем стратегию
        AdaptiveStrategy strategy = determineAdaptiveStrategy(context, enrichmentContext);

        log.debug("Adaptive strategy: {}", strategy);

        return switch (strategy.type) {
            case SINGLE -> {
                Map<String, Object> modifiedPayload = new HashMap<>(context.payload());
                modifiedPayload.put("skillName", strategy.primarySkill);
                AgentContext singleContext = AgentContext.builder()
                        .payload(modifiedPayload)
                        .build();
                yield executeSingleMode(singleContext, testCaseId, projectId, enrichmentContext);
            }
            case COMBINED -> {
                Map<String, Object> modifiedPayload = new HashMap<>(context.payload());
                modifiedPayload.put("skillNames", strategy.skills);
                AgentContext combinedContext = AgentContext.builder()
                        .payload(modifiedPayload)
                        .build();
                yield executeCombinedMode(combinedContext, testCaseId, projectId, enrichmentContext);
            }
            case SEQUENTIAL -> {
                Map<String, Object> modifiedPayload = new HashMap<>(context.payload());
                modifiedPayload.put("skillNames", strategy.skills);
                AgentContext seqContext = AgentContext.builder()
                        .payload(modifiedPayload)
                        .build();
                yield executeSequentialMode(seqContext, testCaseId, projectId, enrichmentContext);
            }
            default -> executeAutoMode(context, testCaseId, projectId, enrichmentContext);
        };
    }

    // ==================== Adaptive Strategy ====================

    private record AdaptiveStrategy(Mode type, String primarySkill, List<String> skills, String reason) {
    }

    /**
     * Определяет адаптивную стратегию на основе анализа контекста.
     */
    private AdaptiveStrategy determineAdaptiveStrategy(AgentContext context, EnrichmentContext enrichmentContext) {
        String query = enrichmentContext.getUserQuery();
        if (query == null) {
            query = "";
        }
        String lowerQuery = query.toLowerCase();

        // Определяем на основе домена и запроса
        List<String> availableSkills = getAvailableSkillsForDomain();

        // Один конкретный skill
        if (lowerQuery.contains("похож") || lowerQuery.contains("similar")) {
            String skillName = findSkillByKeyword(availableSkills, "similarity");
            if (skillName != null) {
                return new AdaptiveStrategy(Mode.SINGLE, skillName,
                        List.of(skillName), "Query indicates similarity search");
            }
        }

        if (lowerQuery.contains("дубликат") || lowerQuery.contains("duplicate")) {
            String skillName = findSkillByKeyword(availableSkills, "dedup");
            if (skillName != null) {
                return new AdaptiveStrategy(Mode.SINGLE, skillName,
                        List.of(skillName), "Query indicates deduplication");
            }
        }

        if (lowerQuery.contains("кластер") || lowerQuery.contains("cluster")) {
            String skillName = findSkillByKeyword(availableSkills, "cluster");
            if (skillName != null) {
                return new AdaptiveStrategy(Mode.SINGLE, skillName,
                        List.of(skillName), "Query indicates clustering");
            }
        }

        if (lowerQuery.contains("генерир") || lowerQuery.contains("создай") || lowerQuery.contains("generate")) {
            String skillName = findSkillByKeyword(availableSkills, "generation");
            if (skillName != null) {
                return new AdaptiveStrategy(Mode.SINGLE, skillName,
                        List.of(skillName), "Query indicates generation");
            }
        }

        if (lowerQuery.contains("ревью") || lowerQuery.contains("review") || lowerQuery.contains("качеств")) {
            List<String> qualitySkills = availableSkills.stream()
                    .filter(s -> s.toLowerCase().contains("review") || s.toLowerCase().contains("quality") || s.toLowerCase().contains("gate"))
                    .collect(Collectors.toList());
            if (!qualitySkills.isEmpty()) {
                return new AdaptiveStrategy(Mode.COMBINED, qualitySkills.get(0),
                        qualitySkills, "Query indicates quality review");
            }
        }

        if (lowerQuery.contains("анализ") || lowerQuery.contains("analysis")) {
            List<String> analysisSkills = availableSkills.stream()
                    .filter(s -> s.toLowerCase().contains("analysis") || s.toLowerCase().contains("priority") || s.toLowerCase().contains("tagging"))
                    .collect(Collectors.toList());
            if (!analysisSkills.isEmpty()) {
                return new AdaptiveStrategy(Mode.COMBINED, analysisSkills.get(0),
                        analysisSkills, "Query indicates analysis");
            }
        }

        if (lowerQuery.contains("jira") || lowerQuery.contains("confluence")) {
            List<String> integrationSkills = availableSkills.stream()
                    .filter(s -> s.toLowerCase().contains("jira") || s.toLowerCase().contains("confluence"))
                    .collect(Collectors.toList());
            if (!integrationSkills.isEmpty()) {
                return new AdaptiveStrategy(Mode.SEQUENTIAL, integrationSkills.get(0),
                        integrationSkills, "Query indicates integration");
            }
        }

        // По умолчанию - AUTO режим
        return new AdaptiveStrategy(Mode.AUTO, null, availableSkills, "Default adaptive strategy");
    }

    private String findSkillByKeyword(List<String> skills, String keyword) {
        return skills.stream()
                .filter(s -> s.toLowerCase().contains(keyword))
                .findFirst()
                .orElse(null);
    }

    // ==================== Skill Resolution ====================

    private String resolveSkillName(AgentContext context) {
        String skillName = (String) context.getInput("skillName");
        if (skillName == null) {
            skillName = (String) context.getInput("analysisType");
        }
        if (skillName == null && config != null && config.skills().length > 0) {
            skillName = config.skills()[0];
        }
        if (skillName == null) {
            String[] domainSkills = domain.getDefaultSkills();
            if (domainSkills.length > 0) {
                skillName = domainSkills[0];
            }
        }
        return skillName;
    }

    @SuppressWarnings("unchecked")
    private List<String> resolveSkillNames(AgentContext context) {
        List<String> skillNames = (List<String>) context.getInput("skillNames");
        if (skillNames == null) {
            skillNames = (List<String>) context.getInput("analysisTypes");
        }
        if (skillNames == null || skillNames.isEmpty()) {
            if (config != null && config.skills().length > 0) {
                skillNames = Arrays.asList(config.skills());
            } else {
                skillNames = Arrays.asList(domain.getDefaultSkills());
            }
        }
        return skillNames;
    }

    private List<String> getAvailableSkillsForDomain() {
        List<String> skills = new ArrayList<>();

        if (config != null && config.skills().length > 0) {
            skills.addAll(Arrays.asList(config.skills()));
        } else {
            skills.addAll(Arrays.asList(domain.getDefaultSkills()));
        }

        return skills.stream()
                .filter(this::isSkillAvailable)
                .collect(Collectors.toList());
    }

    // ==================== Auto Skill Detection ====================

    protected List<String> determineAutoSkills(AgentContext context) {
        List<String> skills = new ArrayList<>();
        String query = getQueryFromContext(context);

        String[] configuredSkills = config != null ? config.skills() : domain.getDefaultSkills();

        for (String skillName : configuredSkills) {
            if (!isSkillAvailable(skillName)) {
                continue;
            }

            String lower = skillName.toLowerCase();

            // Приоритет - всегда выполняем если есть testCaseId
            if (lower.contains("priority") && context.getInput("testCaseId") != null) {
                skills.add(skillName);
                continue;
            }

            // Ревью - по флагу или ключевым словам
            if (lower.contains("review") || lower.contains("quality")) {
                Boolean review = (Boolean) context.getInput("review");
                if (Boolean.TRUE.equals(review) || query.contains("ревью") || query.contains("качеств")) {
                    skills.add(skillName);
                }
                continue;
            }

            // Тегирование - по флагу или если нет тегов
            if (lower.contains("tag")) {
                Boolean tagging = (Boolean) context.getInput("tagging");
                @SuppressWarnings("unchecked")
                List<String> existingTags = (List<String>) context.getInput("existingTags");
                if (Boolean.TRUE.equals(tagging) || (existingTags == null || existingTags.isEmpty())) {
                    skills.add(skillName);
                }
                continue;
            }

            // Схожесть/дедупликация - по ключевым словам
            if (lower.contains("similarity") || lower.contains("dedup")) {
                if (query.contains("похож") || query.contains("дубликат") || query.contains("similar")) {
                    skills.add(skillName);
                }
                continue;
            }

            // Кластеризация - по ключевым словам
            if (lower.contains("cluster")) {
                if (query.contains("кластер") || query.contains("групп") || query.contains("cluster")) {
                    skills.add(skillName);
                }
                continue;
            }

            // Генерация - по ключевым словам
            if (lower.contains("generation") || lower.contains("generator")) {
                if (query.contains("генерир") || query.contains("создай") || query.contains("generate")) {
                    skills.add(skillName);
                }
                continue;
            }

            // Интеграции - по ключевым словам
            if (lower.contains("jira") || lower.contains("confluence")) {
                if (query.contains("jira") || query.contains("confluence") ||
                        query.contains("синхрониз") || query.contains("экспорт")) {
                    skills.add(skillName);
                }
            }
        }

        // Если ничего не определили, берём первый доступный
        if (skills.isEmpty() && configuredSkills.length > 0) {
            for (String skillName : configuredSkills) {
                if (isSkillAvailable(skillName)) {
                    skills.add(skillName);
                    break;
                }
            }
        }

        return skills;
    }

    private String getQueryFromContext(AgentContext context) {
        Object query = context.getInput("query");
        if (query == null) {
            query = context.getInput("userQuery");
        }
        if (query == null) {
            query = context.getInput("question");
        }
        return query != null ? query.toString().toLowerCase() : "";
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
        if (query == null) return true; // По умолчанию включаем примеры

        String lower = query.toLowerCase();
        // Для простых запросов примеры не нужны
        return !lower.contains("быстро") && !lower.contains("кратко");
    }

    /**
     * Обновляет контекст обогащения на основе результата skill.
     */
    private EnrichmentContext updateEnrichmentFromResult(EnrichmentContext context, String skillName, Object result) {
        if (result instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> resultMap = (Map<String, Object>) result;

            // Добавляем метрики в metadata
            Map<String, Object> updatedMetadata = new HashMap<>(context.getMetadata() != null ? context.getMetadata() : Map.of());
            updatedMetadata.put("previousSkill", skillName);
            updatedMetadata.put("previousResult", resultMap);
            updatedMetadata.putAll(resultMap);

            return context.toBuilder()
                    .metadata(updatedMetadata)
                    .build();
        }
        return context;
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

    // ==================== Skill Execution with Enrichment ====================

    protected Mono<Object> executeSkillWithEnrichment(
            String skillName,
            AgentContext context,
            UUID testCaseId,
            UUID projectId,
            EnrichmentContext enrichmentContext) {

        if (!hasSkill(skillName)) {
            return Mono.just(Map.of("error", "Skill not found: " + skillName));
        }

        if (!hasRequiredTools(skillName)) {
            Set<String> missing = getMissingTools(skillName);
            return Mono.just(Map.of("error", "Missing required tools: " + missing));
        }

        Object skillContext = createSkillContext(skillName, context, testCaseId, projectId);

        if (promptEnrichmentService != null) {
            enrichmentContext = enrichContextWithSkill(enrichmentContext, skillName);
        }

        return executeSkill(skillName, skillContext);
    }

    protected Object createSkillContext(
            String skillName,
            AgentContext context,
            UUID testCaseId,
            UUID projectId) {

        Map<String, Object> skillContext = new HashMap<>();

        if (testCaseId != null) {
            skillContext.put("testCaseId", testCaseId);
        }
        if (projectId != null) {
            skillContext.put("projectId", projectId);
        }

        copyContextParameters(skillName, context, skillContext);

        return skillContext;
    }

    protected void copyContextParameters(String skillName, AgentContext context, Map<String, Object> skillContext) {
        String lowerName = skillName.toLowerCase();

        if (lowerName.contains("priority")) {
            copyIfPresent(context, skillContext, "projectContext");
        } else if (lowerName.contains("review") || lowerName.contains("quality")) {
            copyIfPresent(context, skillContext, "requirements");
            copyIfPresent(context, skillContext, "qualityCriteria");
        } else if (lowerName.contains("tag")) {
            copyIfPresent(context, skillContext, "testCaseTitle");
            copyIfPresent(context, skillContext, "testCaseDescription");
            copyIfPresent(context, skillContext, "testCaseSteps");
            copyIfPresent(context, skillContext, "existingTags");
        } else if (lowerName.contains("similarity") || lowerName.contains("dedup")) {
            copyIfPresent(context, skillContext, "minSimilarity");
            copyIfPresent(context, skillContext, "maxResults");
            copyIfPresent(context, skillContext, "useAiAnalysis");
        } else if (lowerName.contains("cluster")) {
            copyIfPresent(context, skillContext, "minClusterSize");
            copyIfPresent(context, skillContext, "maxClusterSize");
        } else if (lowerName.contains("generation") || lowerName.contains("generator")) {
            copyIfPresent(context, skillContext, "requirementsText");
            copyIfPresent(context, skillContext, "testTypes");
            copyIfPresent(context, skillContext, "count");
            copyIfPresent(context, skillContext, "additionalContext");
        } else if (lowerName.contains("jira")) {
            copyIfPresent(context, skillContext, "jiraKey");
            copyIfPresent(context, skillContext, "jiraConfig");
            copyIfPresent(context, skillContext, "operation");
        } else if (lowerName.contains("confluence")) {
            copyIfPresent(context, skillContext, "pageId");
            copyIfPresent(context, skillContext, "spaceKey");
            copyIfPresent(context, skillContext, "confluenceConfig");
        }

        if (context.payload() != null) {
            context.payload().forEach((key, value) -> {
                if (!skillContext.containsKey(key)) {
                    skillContext.put(key, value);
                }
            });
        }
    }

    private void copyIfPresent(AgentContext context, Map<String, Object> target, String key) {
        Object value = context.getInput(key);
        if (value != null) {
            target.put(key, value);
        }
    }

    protected EnrichmentContext enrichContextWithSkill(EnrichmentContext context, String skillName) {
        return context.toBuilder()
                .skillName(skillName)
                .build();
    }

    // ==================== Result Building ====================

    protected AgentResult buildResult(
            UUID testCaseId,
            UUID projectId,
            Map<String, Object> results,
            Mode mode) {

        Map<String, Object> summary = buildSummary(results);
        summary.put("mode", mode.name());
        summary.put("agentName", getAgentName());
        summary.put("domain", domain.name());

        AgentResultBuilder builder = resultBuilder(testCaseId)
                .projectId(projectId)
                .data("mode", mode.name())
                .data("domain", domain.name())
                .data("skills", results.keySet())
                .data("results", results)
                .data("summary", summary)
                .analyzedAt();

        addMetricsFromSummary(summary, builder);

        return builder.buildWithTiming();
    }

    @SuppressWarnings("unchecked")
    protected Map<String, Object> buildSummary(Map<String, Object> results) {
        Map<String, Object> summary = new LinkedHashMap<>();
        int successCount = 0;
        int errorCount = 0;

        for (Map.Entry<String, Object> entry : results.entrySet()) {
            Object result = entry.getValue();

            if (result instanceof Map) {
                Map<String, Object> resultMap = (Map<String, Object>) result;
                if (resultMap.containsKey("error")) {
                    errorCount++;
                } else {
                    successCount++;
                    extractKeyMetrics(entry.getKey(), resultMap, summary);
                }
            } else {
                successCount++;
                extractMetricsFromObject(entry.getKey(), result, summary);
            }
        }

        summary.put("successCount", successCount);
        summary.put("errorCount", errorCount);
        summary.put("totalSkills", results.size());

        return summary;
    }

    protected void extractKeyMetrics(String skillName, Map<String, Object> result, Map<String, Object> summary) {
        String lower = skillName.toLowerCase();

        if (lower.contains("priority")) {
            copyToSummary(result, summary, "suggestedPriority", "contentScore", "businessImpact");
        } else if (lower.contains("review") || lower.contains("quality")) {
            copyToSummary(result, summary, "qualityScore", "qualityCategory", "issues");
        } else if (lower.contains("tag")) {
            copyToSummary(result, summary, "suggestedTags", "newTags", "tagCategories");
        } else if (lower.contains("similarity")) {
            copyToSummary(result, summary, "similarCasesCount", "highSimilarityCount", "potentialDuplicates");
        } else if (lower.contains("dedup")) {
            copyToSummary(result, summary, "duplicateCount", "potentialCount", "needsAction");
        } else if (lower.contains("cluster")) {
            copyToSummary(result, summary, "clusterCount", "avgClusterSize", "outliersCount");
        } else if (lower.contains("generation")) {
            copyToSummary(result, summary, "totalCount", "positiveCount", "negativeCount", "edgeCaseCount");
        }
    }

    private void copyToSummary(Map<String, Object> source, Map<String, Object> target, String... keys) {
        for (String key : keys) {
            if (source.containsKey(key) && !target.containsKey(key)) {
                target.put(key, source.get(key));
            }
        }
    }

    protected void extractMetricsFromObject(String skillName, Object result, Map<String, Object> summary) {
        try {
            Class<?> clazz = result.getClass();

            for (java.lang.reflect.Method method : clazz.getMethods()) {
                String name = method.getName();
                if (method.getParameterCount() == 0 && !name.equals("getClass")) {
                    try {
                        Object value = method.invoke(result);
                        if (value != null && isSimpleType(value.getClass())) {
                            summary.putIfAbsent(name, value);
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception e) {
            log.debug("Could not extract metrics from object: {}", e.getMessage());
        }
    }

    private boolean isSimpleType(Class<?> clazz) {
        return clazz.isPrimitive() || clazz == String.class || Number.class.isAssignableFrom(clazz)
                || clazz == Boolean.class || clazz.isEnum();
    }

    private void addMetricsFromSummary(Map<String, Object> summary, AgentResultBuilder builder) {
        for (Map.Entry<String, Object> entry : summary.entrySet()) {
            if (entry.getValue() instanceof Number) {
                builder.metric(entry.getKey(), entry.getValue());
            }
        }
    }

    // ==================== Helper Methods ====================

    protected Mode determineMode(AgentContext context) {
        String modeStr = (String) context.getInput("mode");
        if (modeStr != null) {
            try {
                return Mode.valueOf(modeStr.toUpperCase());
            } catch (IllegalArgumentException ignored) {
            }
        }

        @SuppressWarnings("unchecked")
        List<String> skillNames = (List<String>) context.getInput("skillNames");
        if (skillNames != null && skillNames.size() > 1) {
            return Mode.COMBINED;
        }

        return config != null ? config.defaultMode() : Mode.ADAPTIVE;
    }

    protected boolean isSkillAvailable(String skillName) {
        return hasSkill(skillName) && hasRequiredTools(skillName);
    }

    protected Mono<AgentResult> handleSkillError(String skillName, Throwable e) {
        log.error("Skill {} execution failed: {}", skillName, e.getMessage());
        return Mono.just(AgentResult.failure(getAgentName(),
                "Skill " + skillName + " failed: " + e.getMessage()));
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