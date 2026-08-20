package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;

import java.util.List;
import java.util.Objects;

/**
 * Typed API contracts for one editable raw semantic-task prompt.
 */
public final class PushProfilePromptContracts {

    /**
     * Maximum UTF-8 payload accepted by the prompt codec. The complete
     * encoded artifact stays within 16 KiB after its nine-byte codec header
     * is added.
     */
    public static final int MAX_PROMPT_UTF8_BYTES = 16_375;
    /**
     * Visible evaluator prompts include the linked constructor fields,
     * reviewed examples and any specialised decision table. Four thousand
     * tokens still leave more than sixteen thousand context tokens in the
     * configurable evaluator's pinned 24,576-token window after its output
     * reserve, while allowing a lossless migration from calibrated prompts.
     */
    public static final int PROMPT_TOKEN_BUDGET = 4_096;
    public static final String PROMPT_AAD_VERSION = "push-profile-prompt-aad-v1";
    public static final int PROMPT_ENVELOPE_VERSION = 1;
    public static final int PROMPT_KEY_VERSION = 1;
    public static final String MODEL_BINDING_VERSION = "push-semantic-model-binding-v1";

    private PushProfilePromptContracts() {
    }

    public enum PromptQualityState {
        NEEDS_CHECK,
        DEVELOPMENT_PASSED
    }

    public record PromptLintIssue(
        IssueSeverity severity,
        String code,
        int line,
        int column,
        String message,
        String correction
    ) {

        public PromptLintIssue {
            severity = Objects.requireNonNull(severity, "severity");
            code = required(code, "code", 100);
            if (!code.matches("[A-Z][A-Z0-9_]{0,99}")) {
                throw new IllegalArgumentException("code is invalid");
            }
            if (line < 1 || column < 1) {
                throw new IllegalArgumentException(
                    "Prompt lint location must be positive"
                );
            }
            message = required(message, "message", 500);
            correction = required(correction, "correction", 500);
        }
    }

    public record PromptProtection(
        String safetyEnvelopeVersion,
        String rubricVersion,
        String rubricDigest,
        String outputSchemaVersion,
        String outputSchemaDigest,
        String modelBindingVersion,
        List<String> allowedVariables,
        int maximumUtf8Bytes,
        int tokenBudget,
        List<String> immutableRules
    ) {

        public PromptProtection {
            safetyEnvelopeVersion = required(
                safetyEnvelopeVersion,
                "safetyEnvelopeVersion",
                80
            );
            rubricVersion = required(rubricVersion, "rubricVersion", 80);
            rubricDigest = hash(rubricDigest, "rubricDigest");
            outputSchemaVersion = required(
                outputSchemaVersion,
                "outputSchemaVersion",
                80
            );
            outputSchemaDigest = hash(
                outputSchemaDigest,
                "outputSchemaDigest"
            );
            modelBindingVersion = required(
                modelBindingVersion,
                "modelBindingVersion",
                80
            );
            allowedVariables = List.copyOf(allowedVariables);
            immutableRules = List.copyOf(immutableRules);
            // Persisted immutable versions must remain decodable long enough
            // to create their forward successor. Runtime compatibility is
            // checked separately against the exact current protection.
            if (maximumUtf8Bytes < 1
                || maximumUtf8Bytes > MAX_PROMPT_UTF8_BYTES
                || tokenBudget < 1
                || tokenBudget > PROMPT_TOKEN_BUDGET) {
                throw new IllegalArgumentException(
                    "Prompt protection limits are invalid"
                );
            }
        }
    }

    private static String required(
        String value,
        String field,
        int maximum
    ) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value;
    }

    private static String hash(String value, String field) {
        String normalized = required(value, field, 64);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }
}
