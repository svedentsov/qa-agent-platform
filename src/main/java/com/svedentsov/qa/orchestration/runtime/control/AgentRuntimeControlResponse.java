package com.svedentsov.qa.orchestration.runtime.control;

import java.time.Instant;
import java.util.UUID;

/**
 * Ответ control plane после обработки управляющей команды.
 *
 * <p>Статус остается машинно-читаемым (`CANCELLED`, `STEERED`, `DISABLED` и т.п.), а message -
 * русским текстом для UI/trace.</p>
 */
public record AgentRuntimeControlResponse(
        AgentRuntimeControlCommandType type,
        UUID taskId,
        UUID sessionId,
        boolean accepted,
        String status,
        String message,
        Instant handledAt
) {

    public AgentRuntimeControlResponse {
        status = status == null || status.isBlank() ? "UNKNOWN" : status.trim();
        message = message == null ? "" : message.trim();
        handledAt = handledAt == null ? Instant.now() : handledAt;
    }
}
