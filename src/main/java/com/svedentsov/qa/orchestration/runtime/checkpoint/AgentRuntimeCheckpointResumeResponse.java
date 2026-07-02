package com.svedentsov.qa.orchestration.runtime.checkpoint;

import java.util.UUID;

/**
 * Результат ручного возобновления recoverable checkpoint из чатового сообщения.
 *
 * <p>Ответ возвращается в UI после того, как сервис достроил answer/trace и обновил статус
 * lifecycle-задачи; marker показывает checkpoint-маркер, по которому было выполнено восстановление.</p>
 */
public record AgentRuntimeCheckpointResumeResponse(
        UUID taskId,
        UUID sessionId,
        String status,
        String answer,
        String marker,
        boolean resumed
) {
}
