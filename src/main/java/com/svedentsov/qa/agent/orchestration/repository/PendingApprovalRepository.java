package com.svedentsov.qa.agent.orchestration.repository;

import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval.ApprovalType;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/**
 * Репозиторий для работы с запросами на утверждение.
 */
@Repository
public interface PendingApprovalRepository extends R2dbcRepository<PendingApproval, String> {

    @Query("SELECT * FROM pending_approvals WHERE id = CAST(:id AS uuid)")
    Mono<PendingApproval> findByIdAsUuid(String id);

    @Query("""
            UPDATE pending_approvals
            SET status = :status,
                approved_by = :approvedBy,
                approved_at = :approvedAt,
                comment = :comment
            WHERE id = CAST(:id AS uuid)
            RETURNING *
            """)
    Mono<PendingApproval> approveByUuid(
            String id,
            String status,
            String approvedBy,
            Instant approvedAt,
            String comment
    );

    @Query("""
            UPDATE pending_approvals
            SET status = :status,
                rejected_by = :rejectedBy,
                rejected_at = :rejectedAt,
                rejection_reason = :rejectionReason
            WHERE id = CAST(:id AS uuid)
            RETURNING *
            """)
    Mono<PendingApproval> rejectByUuid(
            String id,
            String status,
            String rejectedBy,
            Instant rejectedAt,
            String rejectionReason
    );

    @Query("""
            UPDATE pending_approvals
            SET status = :status
            WHERE id = CAST(:id AS uuid)
            RETURNING *
            """)
    Mono<PendingApproval> updateStatusByUuid(String id, String status);

    /**
     * Находит все запросы по статусу.
     *
     * @param status статус запроса
     * @return поток запросов
     */
    Flux<PendingApproval> findByStatus(ApprovalStatus status);

    /**
     * Находит все запросы для конкретного утверждающего.
     *
     * @param approver утверждающий
     * @return поток запросов
     */
    Flux<PendingApproval> findByApprover(String approver);

    /**
     * Находит запросы по статусу и утверждающему.
     *
     * @param status   статус
     * @param approver утверждающий
     * @return поток запросов
     */
    Flux<PendingApproval> findByStatusAndApprover(ApprovalStatus status, String approver);

    /**
     * Находит все просроченные запросы.
     *
     * @param now текущее время
     * @return поток просроченных запросов
     */
    Flux<PendingApproval> findByStatusAndExpiresAtBefore(ApprovalStatus status, Instant now);

    /**
     * Подсчитывает количество запросов по статусу.
     *
     * @param status статус
     * @return количество запросов
     */
    Mono<Long> countByStatus(ApprovalStatus status);

    /**
     * Находит все ожидающие запросы без назначенного утверждающего.
     *
     * @param status статус
     * @return поток запросов
     */
    Flux<PendingApproval> findByStatusAndApproverIsNull(ApprovalStatus status);

    /**
     * Удаляет просроченные запросы.
     *
     * @param now текущее время
     * @return количество удалённых записей
     */
    Mono<Long> deleteByExpiresAtBefore(Instant now);

    // ==================== Новые методы для тест-кейсов ====================

    /**
     * Находит все запросы для конкретного тест-кейса.
     *
     * @param testCaseId ID тест-кейса
     * @return поток запросов
     */
    Flux<PendingApproval> findByTestCaseId(UUID testCaseId);

    /**
     * Находит все запросы для конкретного черновика.
     *
     * @param draftId ID черновика
     * @return поток запросов
     */
    Flux<PendingApproval> findByDraftId(UUID draftId);

    /**
     * Находит все запросы для конкретного проекта.
     *
     * @param projectId ID проекта
     * @return поток запросов
     */
    Flux<PendingApproval> findByProjectId(UUID projectId);

    /**
     * Находит запросы по проекту и статусу.
     *
     * @param projectId ID проекта
     * @param status    статус
     * @return поток запросов
     */
    Flux<PendingApproval> findByProjectIdAndStatus(UUID projectId, ApprovalStatus status);

    /**
     * Находит запросы по тест-кейсу и статусу.
     *
     * @param testCaseId ID тест-кейса
     * @param status     статус
     * @return поток запросов
     */
    Flux<PendingApproval> findByTestCaseIdAndStatus(UUID testCaseId, ApprovalStatus status);

    /**
     * Находит запросы по типу утверждения.
     *
     * @param approvalType тип утверждения
     * @return поток запросов
     */
    Flux<PendingApproval> findByApprovalType(ApprovalType approvalType);

    /**
     * Находит запросы по проекту и типу.
     *
     * @param projectId    ID проекта
     * @param approvalType тип утверждения
     * @return поток запросов
     */
    Flux<PendingApproval> findByProjectIdAndApprovalType(UUID projectId, ApprovalType approvalType);

    /**
     * Подсчитывает количество ожидающих запросов для проекта.
     *
     * @param projectId ID проекта
     * @param status    статус
     * @return количество запросов
     */
    Mono<Long> countByProjectIdAndStatus(UUID projectId, ApprovalStatus status);

    /**
     * Подсчитывает количество ожидающих запросов для тест-кейса.
     *
     * @param testCaseId ID тест-кейса
     * @param status     статус
     * @return количество запросов
     */
    Mono<Long> countByTestCaseIdAndStatus(UUID testCaseId, ApprovalStatus status);
}
