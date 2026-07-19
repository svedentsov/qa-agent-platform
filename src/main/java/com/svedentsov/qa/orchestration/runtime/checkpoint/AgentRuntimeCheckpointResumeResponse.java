package com.svedentsov.qa.orchestration.runtime.checkpoint;

import java.util.UUID;

/**
 * Результат ручного возобновления exact durable native run.
 *
 * <p>Ответ возвращается в UI после того, как сервис достроил answer/trace и обновил статус
 * lifecycle-задачи; marker содержит durable run identity, а {@code resumed=false} никогда не
 * маскируется пользовательским текстом как успешное восстановление.</p>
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
