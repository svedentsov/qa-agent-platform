package com.svedentsov.qa.orchestration.runtime.learning;

import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryHashing;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryRollbackPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/** Performs the existing learning rollback and binds its audit receipt to the exact canary command. */
@Component
final class AgentLearningCanaryRollbackAdapter implements CanaryRollbackPort {

    private final AgentLearningCandidateRepository candidateRepository;
    private final AgentLearningCandidateEventRepository eventRepository;
    private final AgentLearningEvaluationRunRepository evaluationRepository;
    private final ObjectProvider<AgentLearningPromotionService> promotionService;
    private final CanaryHashing hashing;

    AgentLearningCanaryRollbackAdapter(
            AgentLearningCandidateRepository candidateRepository,
            AgentLearningCandidateEventRepository eventRepository,
            AgentLearningEvaluationRunRepository evaluationRepository,
            ObjectProvider<AgentLearningPromotionService> promotionService,
            CanaryHashing hashing
    ) {
        this.candidateRepository = candidateRepository;
        this.eventRepository = eventRepository;
        this.evaluationRepository = evaluationRepository;
        this.promotionService = promotionService;
        this.hashing = hashing;
    }

    @Override
    public Mono<RollbackReceipt> rollback(RollbackCommand command) {
        if (command == null) {
            return Mono.empty();
        }
        return candidateRepository.findById(command.candidateId())
                .filter(candidate -> AgentLearningCandidateStatus.CANARY.name().equals(candidate.getStatus())
                        || AgentLearningCandidateStatus.ROLLED_BACK.name().equals(candidate.getStatus()))
                .filter(candidate -> AgentLearningCanaryProjection
                        .candidate(candidate, "canary-owner")
                        .versionRef().equals(command.candidateVersionRef()))
                .flatMap(candidate -> evaluationRepository
                        .findByCandidateIdOrderByCreatedAtDesc(candidate.getId())
                        .next()
                        .filter(run -> AgentLearningEvaluationIntegrity.isPositivePromotionProof(candidate, run))
                        .filter(run -> AgentLearningCanaryProjection.baselineVersionRef(run)
                                .equals(command.baselineVersionRef()))
                        .thenReturn(candidate))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Кандидат, оценка или базовая версия отката не совпадают с хранилищем")))
                .flatMap(candidate -> AgentLearningCandidateStatus.ROLLED_BACK.name()
                        .equals(candidate.getStatus())
                        ? priorReceipt(command, candidate)
                        : promotionService.getObject().rollback(
                                candidate.getId(),
                                new AgentLearningPromotionRequest(
                                        "reviewed-canary",
                                        "Автоматический откат: " + command.reason().name(),
                                        AgentLearningPromotionMode.PROMOTE))
                                .map(result -> receipt(command, result)));
    }

    private Mono<RollbackReceipt> priorReceipt(
            RollbackCommand command,
            AgentLearningCandidate candidate
    ) {
        return eventRepository.findByCandidateIdOrderByCreatedAtDesc(candidate.getId())
                .filter(event -> "candidate_rolled_back".equals(event.getEventType()))
                .filter(event -> "reviewed-canary".equals(event.getActor()))
                .next()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Для завершённого отката отсутствует запись аудита")))
                .map(event -> receipt(
                        command,
                        candidate.getId(),
                        AgentLearningCandidateStatus.ROLLED_BACK,
                        event.getId(),
                        candidate.getRollbackRef(),
                        event.getCreatedAt()));
    }

    private RollbackReceipt receipt(
            RollbackCommand command,
            AgentLearningPromotionResult result
    ) {
        return receipt(
                command, result.candidateId(), result.status(), result.auditEventId(),
                result.rollbackRef(), result.createdAt());
    }

    private RollbackReceipt receipt(
            RollbackCommand command,
            java.util.UUID candidateId,
            AgentLearningCandidateStatus status,
            java.util.UUID auditEventId,
            String rollbackRef,
            Instant createdAt
    ) {
        Instant completedAt = createdAt == null ? Instant.now() : createdAt;
        String executorRef = "agent-learning://rollback/" + auditEventId;
        Map<String, Object> executorProof = new LinkedHashMap<>();
        executorProof.put("candidateId", candidateId);
        executorProof.put("status", status.name());
        executorProof.put("auditEventId", auditEventId);
        executorProof.put("rollbackRef", rollbackRef);
        executorProof.put("commandHash", command.commandHash());
        String executorHash = hashing.encode(executorProof).documentHash();
        RollbackReceipt draft = new RollbackReceipt(
                command.rollbackId(), command.planId(), command.candidateId(),
                command.commandHash(), command.baselineVersionRef(),
                RollbackReceiptStatus.COMPLETED, executorRef, executorHash,
                completedAt, ZERO_SHA256, "pending");
        return new RollbackReceipt(
                draft.rollbackId(), draft.planId(), draft.candidateId(), draft.commandHash(),
                draft.restoredVersionRef(), draft.status(), draft.executorReceiptRef(),
                draft.executorReceiptHash(), draft.completedAt(), hashing.rollbackReceiptHash(draft),
                CanaryHashing.rollbackReceiptKey(command.rollbackId(), command.commandHash()));
    }
}
