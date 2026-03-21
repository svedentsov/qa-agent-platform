package com.example.ragollama.tms.agent.domain.model;

import lombok.Getter;
import org.springframework.lang.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Enum типов агентов TMS.
 * Заменяет магические строки при маршрутизации агентов.
 */
@Getter
public enum AgentType {

    // Analysis agents
    TEST_CASE_ANALYZER("test-case-analyzer", "Анализ тест-кейсов (приоритет, ревью, теги)",
            "L3", Set.of("testing", "analytics"),
            List.of("analyzer", "adversarial-tester")),

    // Generation agents
    TEST_GENERATOR("test-generator", "Генерация тест-кейсов из требований",
            "L3", Set.of("testing", "generation"),
            List.of("generator")),

    TEST_DRAFT("test-draft", "Генерация черновиков тест-кейсов",
            "L3", Set.of("testing", "generation"),
            List.of("draft")),

    TEST_DETAIL("test-detail", "Детализация тест-кейсов",
            "L3", Set.of("testing", "generation"),
            List.of("detail")),

    // Analytics agents
    PROJECT_ANALYTICS("project-analytics", "Аналитика проекта (покрытие, техдолг, кластеризация)",
            "L3", Set.of("testing", "analytics"),
            List.of("analytics", "coverage-analyzer", "clustering", "debt-analyzer")),

    // Quality agents
    QUALITY_GATE("quality-gate", "Оценка готовности к релизу",
            "L3", Set.of("testing", "quality"),
            List.of()),

    // Traceability agents
    TRACEABILITY("traceability", "Связывание тест-кейсов с требованиями",
            "L3", Set.of("testing", "traceability", "analytics"),
            List.of("traceability-analyzer", "coverage")),

    // Similarity agents
    SIMILARITY("similarity", "Поиск похожих и дубликатов",
            "L3", Set.of("testing", "analytics"),
            List.of("deduplication")),

    // Bulk operations
    BULK_OPERATIONS("bulk-operations", "Массовые операции над тест-кейсами",
            "L3", Set.of("testing", "bulk"),
            List.of("bulk")),

    // Integration agents
    INTEGRATION("integration", "Интеграция с Jira/Confluence",
            "L3", Set.of("integration", "jira", "confluence"),
            List.of("jira", "confluence"));

    private final String name;
    private final String description;
    private final String level;
    private final Set<String> tags;
    private final List<String> aliases;

    AgentType(String name, String description, String level, Set<String> tags, List<String> aliases) {
        this.name = name;
        this.description = description;
        this.level = level;
        this.tags = tags;
        this.aliases = aliases;
    }

    /**
     * Находит тип агента по имени или алиасу.
     *
     * @param nameOrAlias имя или алиас агента
     * @return AgentType или null, если не найден
     */
    @Nullable
    public static AgentType fromNameOrAlias(String nameOrAlias) {
        if (nameOrAlias == null || nameOrAlias.isBlank()) {
            return null;
        }

        String normalized = nameOrAlias.toLowerCase().trim();

        return Arrays.stream(values())
                .filter(type -> type.name.equals(normalized) || type.aliases.contains(normalized))
                .findFirst()
                .orElse(null);
    }

    /**
     * Проверяет, применим ли агент для указанного статуса тест-кейса.
     *
     * @param status статус тест-кейса
     * @return true, если агент применим
     */
    public boolean isApplicableForStatus(String status) {
        if (status == null) {
            return false;
        }

        return switch (status.toUpperCase()) {
            case "DRAFT" -> this == TEST_GENERATOR || this == TEST_CASE_ANALYZER || this == TRACEABILITY;
            case "IN_REVIEW" ->
                    this == TEST_CASE_ANALYZER || this == SIMILARITY || this == PROJECT_ANALYTICS || this == TRACEABILITY;
            case "APPROVED", "ACTIVE" ->
                    this == PROJECT_ANALYTICS || this == QUALITY_GATE || this == SIMILARITY || this == TRACEABILITY;
            default -> false;
        };
    }

    /**
     * Возвращает список агентов, доступных для указанного статуса.
     *
     * @param status статус тест-кейса
     * @return список применимых агентов
     */
    public static List<AgentType> getAgentsForStatus(String status) {
        if (status == null) {
            return List.of();
        }

        return Arrays.stream(values())
                .filter(type -> type.isApplicableForStatus(status))
                .toList();
    }

    /**
     * Преобразует в AgentInfo DTO.
     */
    public AgentInfo toAgentInfo() {
        return new AgentInfo(name, description, level, tags.stream().toList());
    }

    /**
     * DTO для информации об агенте.
     */
    public record AgentInfo(
            String name,
            String description,
            String level,
            List<String> tags
    ) {
    }
}