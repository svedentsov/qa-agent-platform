package com.example.ragollama.agent.orchestration.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Запрос на утверждение действия.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApprovalRequest {
    
    /**
     * ID запроса на утверждение.
     */
    private String approvalId;
    
    /**
     * Действие, требующее утверждения.
     */
    private String actionToApprove;
    
    /**
     * Назначенный утверждающий.
     */
    private String approver;
    
    /**
     * Контекст действия.
     */
    private String context;
    
    /**
     * Таймаут в минутах.
     */
    @Builder.Default
    private Integer timeoutMinutes = 60;
}