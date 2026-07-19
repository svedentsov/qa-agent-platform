package com.svedentsov.qa.orchestration.runtime.planning;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Типизированные details для ошибок валидации DTO-решения планировщика.
 */
public record AgentRuntimePlannerDecisionRepairDetails(
        String decisionType,
        String target,
        List<String> allowedTargets,
        List<String> allowedTypes,
        List<String> argumentKeys,
        String repairCode,
        Integer answerLength,
        Boolean answerRedacted
) {

    public AgentRuntimePlannerDecisionRepairDetails {
        decisionType = redactNullableText(decisionType);
        target = redactNullableText(target);
        allowedTargets = redactNullableList(allowedTargets);
        allowedTypes = redactNullableList(allowedTypes);
        argumentKeys = redactNullableList(argumentKeys);
        repairCode = redactNullableText(repairCode);
    }

    public static AgentRuntimePlannerDecisionRepairDetails emptyType(List<String> allowedTypes) {
        return new AgentRuntimePlannerDecisionRepairDetails(null, null, null, allowedTypes, null, null, null, null);
    }

    public static AgentRuntimePlannerDecisionRepairDetails finalAnswerMissing(Map<String, Object> arguments) {
        return new AgentRuntimePlannerDecisionRepairDetails(
                "FINAL_ANSWER",
                null,
                null,
                null,
                argumentKeys(arguments),
                null,
                null,
                null
        );
    }

    public static AgentRuntimePlannerDecisionRepairDetails invalidUsedEvidenceManifest(
            Map<String, Object> arguments
    ) {
        return new AgentRuntimePlannerDecisionRepairDetails(
                "FINAL_ANSWER",
                null,
                null,
                null,
                argumentKeys(arguments),
                "INVALID_USED_EVIDENCE_MANIFEST",
                null,
                null
        );
    }

    public static AgentRuntimePlannerDecisionRepairDetails toolCallAsData(String answer) {
        return new AgentRuntimePlannerDecisionRepairDetails(
                "FINAL_ANSWER",
                null,
                null,
                null,
                null,
                "TOOL_CALL_AS_DATA",
                answer == null ? 0 : answer.length(),
                true
        );
    }

    public static AgentRuntimePlannerDecisionRepairDetails unknownTarget(
            String decisionType,
            String target,
            List<String> allowedTargets
    ) {
        return new AgentRuntimePlannerDecisionRepairDetails(
                decisionType,
                target == null ? "" : target,
                allowedTargets,
                null,
                null,
                null,
                null,
                null
        );
    }

    public static AgentRuntimePlannerDecisionRepairDetails unknownDecisionType(String rawType, List<String> allowedTypes) {
        return new AgentRuntimePlannerDecisionRepairDetails(
                rawType == null ? "" : rawType,
                null,
                null,
                allowedTypes,
                null,
                null,
                null,
                null
        );
    }

    public static AgentRuntimePlannerDecisionRepairDetails typeFieldContainsTarget(
            String rawType,
            List<String> allowedTypes
    ) {
        return new AgentRuntimePlannerDecisionRepairDetails(
                rawType == null ? "" : rawType,
                rawType == null ? "" : rawType,
                null,
                allowedTypes,
                null,
                "TARGET_IN_TYPE_FIELD",
                null,
                null
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "decisionType", decisionType);
        putIfPresent(details, "target", target);
        putIfPresent(details, "allowedTargets", allowedTargets);
        putIfPresent(details, "allowedTypes", allowedTypes);
        putIfPresent(details, "argumentKeys", argumentKeys);
        putIfPresent(details, "repairCode", repairCode);
        putIfPresent(details, "answerLength", answerLength);
        putIfPresent(details, "answerRedacted", answerRedacted);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static List<String> argumentKeys(Map<String, Object> arguments) {
        return arguments == null ? List.of() : arguments.keySet().stream().sorted().toList();
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    private static List<String> redactNullableList(List<String> values) {
        return values == null ? null : values.stream()
                .map(AgentRuntimePlannerDecisionRepairDetails::redactNullableText)
                .toList();
    }

    private static String redactNullableText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}

