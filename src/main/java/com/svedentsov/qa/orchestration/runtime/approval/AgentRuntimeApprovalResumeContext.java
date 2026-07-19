package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированное представление persisted JSON-контекста для возобновления approval-gated действия.
 */
final record AgentRuntimeApprovalResumeContext(
        Map<String, Object> context,
        Map<String, Object> resume
) {

    private static final String RESUME_KEY = "resume";
    private static final String SIDE_EFFECT_CHECKPOINT_KEY = "sideEffectCheckpoint";

    static AgentRuntimeApprovalResumeContext from(Map<String, Object> context) {
        Map<String, Object> root = AgentRuntimeApprovalContextValues.mapValue(context);
        Map<String, Object> resume = AgentRuntimeApprovalContextValues.mapValue(root.get(RESUME_KEY));
        return new AgentRuntimeApprovalResumeContext(root, resume.isEmpty() ? root : resume);
    }

    AgentRuntimeDecision decision() {
        AgentRuntimeDecisionType decisionType = requiredEnumValue(
                AgentRuntimeDecisionType.class,
                value("decisionType"),
                "В контексте возобновления отсутствует тип решения"
        );
        return new AgentRuntimeDecision(
                decisionType,
                value("target"),
                resumeMap("arguments"),
                value("rationale")
        );
    }

    CapabilityProfile profile() {
        return resumeEnumValue(CapabilityProfile.class, "profile", CapabilityProfile.AGENT);
    }

    InteractionMode mode() {
        return resumeEnumValue(InteractionMode.class, "mode", InteractionMode.AGENT);
    }

    InteractionMode strictAgentMode() {
        String value = resumeValue("mode");
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Approval resume is missing its persisted interaction mode.");
        }
        InteractionMode mode;
        try {
            mode = InteractionMode.valueOf(value.trim());
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Approval resume contains an invalid interaction mode.", error);
        }
        if (mode != InteractionMode.AGENT) {
            throw new IllegalArgumentException("Only AGENT-mode actions can be resumed through runtime approval.");
        }
        return mode;
    }

    AgentCapabilityType capabilityTypeOr(AgentCapabilityType defaultValue) {
        return enumValue(AgentCapabilityType.class, value("capabilityType"), defaultValue);
    }

    UUID uuidValue(String key) {
        String value = value(key);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    UUID strictUuidValue(String key) {
        String value = value(key);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Поле контекста возобновления '" + key + "' должно быть UUID.", error);
        }
    }

    boolean resumeBoolean(String key, boolean defaultValue) {
        Object value = resumeRaw(key);
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String string && !string.isBlank()) {
            return Boolean.parseBoolean(string);
        }
        return defaultValue;
    }

    String value(String key) {
        return AgentRuntimeApprovalContextValues.firstNonBlank(resumeValue(key), contextValue(key));
    }

    String resumeValue(String key) {
        return AgentRuntimeApprovalContextValues.stringValue(resume.get(key));
    }

    Object resumeRaw(String key) {
        return resume.get(key);
    }

    Map<String, Object> resumeMap(String key) {
        return AgentRuntimeApprovalContextValues.mapValue(resume.get(key));
    }

    List<String> resumeStringList(String key) {
        Object value = resume.get(key);
        if (value instanceof List<?> list) {
            return list.stream()
                    .filter(item -> item != null)
                    .map(String::valueOf)
                    .filter(item -> !item.isBlank())
                    .toList();
        }
        return List.of();
    }

    Map<String, Object> sideEffectCheckpoint() {
        Map<String, Object> checkpoint = resumeMap(SIDE_EFFECT_CHECKPOINT_KEY);
        if (!checkpoint.isEmpty()) {
            return checkpoint;
        }
        return AgentRuntimeApprovalContextValues.mapValue(context.get(SIDE_EFFECT_CHECKPOINT_KEY));
    }

    private String contextValue(String key) {
        return AgentRuntimeApprovalContextValues.stringValue(context.get(key));
    }

    private <T extends Enum<T>> T resumeEnumValue(Class<T> type, String key, T defaultValue) {
        return enumValue(type, resumeValue(key), defaultValue);
    }

    private <T extends Enum<T>> T requiredEnumValue(Class<T> type, String value, String message) {
        T result = enumValue(type, value, null);
        if (result == null) {
            throw new IllegalArgumentException(message);
        }
        return result;
    }

    private <T extends Enum<T>> T enumValue(Class<T> type, String value, T defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Enum.valueOf(type, value.trim());
        } catch (IllegalArgumentException ignored) {
            return defaultValue;
        }
    }
}
