package com.svedentsov.qa.orchestration.runtime.checkpoint;

import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Событие трассы для ручного возобновления агентской среды из восстанавливаемой контрольной точки.
 *
 * <p>Запись изолирует внешний JSON-контракт трассы от orchestration-сервиса:
 * полезная нагрузка контрольной точки остается скрытой, а в трассу попадают только безопасные
 * идентификаторы и маркер восстановления.</p>
 */
record AgentRuntimeCheckpointResumedTraceEvent(
        UUID taskId,
        UUID sessionId,
        String checkpointId,
        String marker,
        String actor,
        Instant timestamp
) {

    AgentRuntimeCheckpointResumedTraceEvent {
        timestamp = timestamp == null ? Instant.now() : timestamp;
    }

    static AgentRuntimeCheckpointResumedTraceEvent from(
            ChatMessage message,
            AgentRuntimeRecoverableCheckpointPayload checkpoint,
            String actor
    ) {
        return new AgentRuntimeCheckpointResumedTraceEvent(
                message == null ? null : message.getTaskId(),
                message == null ? null : message.getSessionId(),
                checkpoint == null ? "" : checkpoint.checkpointId(),
                checkpoint == null ? "" : checkpoint.marker(),
                actor,
                Instant.now()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", AgentRuntimeTraceEvent.RUNTIME_CHECKPOINT_RESUMED);
        event.put("message", "Агентский режим возобновлен из сохраненной восстанавливаемой контрольной точки.");
        event.put("timestamp", timestamp.toString());
        event.put("details", details());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(event);
    }

    private Map<String, Object> details() {
        return new AgentRuntimeCheckpointResumedTraceDetails(
                taskId,
                sessionId,
                checkpointId,
                marker,
                actor
        ).toMap();
    }
}
