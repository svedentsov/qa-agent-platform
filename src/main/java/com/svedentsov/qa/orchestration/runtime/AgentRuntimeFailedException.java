package com.svedentsov.qa.orchestration.runtime;

import java.util.List;
import java.util.Map;

/**
 * Невосстанавливаемая ошибка агентской среды с уже очищенной runtime-трассой.
 *
 * <p>Исключение используется для сценариев, где ход должен сохраниться как
 * failed-turn/replay fixture, а не как recoverable checkpoint. Сырой ввод,
 * ответы провайдера и секреты сюда не попадают: вызывающий код передает только
 * snapshot трассы после redaction.</p>
 */
public class AgentRuntimeFailedException extends RuntimeException {

    private final List<Map<String, Object>> trace;

    public AgentRuntimeFailedException(String message, List<Map<String, Object>> trace) {
        super(message);
        this.trace = trace == null
                ? List.of()
                : trace.stream()
                .map(AgentRuntimeImmutableMaps::copyNestedNullableValues)
                .toList();
    }

    public List<Map<String, Object>> trace() {
        return trace;
    }
}
