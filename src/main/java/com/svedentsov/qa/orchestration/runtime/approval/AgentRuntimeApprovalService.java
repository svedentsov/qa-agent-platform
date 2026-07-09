package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.agent.orchestration.repository.PendingApprovalRepository;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeApprovalContextPayload;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Управляет жизненным циклом подтверждений для возможностей, требующих подтверждения пользователя.
 *
 * <p>Сервис создает ожидающее подтверждение с очищенным контекстом, проверяет назначенного
 * согласующего и возвращает результат решения без повторного выполнения побочного эффекта.
 * Resume/re-entry вынесены в отдельные сервисы, чтобы approval storage не смешивался
 * с продолжением цикла агентской среды.</p>
 */
@Service
public class AgentRuntimeApprovalService {

    private static final Duration DEFAULT_TTL = Duration.ofMinutes(60);
    private static final Duration MIN_TTL = Duration.ofSeconds(1);
    private static final Duration MAX_TTL = Duration.ofDays(1);

    private final PendingApprovalRepository repository;
    private final ObjectMapper objectMapper;
    private final AgentRuntimeApprovalContextFactory contextFactory;

    public AgentRuntimeApprovalService(PendingApprovalRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.contextFactory = new AgentRuntimeApprovalContextFactory(objectMapper);
    }

    public Mono<PendingApproval> createPendingApproval(
            AgentCapability capability,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
        Instant now = Instant.now();
        AgentRuntimeApprovalRequestArguments requestArguments = AgentRuntimeApprovalRequestArguments.from(decision);
        PendingApproval approval = PendingApproval.builder()
                .actionToApprove(actionToApprove(capability, decision))
                .approver(requestArguments.approver())
                .context(contextJson(capability, decision, state, taskId))
                .status(ApprovalStatus.PENDING)
                .createdAt(now)
                .expiresAt(now.plus(requestArguments.approvalTtl(DEFAULT_TTL, MIN_TTL, MAX_TTL)))
                .comment(decision == null ? null : decision.rationale())
                .build();
        return repository.save(approval);
    }

    public Mono<PendingApproval> approve(UUID approvalId, String approvedBy, String comment) {
        String actor = AgentRuntimeApprovalContextValues.firstNonBlank(approvedBy, "agent-runtime-user");
        return findPendingRuntimeApproval(approvalId)
                .flatMap(approval -> requireAssignedApprover(approval, actor))
                .flatMap(approval -> repository.approveByUuid(
                        approval.getId(),
                        ApprovalStatus.APPROVED.name(),
                        actor,
                        Instant.now(),
                        comment
                ));
    }

    public Mono<PendingApproval> get(UUID approvalId) {
        return findRuntimeApproval(approvalId);
    }

    public Mono<PendingApproval> reject(UUID approvalId, String rejectedBy, String rejectionReason) {
        String actor = AgentRuntimeApprovalContextValues.firstNonBlank(rejectedBy, "agent-runtime-user");
        return findPendingRuntimeApproval(approvalId)
                .flatMap(approval -> requireAssignedApprover(approval, actor))
                .flatMap(approval -> repository.rejectByUuid(
                        approval.getId(),
                        ApprovalStatus.REJECTED.name(),
                        actor,
                        Instant.now(),
                        AgentRuntimeApprovalContextValues.firstNonBlank(rejectionReason, "Отклонено из карточки подтверждения агентского режима.")
                ));
    }

    private Mono<PendingApproval> findPendingRuntimeApproval(UUID approvalId) {
        return findRuntimeApproval(approvalId)
                .flatMap(approval -> {
                    if (approval.getStatus() != ApprovalStatus.PENDING) {
                        return Mono.error(new IllegalStateException("Подтверждение уже не ожидает решения: " + approval.getStatus()));
                    }
                    return Mono.just(approval);
                });
    }

    private Mono<PendingApproval> requireAssignedApprover(PendingApproval approval, String actor) {
        String requiredApprover = approval == null ? null : AgentRuntimeApprovalContextValues.firstNonBlank(approval.getApprover());
        if (requiredApprover == null) {
            return Mono.just(approval);
        }
        String normalizedActor = AgentRuntimeApprovalContextValues.firstNonBlank(actor);
        if (normalizedActor != null && requiredApprover.equalsIgnoreCase(normalizedActor)) {
            return Mono.just(approval);
        }
        return Mono.error(new AccessDeniedException("Подтверждение требует согласующего " + requiredApprover + "."));
    }

    private Mono<PendingApproval> findRuntimeApproval(UUID approvalId) {
        if (approvalId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID подтверждения"));
        }
        return repository.findByIdAsUuid(approvalId.toString())
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Подтверждение не найдено: " + approvalId)))
                .flatMap(approval -> {
                    if (!isAgentRuntimeApproval(approval)) {
                        return Mono.error(new IllegalArgumentException("Подтверждение не относится к агентскому режиму: " + approvalId));
                    }
                    return expireIfNeeded(approval);
                });
    }

    private Mono<PendingApproval> expireIfNeeded(PendingApproval approval) {
        if (approval == null
                || approval.getStatus() != ApprovalStatus.PENDING
                || approval.getExpiresAt() == null
                || approval.getExpiresAt().isAfter(Instant.now())) {
            return Mono.just(approval);
        }
        return repository.updateStatusByUuid(approval.getId(), ApprovalStatus.EXPIRED.name());
    }

    private String actionToApprove(AgentCapability capability, AgentRuntimeDecision decision) {
        String decisionType = decisionTypeLabel(decision);
        String target = capability == null ? null : capability.name();
        if (target == null || target.isBlank()) {
            target = AgentRuntimeApprovalContextValues.firstNonBlank(
                    decision == null ? null : decision.target(),
                    "неизвестная цель"
            );
        }
        return decisionType + " " + target;
    }

    private String decisionTypeLabel(AgentRuntimeDecision decision) {
        if (decision == null || decision.type() == null) {
            return "вызов возможности";
        }
        return switch (decision.type()) {
            case CALL_PIPELINE -> "выполнение конвейера";
            case CALL_AGENT -> "вызов агента";
            case DELEGATE_TASK -> "делегирование подагенту";
            default -> "вызов возможности";
        };
    }

    private String contextJson(
            AgentCapability capability,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
        return contextFactory.contextJson(capability, decision, state, taskId);
    }

    private boolean isAgentRuntimeApproval(PendingApproval approval) {
        return AgentRuntimeApprovalContextPayload.lenient(approval, objectMapper).agentRuntimeSource();
    }

}
