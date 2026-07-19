package com.svedentsov.qa.agent.dynamic;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantCorrelationContext;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Converts the live agent context into the JSON-native representation stored by a legacy pipeline.
 *
 * <p>The runtime context deliberately contains strongly typed, in-memory trust envelopes. Persisting
 * that map directly makes R2DBC/Jackson discover those implementation types accidentally and, more
 * importantly, would make a deserialized map look more authoritative than it is. This boundary
 * therefore serializes and reads the value back before it reaches {@code pipeline_executions}.
 * Typed runtime correlation is retained only as an informational coordinate map; code that requires
 * the authoritative envelope continues to reject it because it is no longer an
 * authoritative correlation envelope instance.</p>
 */
@Component
public class ExecutionStateContextCodec {

    private static final TypeReference<LinkedHashMap<String, Object>> JSON_MAP = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public ExecutionStateContextCodec(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    public Map<String, Object> durableSnapshot(Map<String, Object> source) {
        Map<String, Object> prepared = new LinkedHashMap<>(source == null ? Map.of() : source);
        Object correlation = prepared.get(AssistantCorrelationContext.CONTEXT_KEY);
        if (correlation instanceof AssistantCorrelationContext ids) {
            prepared.put(AssistantCorrelationContext.CONTEXT_KEY, ids.toTraceMap());
        }

        try {
            byte[] json = objectMapper.writeValueAsBytes(prepared);
            return objectMapper.readValue(json, JSON_MAP);
        } catch (IOException error) {
            throw new IllegalArgumentException(
                    "Pipeline execution context is not durably JSON-serializable.",
                    error
            );
        }
    }
}
