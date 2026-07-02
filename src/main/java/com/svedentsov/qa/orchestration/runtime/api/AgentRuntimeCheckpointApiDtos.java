package com.svedentsov.qa.orchestration.runtime.api;

/**
 * DTO HTTP API для ручного возобновления recoverable checkpoint.
 *
 * <p>Запрос хранит только actor/comment метаданные UI; сам checkpoint восстанавливается сервисом
 * из persisted сообщения ассистента, а не передается клиентом повторно.</p>
 */
public final class AgentRuntimeCheckpointApiDtos {

    private AgentRuntimeCheckpointApiDtos() {
    }

    public record ResumeRequest(
            String actorUserId,
            String actor,
            String comment
    ) {
    }
}
