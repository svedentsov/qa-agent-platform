package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.PromptUsageDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.agent.openapi.api.dto.OpenApiSourceRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Runtime Workflow Invoker, используемый в контуре agent runtime.
 */
@Service
@RequiredArgsConstructor
public class AgentRuntimeWorkflowInvoker {

    public static final String RUNTIME_AGENT = "agent-runtime";

    private final AgentRuntimeService runtimeService;

    public Mono<List<AgentResult>> invoke(String goal, AgentContext initialContext) {
        return invoke(goal, initialContext, null);
    }

    public Mono<List<AgentResult>> invoke(String goal, AgentContext initialContext, UUID executionId) {
        AgentContext runtimeContext = withAgentMode(initialContext);
        UniversalRequest request = request(goal, runtimeContext);
        return runtimeService.run(request, runtimeContext, executionId)
                .map(result -> List.of(toAgentResult(result, executionId)));
    }

    private AgentContext withAgentMode(AgentContext context) {
        Map<String, Object> payload = new LinkedHashMap<>(context == null ? Map.of() : context.payload());
        payload.put("mode", InteractionMode.AGENT.name());
        if (context == null) {
            return new AgentContext(payload);
        }
        return new AgentContext(context.sessionId(), context.traceId(), payload);
    }

    private UniversalRequest request(String goal, AgentContext context) {
        Map<String, Object> payload = context == null ? Map.of() : context.payload();
        return new UniversalRequest(
                goal,
                sessionId(context),
                uuidValue(payload.get("parentMessageId")),
                stringValue(payload.get("context")),
                typedList(payload.get("history"), MessageDto.class),
                typedValue(payload.get("ragOptions"), UniversalRequest.RagOptions.class),
                openApiSource(payload),
                uuidList(payload.get("fileIds")),
                uuidList(payload.get("knowledgePageIds")),
                typedList(payload.get("promptUsages"), PromptUsageDto.class),
                typedList(payload.get("agentMentions"), AgentInvocationDto.class),
                stringValue(payload.get("modelName")),
                InteractionMode.AGENT
        );
    }

    private AgentResult toAgentResult(AgentRuntimeResult result, UUID executionId) {
        String answer = result == null ? "" : result.finalAnswer();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("runtime", true);
        if (executionId != null) {
            details.put("executionId", executionId.toString());
        }
        details.put("finalAnswer", answer);
        details.put("observations", observations(result));
        details.put("trace", result == null ? List.of() : result.trace());

        AgentResult.Status status = answer == null || answer.isBlank()
                ? AgentResult.Status.FAILURE
                : AgentResult.Status.SUCCESS;
        String summary = answer == null || answer.isBlank()
                ? "Agent runtime finished without a final answer."
                : answer;
        return new AgentResult(RUNTIME_AGENT, status, summary, AgentRuntimeImmutableMaps.copyNestedNullableValues(details));
    }

    private List<Map<String, Object>> observations(AgentRuntimeResult result) {
        if (result == null || result.observations().isEmpty()) {
            return List.of();
        }
        return result.observations().stream()
                .map(this::observation)
                .toList();
    }

    private Map<String, Object> observation(AgentRuntimeObservation observation) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("capabilityName", observation.capabilityName());
        details.put("status", observation.status().name());
        details.put("summary", observation.summary());
        details.put("details", observation.details());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private UUID sessionId(AgentContext context) {
        if (context == null) {
            return null;
        }
        if (context.sessionId() != null) {
            return context.sessionId();
        }
        return uuidValue(context.payload().get("sessionId"));
    }

    private OpenApiSourceRequest openApiSource(Map<String, Object> payload) {
        OpenApiSourceRequest source = typedValue(payload.get("openApiSource"), OpenApiSourceRequest.class);
        if (source != null) {
            return source;
        }
        return typedValue(payload.get("source"), OpenApiSourceRequest.class);
    }

    private UUID uuidValue(Object value) {
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof String string && !string.isBlank()) {
            try {
                return UUID.fromString(string.trim());
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }

    private List<UUID> uuidList(Object value) {
        if (!(value instanceof Iterable<?> iterable)) {
            return null;
        }
        List<UUID> values = new ArrayList<>();
        for (Object item : iterable) {
            UUID uuid = uuidValue(item);
            if (uuid != null) {
                values.add(uuid);
            }
        }
        return values.isEmpty() ? null : values;
    }

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String string = value.toString();
        return string.isBlank() ? null : string;
    }

    private <T> T typedValue(Object value, Class<T> type) {
        return type.isInstance(value) ? type.cast(value) : null;
    }

    private <T> List<T> typedList(Object value, Class<T> type) {
        if (!(value instanceof Iterable<?> iterable)) {
            return null;
        }
        List<T> values = new ArrayList<>();
        for (Object item : iterable) {
            if (type.isInstance(item)) {
                values.add(type.cast(item));
            }
        }
        return values.isEmpty() ? null : values;
    }
}
