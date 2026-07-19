package com.svedentsov.qa.assistant.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Stable streaming response. JSON type metadata is configured by the application adapter,
 * keeping this contract independent of serialization libraries.
 */
public sealed interface AssistantStreamEvent {

    record TaskStarted(UUID taskId) implements AssistantStreamEvent {
    }

    record StatusUpdate(String text) implements AssistantStreamEvent {
    }

    record ThinkingThought(String stepName, ThoughtStatus status) implements AssistantStreamEvent {
    }

    enum ThoughtStatus {
        RUNNING,
        COMPLETED
    }

    record Content(String text) implements AssistantStreamEvent {
    }

    record Sources(
            List<AssistantSourceCitation> sources,
            List<AssistantQueryStep> queryFormationHistory,
            String finalPrompt
    ) implements AssistantStreamEvent {
        public Sources {
            sources = immutableNullableList(sources);
            queryFormationHistory = immutableNullableList(queryFormationHistory);
        }
    }

    record WorkflowTrace(
            String event,
            String title,
            String message,
            Map<String, Object> details
    ) implements AssistantStreamEvent {
        public WorkflowTrace(String event, String message, Map<String, Object> details) {
            this(event, null, message, details);
        }

        public WorkflowTrace {
            details = immutableObjectMapOrNull(details);
            title = workflowTraceTitle(title, message, details);
        }
    }

    record Code(String generatedCode, String language, String finalPrompt) implements AssistantStreamEvent {
    }

    record BugAnalysis(Object analysis) implements AssistantStreamEvent {
    }

    record Done(String message, AssistantRuntimeStatus runtimeStatus) implements AssistantStreamEvent {
        public Done(String message) {
            this(message, null);
        }
    }

    record Error(
            String message,
            AssistantErrorCode code,
            boolean retryable,
            String diagnosticReference
    ) implements AssistantStreamEvent {
        public Error {
            message = message == null || message.isBlank() ? "Assistant operation failed." : message.trim();
            code = code == null ? AssistantErrorCode.INTERNAL_FAILURE : code;
            retryable = code.retryable();
            diagnosticReference = diagnosticReference == null ? "" : diagnosticReference.trim();
        }
    }

    record Statistics(
            String model,
            Integer totalTokens,
            Long durationMs,
            Double tokensPerSecond,
            boolean tokenMetricsApplicable
    ) implements AssistantStreamEvent {
    }

    private static <T> List<T> immutableNullableList(List<T> values) {
        return values == null ? null : List.copyOf(values);
    }

    private static Map<String, Object> immutableObjectMapOrNull(Map<String, Object> values) {
        if (values == null) {
            return null;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        values.forEach((key, value) -> snapshot.put(key, immutableJsonValue(value)));
        return Collections.unmodifiableMap(snapshot);
    }

    private static String workflowTraceTitle(String explicitTitle, String message, Map<String, Object> details) {
        String title = textValue(explicitTitle);
        if (title != null) {
            return title;
        }
        title = traceDetailText(details, "title", "summary", "reason");
        if (title != null) {
            return title;
        }
        title = traceNestedDetailText(details, "title", "summary", "reason", "message");
        return title == null ? textValue(message) : title;
    }

    private static String traceDetailText(Map<?, ?> details, String... keys) {
        if (details == null || details.isEmpty()) {
            return null;
        }
        for (String key : keys) {
            String value = textValue(details.get(key));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static String traceNestedDetailText(Map<String, Object> details, String... keys) {
        if (details == null || !(details.get("details") instanceof Map<?, ?> nested)) {
            return null;
        }
        return traceDetailText(nested, keys);
    }

    private static String textValue(Object value) {
        if (value instanceof String string && !string.isBlank()) {
            return string.trim();
        }
        return value instanceof Number || value instanceof Boolean ? value.toString() : null;
    }

    private static Object immutableJsonValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> snapshot = new LinkedHashMap<>();
            map.forEach((key, nestedValue) -> snapshot.put(key, immutableJsonValue(nestedValue)));
            return Collections.unmodifiableMap(snapshot);
        }
        if (value instanceof List<?> list) {
            List<Object> snapshot = new ArrayList<>(list.size());
            list.forEach(item -> snapshot.add(immutableJsonValue(item)));
            return Collections.unmodifiableList(snapshot);
        }
        return value;
    }
}
