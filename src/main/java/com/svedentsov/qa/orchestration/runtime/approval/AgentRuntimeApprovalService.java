package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.agent.orchestration.repository.PendingApprovalRepository;
import com.svedentsov.qa.orchestration.approval.AgentRuntimeApprovalRequestPort;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeApprovalContextPayload;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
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
public class AgentRuntimeApprovalService implements AgentRuntimeApprovalRequestPort {

    private static final Duration DEFAULT_TTL = Duration.ofMinutes(60);
    private static final Duration MIN_TTL = Duration.ofSeconds(1);
    private static final Duration MAX_TTL = Duration.ofDays(1);

    private final PendingApprovalRepository repository;
    private final ObjectMapper objectMapper;
    private final AgentRuntimeApprovalContextFactory contextFactory;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;

    public AgentRuntimeApprovalService(
            PendingApprovalRepository repository,
            ObjectMapper objectMapper,
            AgentContextPacketService contextPacketService
    ) {
        this(repository, objectMapper, contextPacketService,
                new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    @org.springframework.beans.factory.annotation.Autowired
    AgentRuntimeApprovalService(
            PendingApprovalRepository repository,
            ObjectMapper objectMapper,
            AgentContextPacketService contextPacketService,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.contextFactory = new AgentRuntimeApprovalContextFactory(
                objectMapper,
                Objects.requireNonNull(contextPacketService, "contextPacketService")
        );
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    @Override
    public Mono<PendingApproval> createPendingApproval(
            AgentCapability capability,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
        Instant now = timeSource.now();
        UUID approvalId = idSource.next("agent-runtime-approval");
        AgentRuntimeApprovalRequestArguments requestArguments = AgentRuntimeApprovalRequestArguments.from(decision);
        Instant expiresAt = now.plus(requestArguments.approvalTtl(DEFAULT_TTL, MIN_TTL, MAX_TTL));
        return contextJson(capability, decision, state, taskId, approvalId, now)
                .flatMap(context -> repository.insertRuntimeApproval(
                        approvalId.toString(),
                        actionToApprove(capability, decision),
                        requestArguments.approver(),
                        context,
                        ApprovalStatus.PENDING.name(),
                        now,
                        expiresAt,
                        decision == null ? null : decision.rationale()
                ));
    }

    public Mono<PendingApproval> approve(UUID approvalId, String approvedBy, String comment) {
        String actor = AgentRuntimeApprovalContextValues.firstNonBlank(approvedBy, "agent-runtime-user");
        return findPendingRuntimeApproval(approvalId)
                .flatMap(approval -> requireAssignedApprover(approval, actor))
                .flatMap(approval -> repository.approveByUuid(
                        approval.getId(),
                        ApprovalStatus.APPROVED.name(),
                        actor,
                        timeSource.now(),
                        comment
                ))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Approval decision lost a concurrent status transition."
                )));
    }

    Mono<PendingApproval> approveRuntimeExactContext(
            UUID approvalId,
            String approvedBy,
            String comment,
            String expectedContext
    ) {
        if (expectedContext == null) {
            return Mono.error(new IllegalArgumentException("Expected runtime approval context is required."));
        }
        String actor = AgentRuntimeApprovalContextValues.firstNonBlank(approvedBy, "agent-runtime-user");
        return readPendingRuntimeApproval(approvalId)
                .flatMap(approval -> requireAssignedApprover(approval, actor))
                .flatMap(approval -> {
                    if (!Objects.equals(approval.getContext(), expectedContext)) {
                        return Mono.error(new IllegalStateException(
                                "Approval context changed after security preflight."
                        ));
                    }
                    return repository.approveRuntimeByUuidAndContext(
                            approval.getId(),
                            ApprovalStatus.APPROVED.name(),
                            actor,
                            timeSource.now(),
                            comment,
                            expectedContext
                    );
                })
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Approval decision lost a concurrent status or context transition."
                )));
    }

    public Mono<PendingApproval> get(UUID approvalId) {
        return findRuntimeApproval(approvalId);
    }

    /**
     * Reads and validates a pending runtime approval without changing its durable status.
     *
     * <p>This read-only path is intentionally separate from {@link #get(UUID)}: an approval-resume
     * security preflight must reject malformed or tampered context before every status transition,
     * including the otherwise convenient lazy expiration update.</p>
     */
    Mono<PendingApproval> readPendingRuntimeApproval(UUID approvalId) {
        return readRuntimeApproval(approvalId)
                .flatMap(approval -> {
                    if (approval.getStatus() != ApprovalStatus.PENDING) {
                        return Mono.error(new IllegalStateException(
                                "Approval is no longer pending: " + approval.getStatus()
                        ));
                    }
                    if (approval.getExpiresAt() != null && !approval.getExpiresAt().isAfter(timeSource.now())) {
                        return Mono.error(new IllegalStateException("Approval has expired."));
                    }
                    return Mono.just(approval);
                });
    }

    public Mono<PendingApproval> reject(UUID approvalId, String rejectedBy, String rejectionReason) {
        String actor = AgentRuntimeApprovalContextValues.firstNonBlank(rejectedBy, "agent-runtime-user");
        return findPendingRuntimeApproval(approvalId)
                .flatMap(approval -> requireAssignedApprover(approval, actor))
                .flatMap(approval -> repository.rejectByUuid(
                        approval.getId(),
                        ApprovalStatus.REJECTED.name(),
                        actor,
                        timeSource.now(),
                        AgentRuntimeApprovalContextValues.firstNonBlank(rejectionReason, "Отклонено из карточки подтверждения агентского режима.")
                ))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Approval decision lost a concurrent status transition."
                )));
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
        return readRuntimeApproval(approvalId)
                .flatMap(this::expireIfNeeded);
    }

    private Mono<PendingApproval> readRuntimeApproval(UUID approvalId) {
        if (approvalId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID подтверждения"));
        }
        return repository.findByIdAsUuid(approvalId.toString())
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Подтверждение не найдено: " + approvalId)))
                .flatMap(approval -> {
                    if (!isAgentRuntimeApproval(approval)) {
                        return Mono.error(new IllegalArgumentException("Подтверждение не относится к агентскому режиму: " + approvalId));
                    }
                    return Mono.just(approval);
                });
    }

    private Mono<PendingApproval> expireIfNeeded(PendingApproval approval) {
        if (approval == null
                || approval.getStatus() != ApprovalStatus.PENDING
                || approval.getExpiresAt() == null
                || approval.getExpiresAt().isAfter(timeSource.now())) {
            return Mono.just(approval);
        }
        return repository.expirePendingByUuid(approval.getId())
                .switchIfEmpty(repository.findByIdAsUuid(approval.getId()));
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

    private Mono<String> contextJson(
            AgentCapability capability,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            UUID approvalId,
            Instant requestedAt
    ) {
        return contextFactory.contextJson(
                capability,
                decision,
                state,
                taskId,
                approvalId,
                requestedAt);
    }

    private boolean isAgentRuntimeApproval(PendingApproval approval) {
        return AgentRuntimeApprovalContextPayload.lenient(approval, objectMapper).agentRuntimeSource();
    }

}
