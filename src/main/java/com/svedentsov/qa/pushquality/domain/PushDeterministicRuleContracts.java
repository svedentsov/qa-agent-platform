package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class PushDeterministicRuleContracts {

    private PushDeterministicRuleContracts() {
    }

    public enum Severity {
        INFO,
        LOW,
        MEDIUM,
        HIGH,
        CRITICAL
    }

    public enum ContentField {
        TITLE,
        DESCRIPTION,
        ROW
    }

    public record RuleContext(
        UUID projectId,
        UUID runId,
        UUID rowId,
        UUID originRowId,
        int rowNumber,
        String userIdHmac,
        NormalizedContent content
    ) {

        public RuleContext {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(originRowId, "originRowId");
            if (rowNumber < 1) {
                throw new IllegalArgumentException("rowNumber must be positive");
            }
            if (userIdHmac != null && !userIdHmac.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("userIdHmac must be a SHA-256 HMAC");
            }
            Objects.requireNonNull(content, "content");
        }

        @Override
        public String toString() {
            return "RuleContext[projectId=" + projectId
                + ", runId=" + runId
                + ", rowId=" + rowId
                + ", originRowId=" + originRowId
                + ", rowNumber=" + rowNumber
                + ", userIdHmac=[REDACTED]"
                + ", content=[REDACTED_PUSH_CONTENT]"
                + "]";
        }
    }

    public record RuleEvidence(
        ContentField field,
        int startCodePoint,
        int endCodePoint,
        String excerptHash
    ) {

        public RuleEvidence {
            Objects.requireNonNull(field, "field");
            if (startCodePoint < 0 || endCodePoint < startCodePoint) {
                throw new IllegalArgumentException("invalid evidence range");
            }
            if (excerptHash == null || !excerptHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("excerptHash must be SHA-256");
            }
        }
    }

    public record RuleFinding(
        String ruleCode,
        String ruleVersion,
        Severity severity,
        boolean hardGate,
        boolean requiresHumanReview,
        List<RuleEvidence> evidence,
        Map<String, Object> details
    ) {

        public RuleFinding {
            ruleCode = code(ruleCode, "ruleCode");
            ruleVersion = version(ruleVersion, "ruleVersion");
            Objects.requireNonNull(severity, "severity");
            evidence = List.copyOf(evidence == null ? List.of() : evidence);
            details = Map.copyOf(details == null ? Map.of() : details);
            if (hardGate && evidence.isEmpty()) {
                throw new IllegalArgumentException(
                    "hard-gate finding requires exact evidence"
                );
            }
        }
    }

    public interface PushDeterministicRule {

        String code();

        String version();

        int order();

        List<RuleFinding> evaluate(RuleContext context);
    }

    private static String code(String value, String name) {
        if (value == null || !value.matches("[A-Z][A-Z0-9_]{1,79}")) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return value;
    }

    private static String version(String value, String name) {
        if (value == null || value.isBlank() || value.length() > 80) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return value.trim();
    }

    private static String bounded(String value, String name) {
        if (value == null || value.isBlank() || value.trim().length() > 80) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return value.trim();
    }

    private static void positive(Integer value, String name) {
        if (value != null && value < 1) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
