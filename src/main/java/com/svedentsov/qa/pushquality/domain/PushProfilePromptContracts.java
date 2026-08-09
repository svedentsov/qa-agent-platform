package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Typed API contracts for one editable raw semantic-task prompt. */
public final class PushProfilePromptContracts {

    public static final int MAX_PROMPT_CHARACTERS = 4_000;
    public static final int MAX_PROMPT_BYTES = 16_384;
    public static final int PROMPT_TOKEN_BUDGET = 1_000;
    public static final String PROMPT_AAD_VERSION =
            "push-profile-prompt-aad-v1";
    public static final int PROMPT_ENVELOPE_VERSION = 1;
    public static final int PROMPT_KEY_VERSION = 1;
    public static final String MODEL_BINDING_VERSION =
            "push-semantic-model-binding-v1";
    public static final String BUILT_IN_PROMPT_VERSION =
            "push-semantic-built-in-prompt-v1";
    public static final String BUILT_IN_PROMPT_VERSION_V2 =
            "push-semantic-built-in-prompt-v2";
    public static final String BUILT_IN_PROMPT_VERSION_V3 =
            "push-semantic-built-in-prompt-v3";

    private PushProfilePromptContracts() {
    }

    public enum PromptSource {
        BUILT_IN,
        DRAFT_VERSION,
        EVALUATOR_VERSION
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
            int maximumCharacters,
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
            if (maximumCharacters != MAX_PROMPT_CHARACTERS
                    || tokenBudget != PROMPT_TOKEN_BUDGET) {
                throw new IllegalArgumentException(
                        "Prompt protection limits are invalid"
                );
            }
        }
    }

    public record PromptBaseline(
            UUID publishedProfileId,
            PromptSource source,
            UUID promptVersionId,
            Integer promptVersion,
            String builtInVersion,
            String promptText,
            String promptDigest
    ) {

        public PromptBaseline {
            source = Objects.requireNonNull(source, "source");
            promptText = required(
                    promptText,
                    "promptText",
                    MAX_PROMPT_CHARACTERS
            );
            promptDigest = hash(promptDigest, "promptDigest");
            if (source == PromptSource.BUILT_IN) {
                if (promptVersionId != null || promptVersion != null) {
                    throw new IllegalArgumentException(
                            "Built-in baseline cannot reference a prompt version"
                    );
                }
                builtInVersion = required(
                        builtInVersion,
                        "builtInVersion",
                        80
                );
            } else {
                Objects.requireNonNull(
                        publishedProfileId,
                        "publishedProfileId"
                );
                Objects.requireNonNull(promptVersionId, "promptVersionId");
                if (promptVersion == null || promptVersion < 1) {
                    throw new IllegalArgumentException(
                            "Published prompt version is invalid"
                    );
                }
                if (builtInVersion != null) {
                    throw new IllegalArgumentException(
                            "Versioned baseline cannot be built-in"
                    );
                }
            }
        }
    }

    public record PromptDraftView(
            UUID draftId,
            UUID profileFamilyId,
            SemanticTaskType taskType,
            long draftRevision,
            UUID promptVersionId,
            Integer promptVersion,
            UUID basePromptVersionId,
            PromptSource source,
            String promptText,
            String promptDigest,
            PromptQualityState qualityState,
            List<PromptLintIssue> lintIssues,
            PromptProtection protection,
            PromptBaseline baseline,
            String compiledPrompt,
            String updatedBy,
            Instant updatedAt
    ) {

        public PromptDraftView {
            Objects.requireNonNull(draftId, "draftId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            taskType = Objects.requireNonNull(taskType, "taskType");
            if (draftRevision < 1) {
                throw new IllegalArgumentException(
                        "Draft revision must be positive"
                );
            }
            if ((promptVersionId == null) != (promptVersion == null)) {
                throw new IllegalArgumentException(
                        "Prompt version identity is incomplete"
                );
            }
            if (promptVersion != null && promptVersion < 1) {
                throw new IllegalArgumentException(
                        "Prompt version must be positive"
                );
            }
            source = Objects.requireNonNull(source, "source");
            promptText = required(
                    promptText,
                    "promptText",
                    MAX_PROMPT_CHARACTERS
            );
            promptDigest = hash(promptDigest, "promptDigest");
            qualityState = Objects.requireNonNull(
                    qualityState,
                    "qualityState"
            );
            lintIssues = List.copyOf(lintIssues);
            protection = Objects.requireNonNull(protection, "protection");
            baseline = Objects.requireNonNull(baseline, "baseline");
            compiledPrompt = required(
                    compiledPrompt,
                    "compiledPrompt",
                    32_768
            );
            updatedBy = required(updatedBy, "updatedBy", 255);
            updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        }

        @JsonIgnore
        public String etag() {
            return "\"push-profile-draft-" + draftRevision + "\"";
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
