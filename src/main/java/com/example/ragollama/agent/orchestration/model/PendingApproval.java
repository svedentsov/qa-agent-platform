package com.example.ragollama.agent.orchestration.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Сущность запроса на утверждение.
 * Используется для Human-in-the-Loop механизма при работе с агентами.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("pending_approvals")
public class PendingApproval {
    
    /**
     * Уникальный идентификатор запроса.
     */
    @Id
    private String id;
    
    /**
     * Действие, требующее утверждения.
     */
    @Column("action_to_approve")
    private String actionToApprove;
    
    /**
     * Назначенный утверждающий (опционально).
     */
    private String approver;
    
    /**
     * Контекст действия.
     */
    private String context;
    
    /**
     * Текущий статус.
     */
    private ApprovalStatus status;
    
    /**
     * Время создания.
     */
    private Instant createdAt;
    
    /**
     * Время истечения.
     */
    private Instant expiresAt;
    
    /**
     * Кто утвердил.
     */
    private String approvedBy;
    
    /**
     * Время утверждения.
     */
    private Instant approvedAt;
    
    /**
     * Кто отклонил.
     */
    private String rejectedBy;
    
    /**
     * Время отклонения.
     */
    private Instant rejectedAt;
    
    /**
     * Причина отклонения.
     */
    private String rejectionReason;
    
    /**
     * Комментарий при утверждении/отклонении.
     */
    private String comment;
    
    // ==================== Новые поля для тест-кейсов ====================
    
    /**
     * Связанный тест-кейс.
     */
    @Column("test_case_id")
    private UUID testCaseId;
    
    /**
     * Связанный черновик.
     */
    @Column("draft_id")
    private UUID draftId;
    
    /**
     * Связанный проект.
     */
    @Column("project_id")
    private UUID projectId;
    
    /**
     * Тип запроса на утверждение.
     */
    @Column("approval_type")
    private ApprovalType approvalType;
    
    /**
     * Тип запроса на утверждение.
     */
    public enum ApprovalType {
        GENERATION,   // Сгенерированный тест-кейс
        REVIEW,       // Результат AI-ревью
        EDIT,         // Редактирование
        DETAILING,    // Детализация черновика
        BULK_OPERATION // Массовая операция
    }
}
