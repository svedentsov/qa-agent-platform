package com.svedentsov.qa.tms.agent.support;

import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import lombok.extern.slf4j.Slf4j;

import java.util.HashMap;
import java.util.Map;

/**
 * Утилита для парсинга и нормализации данных требований.
 * <p>
 * Централизует логику преобразования строковых значений из LLM-ответов
 * в enum-значения сущности Requirement.
 * <p>
 * Аналогична TestCaseParsingUtil для тест-кейсов.
 */
@Slf4j
public final class RequirementParsingUtil {

    private RequirementParsingUtil() {
    }

    // ==================== Type Mapping ====================

    private static final Map<String, Requirement.RequirementType> TYPE_MAPPING = createTypeMapping();

    private static Map<String, Requirement.RequirementType> createTypeMapping() {
        Map<String, Requirement.RequirementType> map = new HashMap<>();
        // Английские значения
        map.put("FUNCTIONAL", Requirement.RequirementType.FUNCTIONAL);
        map.put("NON_FUNCTIONAL", Requirement.RequirementType.NON_FUNCTIONAL);
        map.put("NONFUNCTIONAL", Requirement.RequirementType.NON_FUNCTIONAL);
        map.put("BUSINESS_RULE", Requirement.RequirementType.BUSINESS_RULE);
        map.put("BUSINESSRULE", Requirement.RequirementType.BUSINESS_RULE);
        map.put("BUSINESS", Requirement.RequirementType.BUSINESS_RULE);
        map.put("CONSTRAINT", Requirement.RequirementType.CONSTRAINT);
        map.put("SECURITY", Requirement.RequirementType.SECURITY);
        map.put("PERFORMANCE", Requirement.RequirementType.PERFORMANCE);
        map.put("USABILITY", Requirement.RequirementType.USABILITY);
        map.put("AVAILABILITY", Requirement.RequirementType.AVAILABILITY);
        // Русские значения (ключевые слова)
        map.put("ФУНКЦИОНАЛЬНОЕ", Requirement.RequirementType.FUNCTIONAL);
        map.put("ФУНКЦИОНАЛЬНЫЙ", Requirement.RequirementType.FUNCTIONAL);
        map.put("ФУНКЦИОНАЛЬНАЯ", Requirement.RequirementType.FUNCTIONAL);
        map.put("НЕФУНКЦИОНАЛЬНОЕ", Requirement.RequirementType.NON_FUNCTIONAL);
        map.put("НЕФУНКЦИОНАЛЬНЫЙ", Requirement.RequirementType.NON_FUNCTIONAL);
        map.put("НЕФУНКЦИОНАЛЬНАЯ", Requirement.RequirementType.NON_FUNCTIONAL);
        map.put("БИЗНЕС", Requirement.RequirementType.BUSINESS_RULE);
        map.put("БИЗНЕС-ПРАВИЛО", Requirement.RequirementType.BUSINESS_RULE);
        map.put("ОГРАНИЧЕНИЕ", Requirement.RequirementType.CONSTRAINT);
        map.put("БЕЗОПАСНОСТЬ", Requirement.RequirementType.SECURITY);
        map.put("ПРОИЗВОДИТЕЛЬНОСТЬ", Requirement.RequirementType.PERFORMANCE);
        map.put("УДОБСТВО", Requirement.RequirementType.USABILITY);
        map.put("ДОСТУПНОСТЬ", Requirement.RequirementType.AVAILABILITY);
        return map;
    }

    // ==================== Priority Mapping ====================

    private static final Map<String, Requirement.RequirementPriority> PRIORITY_MAPPING = createPriorityMapping();

    private static Map<String, Requirement.RequirementPriority> createPriorityMapping() {
        Map<String, Requirement.RequirementPriority> map = new HashMap<>();
        // Английские значения
        map.put("CRITICAL", Requirement.RequirementPriority.CRITICAL);
        map.put("HIGH", Requirement.RequirementPriority.HIGH);
        map.put("MEDIUM", Requirement.RequirementPriority.MEDIUM);
        map.put("LOW", Requirement.RequirementPriority.LOW);
        map.put("OPTIONAL", Requirement.RequirementPriority.OPTIONAL);
        // Русские значения
        map.put("КРИТИЧЕСКИЙ", Requirement.RequirementPriority.CRITICAL);
        map.put("КРИТИЧЕСКАЯ", Requirement.RequirementPriority.CRITICAL);
        map.put("КРИТИЧНО", Requirement.RequirementPriority.CRITICAL);
        map.put("ВЫСОКИЙ", Requirement.RequirementPriority.HIGH);
        map.put("ВЫСОКАЯ", Requirement.RequirementPriority.HIGH);
        map.put("СРЕДНИЙ", Requirement.RequirementPriority.MEDIUM);
        map.put("СРЕДНЯЯ", Requirement.RequirementPriority.MEDIUM);
        map.put("НИЗКИЙ", Requirement.RequirementPriority.LOW);
        map.put("НИЗКАЯ", Requirement.RequirementPriority.LOW);
        map.put("ОПЦИОНАЛЬНЫЙ", Requirement.RequirementPriority.OPTIONAL);
        map.put("ОПЦИОНАЛЬНО", Requirement.RequirementPriority.OPTIONAL);
        map.put("ОПЦИОН", Requirement.RequirementPriority.OPTIONAL);
        return map;
    }

    // ==================== Status Mapping ====================

    private static final Map<String, Requirement.RequirementStatus> STATUS_MAPPING = createStatusMapping();

    private static Map<String, Requirement.RequirementStatus> createStatusMapping() {
        Map<String, Requirement.RequirementStatus> map = new HashMap<>();
        map.put("DRAFT", Requirement.RequirementStatus.DRAFT);
        map.put("ЧЕРНОВИК", Requirement.RequirementStatus.DRAFT);
        map.put("DETAILING", Requirement.RequirementStatus.DETAILING);
        map.put("ДЕТАЛИЗАЦИЯ", Requirement.RequirementStatus.DETAILING);
        map.put("EDITING", Requirement.RequirementStatus.EDITING);
        map.put("В_РАБОТЕ", Requirement.RequirementStatus.EDITING);
        map.put("PENDING_APPROVAL", Requirement.RequirementStatus.PENDING_APPROVAL);
        map.put("НА_РЕВЬЮ", Requirement.RequirementStatus.PENDING_APPROVAL);
        map.put("ACTIVE", Requirement.RequirementStatus.ACTIVE);
        map.put("АКТИВЕН", Requirement.RequirementStatus.ACTIVE);
        map.put("ARCHIVED", Requirement.RequirementStatus.ARCHIVED);
        map.put("АРХИВИРОВАН", Requirement.RequirementStatus.ARCHIVED);
        map.put("NEW", Requirement.RequirementStatus.DRAFT);
        map.put("НОВЫЙ", Requirement.RequirementStatus.DRAFT);
        map.put("НОВОЕ", Requirement.RequirementStatus.DRAFT);
        map.put("НОВАЯ", Requirement.RequirementStatus.DRAFT);
        map.put("APPROVED", Requirement.RequirementStatus.APPROVED);
        map.put("УТВЕРЖДЁН", Requirement.RequirementStatus.APPROVED);
        map.put("УТВЕРЖДЕНО", Requirement.RequirementStatus.APPROVED);
        map.put("УТВЕРЖДЕНА", Requirement.RequirementStatus.APPROVED);
        map.put("REJECTED", Requirement.RequirementStatus.DRAFT);
        map.put("ОТКЛОНЁН", Requirement.RequirementStatus.DRAFT);
        map.put("ОТКЛОНЕНО", Requirement.RequirementStatus.DRAFT);
        map.put("ОТКЛОНЕНА", Requirement.RequirementStatus.DRAFT);
        return map;
    }

    // ==================== Public Methods ====================

    /**
     * Парсит строковое значение типа требования в enum.
     *
     * @param value строковое значение (может быть null)
     * @return тип требования, по умолчанию FUNCTIONAL
     */
    public static Requirement.RequirementType parseType(String value) {
        if (value == null || value.isBlank()) {
            return Requirement.RequirementType.FUNCTIONAL;
        }

        String normalized = normalize(value);

        // Прямой поиск в маппинге
        Requirement.RequirementType result = TYPE_MAPPING.get(normalized);
        if (result != null) {
            return result;
        }

        // Частичное совпадение для составных значений
        for (Map.Entry<String, Requirement.RequirementType> entry : TYPE_MAPPING.entrySet()) {
            if (normalized.contains(entry.getKey()) || entry.getKey().contains(normalized)) {
                return entry.getValue();
            }
        }

        log.debug("Неизвестный тип требования: '{}', используется FUNCTIONAL", value);
        return Requirement.RequirementType.FUNCTIONAL;
    }

    /**
     * Парсит строковое значение приоритета в enum.
     *
     * @param value строковое значение (может быть null)
     * @return приоритет, по умолчанию MEDIUM
     */
    public static Requirement.RequirementPriority parsePriority(String value) {
        if (value == null || value.isBlank()) {
            return Requirement.RequirementPriority.MEDIUM;
        }

        String normalized = normalize(value);

        // Убираем кавычки
        normalized = normalized.replace("\"", "").replace("'", "");

        // Прямой поиск в маппинге
        Requirement.RequirementPriority result = PRIORITY_MAPPING.get(normalized);
        if (result != null) {
            return result;
        }

        // Частичное совпадение
        for (Map.Entry<String, Requirement.RequirementPriority> entry : PRIORITY_MAPPING.entrySet()) {
            if (normalized.contains(entry.getKey()) || entry.getKey().contains(normalized)) {
                return entry.getValue();
            }
        }

        log.debug("Неизвестный приоритет требования: '{}', используется MEDIUM", value);
        return Requirement.RequirementPriority.MEDIUM;
    }

    /**
     * Парсит строковое значение статуса в enum.
     *
     * @param value строковое значение (может быть null)
     * @return статус, по умолчанию DRAFT
     */
    public static Requirement.RequirementStatus parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return Requirement.RequirementStatus.DRAFT;
        }

        String normalized = normalize(value);

        Requirement.RequirementStatus result = STATUS_MAPPING.get(normalized);
        if (result != null) {
            return result;
        }

        for (Map.Entry<String, Requirement.RequirementStatus> entry : STATUS_MAPPING.entrySet()) {
            if (normalized.contains(entry.getKey())) {
                return entry.getValue();
            }
        }

        log.debug("Неизвестный статус требования: '{}', используется DRAFT", value);
        return Requirement.RequirementStatus.DRAFT;
    }

    /**
     * Парсит значение confidence (уверенности) из объекта.
     *
     * @param value объект (Number, String или null)
     * @return значение уверенности от 0.0 до 1.0, по умолчанию 0.7
     */
    public static float parseConfidence(Object value) {
        if (value == null) {
            return 0.7f;
        }

        if (value instanceof Number number) {
            float result = number.floatValue();
            return Math.max(0.0f, Math.min(1.0f, result));
        }

        try {
            float result = Float.parseFloat(value.toString());
            return Math.max(0.0f, Math.min(1.0f, result));
        } catch (NumberFormatException e) {
            log.debug("Не удалось распарсить confidence: {}", value);
            return 0.7f;
        }
    }

    /**
     * Извлекает строковое поле из Map с поддержкой нескольких ключей.
     *
     * @param data  карта с данными
     * @param keys  список возможных ключей (в порядке приоритета)
     * @return значение или null
     */
    public static String extractString(Map<String, Object> data, String... keys) {
        for (String key : keys) {
            Object value = data.get(key);
            if (value instanceof String str && !str.isBlank()) {
                return str.trim();
            }
        }
        return null;
    }

    // ==================== Private Methods ====================

    private static String normalize(String value) {
        return value.toUpperCase().trim().replace("-", "_").replace(" ", "_");
    }
}
