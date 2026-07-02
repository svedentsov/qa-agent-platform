package com.svedentsov.qa.orchestration.runtime.control;

import java.time.Instant;
import java.util.UUID;

/**
 * Команда control plane для уже созданной задачи или чатовой сессии агентского режима.
 *
 * <p>Инвариант: у команды всегда есть тип и как минимум один адресат (`taskId` или `sessionId`);
 * команды кроме STATUS считаются изменяющими выполнение и должны попадать в lifecycle/control inbox.</p>
 */
public record AgentRuntimeControlCommand(
        AgentRuntimeControlCommandType type,
        UUID taskId,
        UUID sessionId,
        String actorUserId,
        String message,
        Instant requestedAt
) {

    public AgentRuntimeControlCommand {
        if (type == null) {
            throw new IllegalArgumentException("Нужно указать тип управляющей команды");
        }
        if (taskId == null && sessionId == null) {
            throw new IllegalArgumentException("Для управляющей команды нужен ID задачи или ID сессии");
        }
        actorUserId = normalize(actorUserId);
        message = normalize(message);
        requestedAt = requestedAt == null ? Instant.now() : requestedAt;
    }

    public boolean mutatesExecution() {
        return type != AgentRuntimeControlCommandType.STATUS;
    }

    public boolean isApprovalDecision() {
        return type == AgentRuntimeControlCommandType.APPROVE
                || type == AgentRuntimeControlCommandType.REJECT;
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
