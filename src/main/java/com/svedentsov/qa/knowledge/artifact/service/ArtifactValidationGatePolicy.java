package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.dto.ArtifactValidatorGateProfileDto;

import java.util.Locale;
import java.util.Map;

final class ArtifactValidationGatePolicy {

    static final String DRAFT_PREVIEW = "DRAFT_PREVIEW";
    static final String REVIEW_GATE = "REVIEW_GATE";
    static final String PUBLISH_GATE = "PUBLISH_GATE";
    static final String BLOCKING = "BLOCKING";
    static final String ADVISORY = "ADVISORY";

    private ArtifactValidationGatePolicy() {
    }

    static ArtifactValidatorGateProfileDto profile(String validatorKey, Map<String, Object> ruleConfig, boolean blocking) {
        String validationMode = validationMode(validatorKey, ruleConfig);
        String gateMode = gateMode(ruleConfig, blocking);
        boolean blockingGate = BLOCKING.equals(gateMode);
        boolean publishGate = PUBLISH_GATE.equals(validationMode);
        boolean reviewGate = REVIEW_GATE.equals(validationMode);
        return new ArtifactValidatorGateProfileDto(
                validationMode,
                gateMode,
                !publishGate,
                reviewGate,
                publishGate,
                publishGate,
                blockingGate && DRAFT_PREVIEW.equals(validationMode),
                blockingGate && (DRAFT_PREVIEW.equals(validationMode) || reviewGate),
                blockingGate
        );
    }

    static String validationModeFor(String validatorKey) {
        return validationMode(validatorKey, Map.of());
    }

    private static String validationMode(String validatorKey, Map<String, Object> ruleConfig) {
        Map<String, Object> config = ruleConfig == null ? Map.of() : ruleConfig;
        if (booleanValue(config.get("publishOnly"))) {
            return PUBLISH_GATE;
        }
        if (booleanValue(config.get("reviewGate"))) {
            return REVIEW_GATE;
        }
        String explicit = normalized(firstText(
                config.get("validationMode"),
                config.get("phase"),
                config.get("validationPhase")));
        if (DRAFT_PREVIEW.equals(explicit) || REVIEW_GATE.equals(explicit) || PUBLISH_GATE.equals(explicit)) {
            return explicit;
        }
        String key = validatorKey == null ? "" : validatorKey.toLowerCase(Locale.ROOT);
        if (key.contains("publish-policy")) {
            return PUBLISH_GATE;
        }
        if (key.contains("manual-edit-conflict") || key.contains("open-questions")
                || key.contains("manual") || key.contains("review")) {
            return REVIEW_GATE;
        }
        return DRAFT_PREVIEW;
    }

    private static String gateMode(Map<String, Object> ruleConfig, boolean blocking) {
        String explicit = normalized(firstText(
                ruleConfig == null ? null : ruleConfig.get("gateMode"),
                ruleConfig == null ? null : ruleConfig.get("mode")));
        if (BLOCKING.equals(explicit) || ADVISORY.equals(explicit)) {
            return explicit;
        }
        return blocking ? BLOCKING : ADVISORY;
    }

    private static String firstText(Object... values) {
        if (values == null) {
            return "";
        }
        for (Object value : values) {
            if (value != null && !String.valueOf(value).isBlank()) {
                return String.valueOf(value);
            }
        }
        return "";
    }

    private static String normalized(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private static boolean booleanValue(Object value) {
        if (value instanceof Boolean flag) {
            return flag;
        }
        return value != null && "true".equalsIgnoreCase(String.valueOf(value));
    }
}
