package com.svedentsov.qa.orchestration.stream;

import com.svedentsov.qa.assistant.contract.AssistantError;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.shared.privacy.SensitiveValueRedactor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds a bounded operator diagnostic without persisting prompts, answers,
 * request payloads or arbitrary exception objects.
 */
public final class AssistantFailureDiagnosticCapture {

    private static final int MAX_MESSAGE_LENGTH = 2_000;
    private static final int MAX_STACK_FRAMES = 48;
    private static final int MAX_CAUSE_DEPTH = 8;

    private AssistantFailureDiagnosticCapture() {
    }

    public static Map<String, Object> captured(
            Throwable failure,
            AssistantTurnRequest request,
            AssistantStreamEvent.Error publicError
    ) {
        return captured(failure, request == null ? null : request.mode(), publicError);
    }

    public static Map<String, Object> captured(
            Throwable failure,
            AssistantInteractionMode mode,
            AssistantStreamEvent.Error publicError
    ) {
        Throwable effective = failure == null ? new IllegalStateException("unknown assistant failure") : failure;
        Throwable root = rootCause(effective);
        Map<String, Object> result = base(
                publicError == null ? null : publicError.code().name(),
                publicError == null ? null : publicError.message(),
                publicError != null && publicError.retryable(),
                mode,
                true,
                "CAPTURED"
        );
        SourceResolutionException sourceFailure = find(effective, SourceResolutionException.class);
        if (sourceFailure != null) {
            result.put("failureCode", sourceFailure.internalCode().name());
            if (sourceFailure.sourceId() != null) {
                result.put("sourceReference", maskedSourceReference(sourceFailure.sourceId().toString()));
            }
        }
        result.put("failureType", typeName(effective));
        result.put("rootCauseType", typeName(root));
        putText(result, "failureMessage", effective.getMessage());
        putText(result, "rootCauseMessage", root.getMessage());
        String origin = origin(root);
        if (origin != null) {
            result.put("failureOrigin", origin);
        }
        result.put("stackFrames", stackFrames(effective));
        result.put("causeChain", causeChain(effective));
        return Map.copyOf(result);
    }

    public static Map<String, Object> unavailable(
            AssistantError error,
            AssistantInteractionMode mode,
            String captureStatus
    ) {
        return Map.copyOf(base(
                error == null || error.code() == null ? null : error.code().name(),
                error == null ? null : error.safeMessage(),
                error != null && error.code() != null && error.code().retryable(),
                mode,
                false,
                captureStatus == null || captureStatus.isBlank()
                        ? "SOURCE_DID_NOT_CAPTURE_THROWABLE"
                        : captureStatus.trim()
        ));
    }

    private static Map<String, Object> base(
            String errorCode,
            String safeMessage,
            boolean retryable,
            AssistantInteractionMode mode,
            boolean diagnosticAvailable,
            String captureStatus
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("component", "assistant-event-stream");
        result.put("diagnosticAvailable", diagnosticAvailable);
        result.put("captureStatus", captureStatus);
        result.put("retryable", retryable);
        if (errorCode != null && !errorCode.isBlank()) {
            result.put("errorCode", bounded(errorCode.trim(), 160));
        }
        putText(result, "safeMessage", safeMessage);
        if (mode != null) {
            result.put("interactionMode", mode.name());
        }
        return result;
    }

    private static List<Map<String, Object>> causeChain(Throwable failure) {
        List<Map<String, Object>> result = new ArrayList<>();
        Throwable current = failure;
        int depth = 0;
        while (current != null && depth++ < MAX_CAUSE_DEPTH) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("type", typeName(current));
            String message = safeText(current.getMessage());
            if (message != null) {
                item.put("message", message);
            }
            String origin = origin(current);
            if (origin != null) {
                item.put("origin", origin);
            }
            result.add(Map.copyOf(item));
            if (current.getCause() == null || current.getCause() == current) {
                break;
            }
            current = current.getCause();
        }
        return List.copyOf(result);
    }

    private static List<String> stackFrames(Throwable failure) {
        StackTraceElement[] source = failure == null ? new StackTraceElement[0] : failure.getStackTrace();
        List<String> result = new ArrayList<>(Math.min(source.length, MAX_STACK_FRAMES));
        for (StackTraceElement frame : source) {
            if (frame == null) {
                continue;
            }
            result.add(bounded(frame.toString(), 1_000));
            if (result.size() >= MAX_STACK_FRAMES) {
                break;
            }
        }
        return List.copyOf(result);
    }

    private static String origin(Throwable failure) {
        if (failure == null) {
            return null;
        }
        StackTraceElement fallback = null;
        for (StackTraceElement frame : failure.getStackTrace()) {
            if (frame == null) {
                continue;
            }
            if (fallback == null) {
                fallback = frame;
            }
            if (frame.getClassName().startsWith("com.svedentsov.qa.")) {
                return bounded(frame.toString(), 1_000);
            }
        }
        return fallback == null ? null : bounded(fallback.toString(), 1_000);
    }

    private static Throwable rootCause(Throwable failure) {
        Throwable current = failure;
        int depth = 0;
        while (current.getCause() != null && current.getCause() != current && depth++ < MAX_CAUSE_DEPTH) {
            current = current.getCause();
        }
        return current;
    }

    private static <T extends Throwable> T find(Throwable failure, Class<T> type) {
        Throwable current = failure;
        int depth = 0;
        while (current != null && depth++ < MAX_CAUSE_DEPTH) {
            if (type.isInstance(current)) {
                return type.cast(current);
            }
            if (current.getCause() == current) {
                break;
            }
            current = current.getCause();
        }
        return null;
    }

    private static String typeName(Throwable failure) {
        return failure == null ? "java.lang.Throwable" : bounded(failure.getClass().getName(), 512);
    }

    private static void putText(Map<String, Object> target, String key, String value) {
        String safe = safeText(value);
        if (safe != null) {
            target.put(key, safe);
        }
    }

    private static String safeText(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String withoutControls = value.replaceAll("[\\u0000-\\u001F\\u007F]+", " ").trim();
        String redacted = SensitiveValueRedactor.redactText(withoutControls);
        return redacted.isBlank() ? null : bounded(redacted, MAX_MESSAGE_LENGTH);
    }

    private static String bounded(String value, int maximum) {
        return value.length() <= maximum ? value : value.substring(0, maximum);
    }

    private static String maskedSourceReference(String sourceId) {
        String normalized = sourceId == null ? "" : sourceId.trim();
        if (normalized.length() <= 14) {
            return "[masked]";
        }
        return normalized.substring(0, 8) + "-…" + normalized.substring(normalized.length() - 6);
    }
}
