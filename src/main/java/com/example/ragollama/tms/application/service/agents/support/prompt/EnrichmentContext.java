package com.example.ragollama.tms.application.service.agents.support.prompt;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Контекст для обогащения промпта.
 * <p>
 * Содержит всю необходимую информацию, которую могут использовать
 * обогатители (PromptEnricher) для модификации промпта.
 * <p>
 * Поддерживает:
 * - RAG поиск с фильтрацией по доменам и источникам
 * - Историю сообщений сессии
 * - Примеры для few-shot learning
 * - Метаданные проекта и агента
 */
@Data
@Builder(toBuilder = true)
public class EnrichmentContext {
    
    /**
     * Имя агента, выполняющего запрос
     */
    private String agentName;
    
    /**
     * Имя выполняемого скилла
     */
    private String skillName;
    
    /**
     * Текущий запрос пользователя
     */
    private String userQuery;
    
    /**
     * Идентификатор проекта
     */
    private String projectId;
    
    /**
     * Имя проекта
     */
    private String projectName;
    
    /**
     * Версия проекта
     */
    private String projectVersion;
    
    /**
     * Домен(ы) знаний для RAG
     */
    private Set<String> knowledgeDomains;
    
    /**
     * ID чата/сессии для истории
     */
    private String sessionId;
    
    /**
     * ID предыдущих сообщений для контекста
     */
    private List<String> messageIds;
    
    /**
     * Дополнительные метаданные
     */
    private Map<String, Object> metadata;
    
    /**
     * Тип операции (GENERATION, ANALYSIS, REVIEW, etc.)
     */
    private OperationType operationType;
    
    /**
     * Требуется ли RAG поиск
     */
    @Builder.Default
    private boolean ragEnabled = true;
    
    /**
     * Требуется ли история
     */
    @Builder.Default
    private boolean historyEnabled = true;
    
    /**
     * Требуются ли примеры
     */
    @Builder.Default
    private boolean examplesEnabled = true;
    
    /**
     * Количество результатов RAG поиска (topK)
     */
    @Builder.Default
    private int ragTopK = 5;
    
    /**
     * Фильтр по источнику для RAG
     */
    private String sourceFilter;
    
    /**
     * Порог схожести для RAG поиска
     */
    @Builder.Default
    private double similarityThreshold = 0.7;
    
    /**
     * Максимальная длина контекста из RAG
     */
    @Builder.Default
    private int maxContextLength = 4000;
    
    /**
     * Типы операций
     */
    public enum OperationType {
        GENERATION,
        ANALYSIS,
        REVIEW,
        OPTIMIZATION,
        RECOMMENDATION,
        CLASSIFICATION,
        TRANSFORMATION,
        QUESTION_ANSWERING
    }
}
