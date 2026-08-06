package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .RawPromptSlot;

import java.util.Objects;

/** Generic lint contract for an evaluator-owned prompt slot. */
public final class PushEvaluatorPromptLintContracts {

    private PushEvaluatorPromptLintContracts() {
    }

    /**
     * Keeps the persisted and API JSON shape stable:
     * slot, severity, code, line, column, message, correction.
     */
    @JsonPropertyOrder({
            "slot", "severity", "code", "line", "column",
            "message", "correction"
    })
    public record EvaluatorPromptSlotLintIssue(
            RawPromptSlot slot,
            IssueSeverity severity,
            String code,
            int line,
            int column,
            String message,
            String correction
    ) {

        public EvaluatorPromptSlotLintIssue {
            slot = Objects.requireNonNull(slot, "slot");
            severity = Objects.requireNonNull(severity, "severity");
            code = machineCode(code, "code");
            if (line < 1 || column < 1) {
                throw new IllegalArgumentException(
                        "Prompt lint location must be positive"
                );
            }
            message = bounded(message, "message", 500);
            correction = bounded(correction, "correction", 500);
        }
    }

    private static String machineCode(String value, String field) {
        String normalized = bounded(value, field, 100);
        if (!normalized.matches("[A-Z][A-Z0-9_]{0,99}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String bounded(
            String value,
            String field,
            int maximum
    ) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value;
    }
}
