package com.svedentsov.qa.tms.agent.core;

import com.svedentsov.qa.agent.AgentLevel;
import lombok.Builder;
import lombok.Getter;

import java.util.Arrays;
import java.util.List;

/**
 * Конфигурация TMS агента.
 * <p>
 * Выделена из UnifiedTmsAgent для улучшения тестируемости и разделения ответственности.
 * Содержит все настройки агента: домен, skills, режимы обогащения и выполнения.
 * <p>
 * Пример использования:
 * <pre>
 * TmsAgentConfiguration config = TmsAgentConfiguration.builder()
 *     .domain(AgentDomain.ANALYSIS)
 *     .name("test-case-analyzer")
 *     .skills(List.of("PriorityAnalysisSkill", "ReviewSkill"))
 *     .enrichmentConfig(TmsAgentConfiguration.EnrichmentConfig.builder()
 *         .ragEnabled(true)
 *         .historyEnabled(false)
 *         .build())
 *     .build();
 * </pre>
 */
@Getter
@Builder
public class TmsAgentConfiguration {

    private final String name;
    private final String description;
    private final String promptTemplateName;
    private final AgentDomain domain;
    private final AgentLevel level;
    private final List<String> categories;
    private final List<String> skills;

    @Builder.Default
    private final AgentMode defaultMode = AgentMode.ADAPTIVE;

    @Builder.Default
    private final EnrichmentConfig enrichmentConfig = EnrichmentConfig.defaultConfig();

    @Builder.Default
    private final ExecutionConfig executionConfig = ExecutionConfig.defaultConfig();

    /**
     * Создаёт конфигурацию по умолчанию для указанного домена.
     *
     * @param domain домен агента
     * @return конфигурация с настройками по умолчанию
     */
    public static TmsAgentConfiguration defaultForDomain(AgentDomain domain) {
        return TmsAgentConfiguration.builder()
                .domain(domain)
                .name(domain.name().toLowerCase())
                .description("Agent for " + domain.name() + " domain")
                .level(AgentLevel.L3)
                .skills(Arrays.asList(domain.getDefaultSkills()))
                .build();
    }

    /**
     * Создаёт конфигурацию с указанными skills.
     *
     * @param name        имя агента
     * @param description описание
     * @param skills      список skills
     * @return конфигурация
     */
    public static TmsAgentConfiguration withSkills(String name, String description, String... skills) {
        return TmsAgentConfiguration.builder()
                .domain(AgentDomain.UNIVERSAL)
                .name(name)
                .description(description)
                .level(AgentLevel.L3)
                .skills(Arrays.asList(skills))
                .build();
    }

    /**
     * Возвращает доступные skills для домена.
     *
     * @return список skills
     */
    public List<String> getAvailableSkills() {
        if (skills != null && !skills.isEmpty()) {
            return skills;
        }
        return Arrays.asList(domain.getDefaultSkills());
    }

    /**
     * Проверяет, включено ли RAG-обогащение.
     *
     * @return true если RAG включен
     */
    public boolean isRagEnabled() {
        return enrichmentConfig != null && enrichmentConfig.isRagEnabled() && enrichmentConfig.isAdaptiveEnabled();
    }

    /**
     * Проверяет, включена ли история.
     *
     * @return true если история включена
     */
    public boolean isHistoryEnabled() {
        return enrichmentConfig != null && enrichmentConfig.isHistoryEnabled() && enrichmentConfig.isAdaptiveEnabled();
    }

    /**
     * Конфигурация обогащения промптов.
     */
    @Getter
    @Builder
    public static class EnrichmentConfig {

        @Builder.Default
        private final boolean adaptiveEnabled = true;

        @Builder.Default
        private final boolean ragEnabled = true;

        @Builder.Default
        private final boolean historyEnabled = false;

        @Builder.Default
        private final boolean examplesEnabled = true;

        @Builder.Default
        private final boolean domainKnowledgeEnabled = true;

        /**
         * Создаёт конфигурацию обогащения по умолчанию.
         *
         * @return конфигурация с настройками по умолчанию
         */
        public static EnrichmentConfig defaultConfig() {
            return EnrichmentConfig.builder()
                    .adaptiveEnabled(true)
                    .ragEnabled(true)
                    .historyEnabled(false)
                    .examplesEnabled(true)
                    .domainKnowledgeEnabled(true)
                    .build();
        }

        /**
         * Создаёт конфигурацию с отключённым обогащением.
         *
         * @return конфигурация без обогащения
         */
        public static EnrichmentConfig disabled() {
            return EnrichmentConfig.builder()
                    .adaptiveEnabled(false)
                    .ragEnabled(false)
                    .historyEnabled(false)
                    .examplesEnabled(false)
                    .domainKnowledgeEnabled(false)
                    .build();
        }
    }

    /**
     * Конфигурация выполнения.
     */
    @Getter
    @Builder
    public static class ExecutionConfig {

        @Builder.Default
        private final int maxParallelSkills = 5;

        @Builder.Default
        private final boolean failFast = true;

        @Builder.Default
        private final long timeoutMs = 60000;

        /**
         * Создаёт конфигурацию выполнения по умолчанию.
         *
         * @return конфигурация с настройками по умолчанию
         */
        public static ExecutionConfig defaultConfig() {
            return ExecutionConfig.builder()
                    .maxParallelSkills(5)
                    .failFast(true)
                    .timeoutMs(60000)
                    .build();
        }

        /**
         * Создаёт конфигурацию для последовательного выполнения.
         *
         * @return конфигурация для последовательного выполнения
         */
        public static ExecutionConfig sequential() {
            return ExecutionConfig.builder()
                    .maxParallelSkills(1)
                    .failFast(true)
                    .timeoutMs(120000)
                    .build();
        }
    }
}
