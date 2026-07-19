package com.svedentsov.qa.orchestration.runtime.api;

/**
 * DTO HTTP API для ручного возобновления recoverable checkpoint.
 *
 * <p>Запрос хранит только actor/comment метаданные UI; checkpoint и replay-safety читаются из
 * append-only native transcript, а не из клиентского payload или workflow trace.</p>
 */
public final class AgentRuntimeCheckpointApiDtos {

    private AgentRuntimeCheckpointApiDtos() {
    }

    /**
     * Хранит компактный набор данных Resume Request, передаваемый внутри контура HTTP API agent runtime.
     */
    public record ResumeRequest(
            String actorUserId,
            String actor,
            String comment
    ) {
    }
}
