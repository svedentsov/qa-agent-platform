package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.approval.AgentRuntimeApprovalService;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Создает безопасные наблюдения для действий, требующих подтверждения.
 *
 * <p>Фабрика держит детали резервного сценария сохранения, редактирования чувствительных данных и
 * контрольной точки побочного эффекта, чтобы фасад исполнения не знал о внутреннем формате контекста
 * ожидающего подтверждения. Любой исполнитель, которому нужно остановить побочный эффект до
 * подтверждения пользователя, должен идти через эту фабрику: так UI, сохраненное подтверждение и
 * траектория получают одинаковый контракт и одинаковую политику редактирования.</p>
 */
final class AgentRuntimeApprovalObservationFactory {

    private final AgentRuntimeApprovalService approvalService;
    private AgentRuntimeModeMetrics runtimeModeMetrics = AgentRuntimeModeMetrics.noop();

    AgentRuntimeApprovalObservationFactory(AgentRuntimeApprovalService approvalService) {
        this.approvalService = approvalService;
    }

    void configureRuntimeModeMetrics(AgentRuntimeModeMetrics runtimeModeMetrics) {
        this.runtimeModeMetrics = runtimeModeMetrics == null ? AgentRuntimeModeMetrics.noop() : runtimeModeMetrics;
    }

    /**
     * Пытается сохранить ожидающее подтверждение и возвращает наблюдение, блокирующее
     * выполнение действия до решения пользователя.
     *
     * <p>Если сохранение недоступно, возвращается деградировавшее наблюдение:
     * действие все равно не выполняется, а трасса получает диагностические
     * признаки ошибки сохранения.</p>
     */
    Mono<AgentRuntimeObservation> approvalRequiredObservation(
        AgentCapability capability,
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID taskId
    ) {
        if (approvalService == null) {
            return Mono.just(degradedApprovalObservation(capability, decision, state, taskId,
                AgentRuntimeApprovalPersistenceDetails
                    .persistenceError("ApprovalServiceUnavailable")
                    .toMap()));
        }
        return approvalService.createPendingApproval(capability, decision, state, taskId)
            .map(approval -> pendingApprovalObservation(capability, decision, state, taskId, approval,
                AgentRuntimeApprovalPersistenceDetails.persisted(approval).toMap()))
            .onErrorResume(error -> Mono.just(degradedApprovalObservation(capability, decision, state, taskId,
                AgentRuntimeApprovalPersistenceDetails
                    .persistenceError(error.getClass().getSimpleName())
                    .toMap())));
    }

    AgentRuntimeObservation approvalExecutionObservation(
        AgentRuntimeObservation observation,
        boolean approvalSatisfied,
        String approvalId,
        AgentRuntimeState state
    ) {
        if (!approvalSatisfied || observation == null) {
            return observation;
        }
        Map<String, Object> details = AgentRuntimeApprovalExecutionDetails
            .from(observation, approvalId, state)
            .toMap();
        return new AgentRuntimeObservation(
            observation.capabilityName(),
            observation.status(),
            observation.summary(),
            details,
            observation.messageRole(),
            observation.messageName(),
            observation.messageContent(),
            observation.plannerMessageContent()
        );
    }

    private AgentRuntimeObservation degradedApprovalObservation(
        AgentCapability capability,
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID taskId,
        Map<String, Object> extraDetails
    ) {
        PendingApproval approval = PendingApproval.builder()
            .id("volatile-" + UUID.randomUUID())
            .expiresAt(Instant.now().plusSeconds(3600))
            .build();
        return pendingApprovalObservation(capability, decision, state, taskId, approval, extraDetails);
    }

    private AgentRuntimeObservation pendingApprovalObservation(
        AgentCapability capability,
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID taskId,
        PendingApproval approval,
        Map<String, Object> extraDetails
    ) {
        Map<String, Object> details = AgentRuntimeApprovalRequiredTraceDetails.from(
            capability,
            decision,
            state,
            taskId,
            approval,
            extraDetails
        ).toMap();
        runtimeModeMetrics.recordApprovalRequired(
            state == null ? null : state.catalog(),
            capability,
            decision == null ? null : decision.type()
        );

        String summary = "Требуется подтверждение перед выполнением " + capability.name() + ".";
        String safeMessage = summary + " Действие с побочным эффектом заблокировано до решения по подтверждению " + approval.getId() + ".";
        String plannerMessage = safeMessage + " Не выполняй действие с побочным эффектом, пока человек не подтвердит его.";
        return new AgentRuntimeObservation(
            capability.name(),
            AgentRuntimeObservation.Status.PENDING_APPROVAL,
            summary,
            details,
            "tool",
            "approval_required",
            safeMessage,
            plannerMessage
        );
    }

}
