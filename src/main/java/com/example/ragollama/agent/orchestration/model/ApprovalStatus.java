package com.example.ragollama.agent.orchestration.model;

/**
 * Статус запроса на утверждение.
 */
public enum ApprovalStatus {
    
    /**
     * Ожидает решения.
     */
    PENDING,
    
    /**
     * Утверждено.
     */
    APPROVED,
    
    /**
     * Отклонено.
     */
    REJECTED,
    
    /**
     * Истекло время ожидания.
     */
    EXPIRED,
    
    /**
     * Отменено.
     */
    CANCELLED
}