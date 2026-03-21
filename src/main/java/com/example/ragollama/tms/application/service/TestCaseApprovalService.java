package com.example.ragollama.tms.application.service;

import com.example.ragollama.agent.orchestration.model.ApprovalStatus;
import com.example.ragollama.agent.orchestration.model.PendingApproval;
import com.example.ragollama.agent.orchestration.model.PendingApproval.ApprovalType;
import com.example.ragollama.agent.orchestration.repository.PendingApprovalRepository;
import com.example.ragollama.agent.pipelines.core.service.PipelineEventService;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для управления утверждениями тест-кейсов.
 * Обеспечивает Human-in-the-Loop взаимодействие при работе с агентами.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseApprovalService {

    private final PendingApprovalRepository approvalRepository;
    private final TestCaseRepository testCaseRepository;
    private final PipelineEventService eventService;
    private final ObjectMapper objectMapper;

    /**
     * Создать запрос на утверждение для тест-кейса.
     *
     * @param testCaseId   ID тест-кейса
     * @param approvalType тип утверждения
     * @param context      контекст для принятия решения
     * @param requestedBy  кто запросил
     * @return созданный запрос
     */
    public Mono<PendingApproval> createApprovalRequest(
            UUID testCaseId,
            ApprovalType approvalType,
            Map<String, Object> context,
            String requestedBy) {

        log.info("Creating approval request for test case {}, type: {}, by: {}",
                testCaseId, approvalType, requestedBy);

        return testCaseRepository.findById(testCaseId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Test case not found: " + testCaseId)))
                .flatMap(testCase -> {
                    PendingApproval approval = PendingApproval.builder()
                            .testCaseId(testCaseId)
                            .projectId(testCase.getProjectId())
                            .approvalType(approvalType)
                            .status(ApprovalStatus.PENDING)
                            .actionToApprove("Test case approval: " + approvalType)
                            .context(serializeContext(context))
                            .createdAt(Instant.now())
                            .build();

                    return approvalRepository.save(approval);
                })
                .doOnSuccess(approval -> log.info("Created approval request: {}", approval.getId()));
    }

    /**
     * Создать запрос на утверждение для черновика.
     *
     * @param draftId      ID черновика
     * @param projectId    ID проекта
     * @param approvalType тип утверждения
     * @param context      контекст
     * @param requestedBy  кто запросил
     * @return созданный запрос
     */
    public Mono<PendingApproval> createDraftApprovalRequest(
            UUID draftId,
            UUID projectId,
            ApprovalType approvalType,
            Map<String, Object> context,
            String requestedBy) {

        log.info("Creating approval request for draft {}, type: {}", draftId, approvalType);

        PendingApproval approval = PendingApproval.builder()
                .draftId(draftId)
                .projectId(projectId)
                .approvalType(approvalType)
                .status(ApprovalStatus.PENDING)
                .actionToApprove("Draft approval: " + approvalType)
                .context(serializeContext(context))
                .createdAt(Instant.now())
                .build();

        return approvalRepository.save(approval)
                .doOnSuccess(a -> log.info("Created draft approval request: {}", a.getId()));
    }

    /**
     * Получить ожидающие утверждения для пользователя.
     *
     * @param userId ID пользователя
     * @return список ожидающих утверждений
     */
    public Flux<PendingApproval> getPendingApprovals(String userId) {
        return approvalRepository.findByStatusAndApproverIsNull(ApprovalStatus.PENDING)
                .concatWith(approvalRepository.findByStatusAndApprover(ApprovalStatus.PENDING, userId));
    }

    /**
     * Получить ожидающие утверждения для проекта.
     *
     * @param projectId ID проекта
     * @return список ожидающих утверждений
     */
    public Flux<PendingApproval> getPendingApprovalsForProject(UUID projectId) {
        return approvalRepository.findByProjectIdAndStatus(projectId, ApprovalStatus.PENDING);
    }

    /**
     * Получить ожидающие утверждения для тест-кейса.
     *
     * @param testCaseId ID тест-кейса
     * @return список ожидающих утверждений
     */
    public Flux<PendingApproval> getPendingApprovalsForTestCase(UUID testCaseId) {
        return approvalRepository.findByTestCaseIdAndStatus(testCaseId, ApprovalStatus.PENDING);
    }

    /**
     * Подсчитать ожидающие утверждения для проекта.
     *
     * @param projectId ID проекта
     * @return количество ожидающих утверждений
     */
    public Mono<Long> countPendingApprovals(UUID projectId) {
        return approvalRepository.countByProjectIdAndStatus(projectId, ApprovalStatus.PENDING);
    }

    /**
     * Утвердить запрос.
     *
     * @param approvalId ID запроса
     * @param approvedBy кто утвердил
     * @param comments   комментарии
     * @return обновленный запрос
     */
    public Mono<PendingApproval> approve(UUID approvalId, String approvedBy, String comments) {
        log.info("Approving request {} by {}", approvalId, approvedBy);

        return approvalRepository.findById(approvalId.toString())
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Approval not found: " + approvalId)))
                .filter(a -> a.getStatus() == ApprovalStatus.PENDING)
                .flatMap(approval -> {
                    approval.setStatus(ApprovalStatus.APPROVED);
                    approval.setApprovedBy(approvedBy);
                    approval.setApprovedAt(Instant.now());
                    approval.setComment(comments);

                    return approvalRepository.save(approval)
                            .flatMap(saved -> {
                                // Обновляем статус тест-кейса
                                if (saved.getTestCaseId() != null) {
                                    return updateTestCaseStatus(saved.getTestCaseId(),
                                            TestCaseStatus.APPROVED, approvedBy)
                                            .thenReturn(saved);
                                }
                                return Mono.just(saved);
                            });
                })
                .doOnSuccess(a -> log.info("Approved: {}", approvalId));
    }

    /**
     * Отклонить запрос.
     *
     * @param approvalId      ID запроса
     * @param rejectedBy      кто отклонил
     * @param rejectionReason причина отклонения
     * @return обновленный запрос
     */
    public Mono<PendingApproval> reject(UUID approvalId, String rejectedBy, String rejectionReason) {
        log.info("Rejecting request {} by {}: {}", approvalId, rejectedBy, rejectionReason);

        return approvalRepository.findById(approvalId.toString())
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Approval not found: " + approvalId)))
                .filter(a -> a.getStatus() == ApprovalStatus.PENDING)
                .flatMap(approval -> {
                    approval.setStatus(ApprovalStatus.REJECTED);
                    approval.setRejectedBy(rejectedBy);
                    approval.setRejectedAt(Instant.now());
                    approval.setRejectionReason(rejectionReason);

                    return approvalRepository.save(approval)
                            .flatMap(saved -> {
                                // Возвращаем тест-кейс на редактирование
                                if (saved.getTestCaseId() != null) {
                                    return updateTestCaseStatus(saved.getTestCaseId(),
                                            TestCaseStatus.EDITING, rejectedBy)
                                            .thenReturn(saved);
                                }
                                return Mono.just(saved);
                            });
                })
                .doOnSuccess(a -> log.info("Rejected: {}", approvalId));
    }

    /**
     * Массовое утверждение.
     *
     * @param approvalIds список ID запросов
     * @param approvedBy  кто утвердил
     * @param comments    комментарии
     * @return количество утвержденных
     */
    public Mono<Long> bulkApprove(List<UUID> approvalIds, String approvedBy, String comments) {
        log.info("Bulk approving {} requests by {}", approvalIds.size(), approvedBy);

        return Flux.fromIterable(approvalIds)
                .flatMap(id -> approve(id, approvedBy, comments))
                .count();
    }

    /**
     * Массовое отклонение.
     *
     * @param approvalIds     список ID запросов
     * @param rejectedBy      кто отклонил
     * @param rejectionReason причина отклонения
     * @return количество отклоненных
     */
    public Mono<Long> bulkReject(List<UUID> approvalIds, String rejectedBy, String rejectionReason) {
        log.info("Bulk rejecting {} requests by {}", approvalIds.size(), rejectedBy);

        return Flux.fromIterable(approvalIds)
                .flatMap(id -> reject(id, rejectedBy, rejectionReason))
                .count();
    }

    /**
     * Получить запрос по ID.
     *
     * @param approvalId ID запроса
     * @return запрос
     */
    public Mono<PendingApproval> getApproval(UUID approvalId) {
        return approvalRepository.findById(approvalId.toString())
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Approval not found: " + approvalId)));
    }

    /**
     * Удалить просроченные запросы.
     *
     * @return количество удаленных
     */
    public Mono<Long> cleanupExpiredApprovals() {
        log.info("Cleaning up expired approvals");
        return approvalRepository.deleteByExpiresAtBefore(Instant.now());
    }

    /**
     * Обновить статус тест-кейса.
     */
    private Mono<TestCase> updateTestCaseStatus(
            UUID testCaseId,
            TestCaseStatus newStatus,
            String updatedBy) {

        return testCaseRepository.findById(testCaseId)
                .flatMap(testCase -> {
                    testCase.setStatus(newStatus);
                    testCase.setUpdatedAt(OffsetDateTime.now());
                    return testCaseRepository.save(testCase);
                });
    }

    /**
     * Сериализовать контекст в JSON.
     */
    private String serializeContext(Map<String, Object> context) {
        if (context == null || context.isEmpty()) {
            return "{}";
        }
        try {
            return objectMapper.writeValueAsString(context);
        } catch (JsonProcessingException e) {
            log.warn("Failed to serialize context: {}", e.getMessage());
            return "{}";
        }
    }

    /**
     * Десериализовать контекст из JSON.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> deserializeContext(String context) {
        if (context == null || context.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(context, Map.class);
        } catch (JsonProcessingException e) {
            log.warn("Failed to deserialize context: {}", e.getMessage());
            return Map.of();
        }
    }
}