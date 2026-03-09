package com.example.ragollama.tms.application.service.agents.core;

import com.example.ragollama.agent.AgentLevel;
import lombok.Builder;
import lombok.Getter;

import java.util.Arrays;
import java.util.List;

/**
 * Конфигурация агента.
 * POJO для замены аннотации @UnifiedAgentConfig.
 * Упрощает тестирование и динамическую конфигурацию.
 */
@Getter
@Builder
public class AgentConfiguration {

    private final String name;
    private final String description;
    private final AgentDomain domain;
    private final AgentLevel level;
    private final List<String> categories;
    private final List<String> skills;

    @Builder.Default
    private final AgentMode defaultMode = AgentMode.ADAPTIVE;

    @Builder.Default
    private final boolean adaptiveEnrichment = true;

    @Builder.Default
    private final boolean ragEnabled = true;

    @Builder.Default
    private final boolean historyEnabled = false;

    @Builder.Default
    private final boolean examplesEnabled = true;

    @Builder.Default
    private final boolean domainKnowledgeEnabled = true;

    @Builder.Default
    private final int maxParallelSkills = 5;

    /**
     * Создаёт конфигурацию по умолчанию для домена.
     */
    public static AgentConfiguration defaultForDomain(AgentDomain domain) {
        return AgentConfiguration.builder()
                .domain(domain)
                .name(domain.name().toLowerCase())
                .description("Agent for " + domain.name() + " domain")
                .level(AgentLevel.L3)
                .skills(Arrays.asList(domain.getDefaultSkills()))
                .build();
    }

    /**
     * Создаёт конфигурацию с указанными skills.
     */
    public static AgentConfiguration withSkills(String name, String description, String... skills) {
        return AgentConfiguration.builder()
                .domain(AgentDomain.UNIVERSAL)
                .name(name)
                .description(description)
                .level(AgentLevel.L3)
                .skills(Arrays.asList(skills))
                .build();
    }

    /**
     * Проверяет, включено ли RAG-обогащение.
     */
    public boolean isRagEnabled() {
        return ragEnabled && adaptiveEnrichment;
    }

    /**
     * Проверяет, включена ли история.
     */
    public boolean isHistoryEnabled() {
        return historyEnabled && adaptiveEnrichment;
    }

    /**
     * Возвращает доступные skills для домена.
     */
    public List<String> getAvailableSkills() {
        if (skills != null && !skills.isEmpty()) {
            return skills;
        }
        return Arrays.asList(domain.getDefaultSkills());
    }
}
