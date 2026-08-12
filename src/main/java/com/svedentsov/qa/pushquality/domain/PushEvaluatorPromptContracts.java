package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Project-scoped evaluator-owned prompt contracts.
 *
 * <p>A profile may pin an exact evaluator version, but never owns or mutates
 * the prompt material represented here.</p>
 */
public final class PushEvaluatorPromptContracts {

    public static final String CONTRACT_VERSION = "push-evaluator-prompt-contract-v2";
    private static final Pattern RULE_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{1,119}"
    );
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    private PushEvaluatorPromptContracts() {
    }

    public enum ModelBindingMode {
        PROJECT_DEFAULT,
        PINNED
    }

    public enum EvaluatorPromptSource {
        PACKAGED_BUILT_IN,
        STORED_VERSION
    }

    /**
     * Stable pointers used by the prompt editor; profile publications pin IDs.
     */
    public enum PromptVersionLabel {
        LATEST,
        PRODUCTION
    }

    /**
     * The execution mechanism is data owned by an evaluator version.
     */
    public enum ExecutionMechanism {
        LLM,
        DETERMINISTIC
    }

    /**
     * Explicit result used when one evaluator cannot be executed.
     */
    public enum FailureAction {
        MARK_FAILED,
        REVIEW,
        ABSTAIN
    }

    /**
     * Safe sources that a saved evaluator version may bind to its prompt.
     */
    public enum InputSource {
        TITLE,
        DESCRIPTION,
        LOCALE,
        CAMPAIGN_TYPE,
        PROJECT_REFERENCE
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record InputVariable(
        String name,
        InputSource source,
        boolean required,
        ReferenceType referenceType,
        UUID referenceVersionId
    ) {
        public InputVariable {
            name = bounded(name, "name", 64);
            if (!name.matches("[a-z][a-z0-9_]{0,63}")) {
                throw new IllegalArgumentException(
                    "Evaluator input variable name is invalid"
                );
            }
            source = Objects.requireNonNull(source, "source");
            if (source == InputSource.PROJECT_REFERENCE) {
                referenceType = Objects.requireNonNull(
                    referenceType,
                    "referenceType"
                );
                referenceVersionId = Objects.requireNonNull(
                    referenceVersionId,
                    "referenceVersionId"
                );
                if (!PushProjectDictionaryContracts.isDictionaryType(
                    referenceType
                )) {
                    throw new IllegalArgumentException(
                        "Evaluator project reference type is invalid"
                    );
                }
            } else if (referenceType != null || referenceVersionId != null) {
                throw new IllegalArgumentException(
                    "Only a project reference input may pin a dictionary"
                );
            }
        }

        public InputVariable(
            String name,
            InputSource source,
            boolean required
        ) {
            this(name, source, required, null, null);
        }
    }

    public record OutputConfiguration(
        String schemaVersion,
        Set<String> allowedOutcomes,
        boolean evidenceRequired
    ) {
        public OutputConfiguration {
            schemaVersion = bounded(
                schemaVersion,
                "schemaVersion",
                80
            );
            allowedOutcomes = Set.copyOf(Objects.requireNonNull(
                allowedOutcomes,
                "allowedOutcomes"
            ));
            if (allowedOutcomes.isEmpty()
                || allowedOutcomes.stream().anyMatch(value ->
                value == null
                    || !value.matches("[A-Z][A-Z0-9_]{0,63}"))
                || !Set.of(
                "COMPLIANT",
                "MINOR_DEVIATION",
                "MAJOR_DEVIATION",
                "VIOLATION",
                "REVIEW",
                "ABSTAIN"
            ).containsAll(allowedOutcomes)) {
                throw new IllegalArgumentException(
                    "Evaluator output outcomes are invalid"
                );
            }
        }
    }

    /**
     * Complete non-executable configuration pinned to one immutable evaluator
     * version. The prompt text remains the visible {@code promptTemplate}; no
     * additional hidden system or user prompt is part of this configuration.
     */
    public record RuntimeConfiguration(
        String configurationVersion,
        ExecutionMechanism mechanism,
        List<InputVariable> inputs,
        OutputConfiguration output,
        FailureAction failureAction
    ) {
        public static final String VERSION = "push-configurable-evaluator-runtime-v1";
        public static final RuntimeConfiguration DEFAULT_LLM =
            new RuntimeConfiguration(
                VERSION,
                ExecutionMechanism.LLM,
                List.of(
                    new InputVariable(
                        "title", InputSource.TITLE, true
                    ),
                    new InputVariable(
                        "description",
                        InputSource.DESCRIPTION,
                        true
                    ),
                    new InputVariable(
                        "locale", InputSource.LOCALE, true
                    ),
                    new InputVariable(
                        "campaign_type",
                        InputSource.CAMPAIGN_TYPE,
                        false
                    )
                ),
                new OutputConfiguration(
                    "configurable-evaluator-v1",
                    Set.of(
                        "COMPLIANT",
                        "MINOR_DEVIATION",
                        "MAJOR_DEVIATION",
                        "VIOLATION",
                        "REVIEW",
                        "ABSTAIN"
                    ),
                    true
                ),
                FailureAction.MARK_FAILED
            );
        public static final RuntimeConfiguration DEFAULT_DETERMINISTIC =
            new RuntimeConfiguration(
                VERSION,
                ExecutionMechanism.DETERMINISTIC,
                DEFAULT_LLM.inputs(),
                DEFAULT_LLM.output(),
                FailureAction.MARK_FAILED
            );

        public RuntimeConfiguration {
            if (!VERSION.equals(configurationVersion)) {
                throw new IllegalArgumentException(
                    "Evaluator runtime configuration version is unsupported"
                );
            }
            mechanism = Objects.requireNonNull(mechanism, "mechanism");
            inputs = List.copyOf(Objects.requireNonNull(inputs, "inputs"));
            if (inputs.isEmpty()
                || inputs.stream().map(InputVariable::name).distinct()
                .count() != inputs.size()) {
                throw new IllegalArgumentException(
                    "Evaluator input variables must be non-empty and unique"
                );
            }
            output = Objects.requireNonNull(output, "output");
            failureAction = Objects.requireNonNull(
                failureAction,
                "failureAction"
            );
            if (failureAction == FailureAction.REVIEW
                && !output.allowedOutcomes().contains("REVIEW")
                || failureAction == FailureAction.ABSTAIN
                && !output.allowedOutcomes().contains("ABSTAIN")) {
                throw new IllegalArgumentException(
                    "Evaluator failure action must be an allowed outcome"
                );
            }
        }

        public Map<String, InputSource> inputSources() {
            return inputs.stream().collect(java.util.stream.Collectors
                .toUnmodifiableMap(InputVariable::name, InputVariable::source));
        }
    }

    /**
     * Safe, versioned subset of model generation parameters.
     */
    public record ModelConfiguration(
        BigDecimal temperature,
        int maxOutputTokens
    ) {

        public static final ModelConfiguration DEFAULT =
            new ModelConfiguration(BigDecimal.ZERO, 4_096);

        public ModelConfiguration {
            temperature = Objects.requireNonNull(
                temperature,
                "temperature"
            ).stripTrailingZeros();
            if (temperature.compareTo(BigDecimal.ZERO) < 0
                || temperature.compareTo(BigDecimal.valueOf(2)) > 0) {
                throw new IllegalArgumentException(
                    "temperature must be between 0 and 2"
                );
            }
            if (maxOutputTokens < 64 || maxOutputTokens > 16_384) {
                throw new IllegalArgumentException(
                    "maxOutputTokens must be between 64 and 16384"
                );
            }
        }
    }

    /**
     * Optional model pin is part of evaluator-version identity.
     */
    public record ModelBinding(
        ModelBindingMode mode,
        String modelRef,
        String bindingVersion
    ) {

        public ModelBinding {
            mode = Objects.requireNonNull(mode, "mode");
            bindingVersion = bounded(
                bindingVersion,
                "bindingVersion",
                80
            );
            if (mode == ModelBindingMode.PROJECT_DEFAULT) {
                if (modelRef != null) {
                    throw new IllegalArgumentException(
                        "Project-default model binding cannot pin a model"
                    );
                }
            } else {
                modelRef = bounded(modelRef, "modelRef", 200);
            }
        }
    }

    /**
     * Safe history row; raw prompt material is deliberately absent.
     */
    public record EvaluatorPromptVersionSummary(
        UUID evaluatorVersionId,
        int version,
        UUID baseVersionId,
        UUID sourceTemplateVersionId,
        String promptDigest,
        PromptQualityState qualityState,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration,
        Set<PromptVersionLabel> labels,
        boolean current,
        String createdBy,
        Instant createdAt
    ) {

        public EvaluatorPromptVersionSummary {
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            positive(version, "version");
            promptDigest = hash(promptDigest, "promptDigest");
            qualityState = Objects.requireNonNull(
                qualityState,
                "qualityState"
            );
            modelBinding = Objects.requireNonNull(
                modelBinding,
                "modelBinding"
            );
            modelConfiguration = Objects.requireNonNull(
                modelConfiguration,
                "modelConfiguration"
            );
            labels = Set.copyOf(Objects.requireNonNull(labels, "labels"));
            if (current != labels.contains(PromptVersionLabel.LATEST)) {
                throw new IllegalArgumentException(
                    "LATEST label and current flag must match"
                );
            }
            createdBy = bounded(createdBy, "createdBy", 255);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }

        public EvaluatorPromptVersionSummary(
            UUID evaluatorVersionId,
            int version,
            UUID baseVersionId,
            String promptDigest,
            PromptQualityState qualityState,
            ModelBinding modelBinding,
            ModelConfiguration modelConfiguration,
            Set<PromptVersionLabel> labels,
            boolean current,
            String createdBy,
            Instant createdAt
        ) {
            this(
                evaluatorVersionId, version, baseVersionId, null,
                promptDigest, qualityState, modelBinding,
                modelConfiguration, labels, current, createdBy, createdAt
            );
        }

        public EvaluatorPromptVersionSummary(
            UUID evaluatorVersionId,
            int version,
            UUID baseVersionId,
            String promptDigest,
            PromptQualityState qualityState,
            ModelBinding modelBinding,
            boolean current,
            String createdBy,
            Instant createdAt
        ) {
            this(
                evaluatorVersionId, version, baseVersionId, null,
                promptDigest, qualityState, modelBinding,
                ModelConfiguration.DEFAULT,
                current ? Set.of(
                    PromptVersionLabel.LATEST,
                    PromptVersionLabel.PRODUCTION
                ) : Set.of(), current, createdBy, createdAt
            );
        }
    }

    /**
     * Current or historical exact evaluator prompt version.
     *
     * <p>The ETag fences the mutable definition pointer. Saving edited text
     * creates another immutable version and increments that revision.</p>
     */
    public record EvaluatorPromptVersionView(
        String contractVersion,
        UUID projectId,
        String evaluatorCode,
        String familyCode,
        SemanticTaskType taskType,
        long definitionRevision,
        UUID evaluatorVersionId,
        int version,
        UUID baseVersionId,
        UUID sourceTemplateVersionId,
        EvaluatorPromptSource source,
        String builtInVersion,
        String promptTemplate,
        String promptDigest,
        PromptQualityState qualityState,
        List<EvaluatorPromptSlotLintIssue> lintIssues,
        PromptProtection protection,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        Set<PromptVersionLabel> labels,
        boolean current,
        String createdBy,
        Instant createdAt
    ) {

        public EvaluatorPromptVersionView {
            contractVersion = bounded(
                contractVersion,
                "contractVersion",
                80
            );
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                    "Evaluator prompt contract version is unsupported"
                );
            }
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = PushEvaluatorPromptContracts.evaluatorCode(
                evaluatorCode
            );
            familyCode = bounded(familyCode, "familyCode", 80)
                .toUpperCase(java.util.Locale.ROOT);
            if (!familyCode.matches("[A-Z][A-Z0-9_]{1,79}")) {
                throw new IllegalArgumentException(
                    "Evaluator prompt family is invalid"
                );
            }
            taskType = Objects.requireNonNull(taskType, "taskType");
            positive(definitionRevision, "definitionRevision");
            Objects.requireNonNull(
                evaluatorVersionId,
                "evaluatorVersionId"
            );
            positive(version, "version");
            source = Objects.requireNonNull(source, "source");
            if (source == EvaluatorPromptSource.PACKAGED_BUILT_IN) {
                builtInVersion = bounded(
                    builtInVersion,
                    "builtInVersion",
                    80
                );
                if (baseVersionId != null || version != 1) {
                    throw new IllegalArgumentException(
                        "Built-in evaluator prompt must be version one"
                    );
                }
            } else if (builtInVersion != null) {
                throw new IllegalArgumentException(
                    "Stored evaluator prompt cannot declare built-in version"
                );
            }
            promptTemplate = bounded(
                promptTemplate,
                "promptTemplate",
                4_000
            );
            promptDigest = hash(promptDigest, "promptDigest");
            qualityState = Objects.requireNonNull(
                qualityState,
                "qualityState"
            );
            lintIssues = List.copyOf(Objects.requireNonNull(
                lintIssues,
                "lintIssues"
            ));
            protection = Objects.requireNonNull(protection, "protection");
            modelBinding = Objects.requireNonNull(
                modelBinding,
                "modelBinding"
            );
            modelConfiguration = Objects.requireNonNull(
                modelConfiguration,
                "modelConfiguration"
            );
            runtimeConfiguration = Objects.requireNonNull(
                runtimeConfiguration,
                "runtimeConfiguration"
            );
            labels = Set.copyOf(Objects.requireNonNull(labels, "labels"));
            if (current != labels.contains(PromptVersionLabel.LATEST)) {
                throw new IllegalArgumentException(
                    "LATEST label and current flag must match"
                );
            }
            createdBy = bounded(createdBy, "createdBy", 255);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }

        public EvaluatorPromptVersionView(
            String contractVersion,
            UUID projectId,
            String evaluatorCode,
            String familyCode,
            SemanticTaskType taskType,
            long definitionRevision,
            UUID evaluatorVersionId,
            int version,
            UUID baseVersionId,
            EvaluatorPromptSource source,
            String builtInVersion,
            String promptTemplate,
            String promptDigest,
            PromptQualityState qualityState,
            List<EvaluatorPromptSlotLintIssue> lintIssues,
            PromptProtection protection,
            ModelBinding modelBinding,
            ModelConfiguration modelConfiguration,
            RuntimeConfiguration runtimeConfiguration,
            Set<PromptVersionLabel> labels,
            boolean current,
            String createdBy,
            Instant createdAt
        ) {
            this(
                contractVersion, projectId, evaluatorCode, familyCode,
                taskType, definitionRevision, evaluatorVersionId, version,
                baseVersionId, null, source, builtInVersion,
                promptTemplate, promptDigest, qualityState, lintIssues,
                protection, modelBinding, modelConfiguration,
                runtimeConfiguration, labels, current, createdBy, createdAt
            );
        }

        public EvaluatorPromptVersionView(
            String contractVersion,
            UUID projectId,
            String evaluatorCode,
            String familyCode,
            SemanticTaskType taskType,
            long definitionRevision,
            UUID evaluatorVersionId,
            int version,
            UUID baseVersionId,
            EvaluatorPromptSource source,
            String builtInVersion,
            String promptTemplate,
            String promptDigest,
            PromptQualityState qualityState,
            List<EvaluatorPromptSlotLintIssue> lintIssues,
            PromptProtection protection,
            ModelBinding modelBinding,
            ModelConfiguration modelConfiguration,
            Set<PromptVersionLabel> labels,
            boolean current,
            String createdBy,
            Instant createdAt
        ) {
            this(
                contractVersion, projectId, evaluatorCode, familyCode,
                taskType, definitionRevision, evaluatorVersionId, version,
                baseVersionId, null, source, builtInVersion, promptTemplate,
                promptDigest, qualityState, lintIssues, protection,
                modelBinding, modelConfiguration,
                RuntimeConfiguration.DEFAULT_LLM, labels, current,
                createdBy, createdAt
            );
        }

        public EvaluatorPromptVersionView(
            String contractVersion,
            UUID projectId,
            String evaluatorCode,
            String familyCode,
            SemanticTaskType taskType,
            long definitionRevision,
            UUID evaluatorVersionId,
            int version,
            UUID baseVersionId,
            EvaluatorPromptSource source,
            String builtInVersion,
            String promptTemplate,
            String promptDigest,
            PromptQualityState qualityState,
            List<EvaluatorPromptSlotLintIssue> lintIssues,
            PromptProtection protection,
            ModelBinding modelBinding,
            boolean current,
            String createdBy,
            Instant createdAt
        ) {
            this(
                contractVersion, projectId, evaluatorCode, familyCode,
                taskType, definitionRevision, evaluatorVersionId, version,
                baseVersionId, null, source, builtInVersion, promptTemplate,
                promptDigest, qualityState, lintIssues, protection,
                modelBinding, ModelConfiguration.DEFAULT,
                RuntimeConfiguration.DEFAULT_LLM,
                current ? Set.of(
                    PromptVersionLabel.LATEST,
                    PromptVersionLabel.PRODUCTION
                ) : Set.of(), current, createdBy, createdAt
            );
        }

        @JsonIgnore
        public String etag() {
            return "\"push-evaluator-" + evaluatorCode
                + "-" + definitionRevision + "\"";
        }
    }

    public record EvaluatorPromptVersionHistory(
        String contractVersion,
        UUID projectId,
        String evaluatorCode,
        long definitionRevision,
        List<EvaluatorPromptVersionSummary> versions
    ) {

        public EvaluatorPromptVersionHistory {
            contractVersion = bounded(
                contractVersion,
                "contractVersion",
                80
            );
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                    "Evaluator prompt contract version is unsupported"
                );
            }
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = PushEvaluatorPromptContracts.evaluatorCode(
                evaluatorCode
            );
            positive(definitionRevision, "definitionRevision");
            versions = List.copyOf(Objects.requireNonNull(
                versions,
                "versions"
            ));
            if (versions.isEmpty()
                || versions.stream().filter(
                EvaluatorPromptVersionSummary::current
            ).count() != 1) {
                throw new IllegalArgumentException(
                    "Evaluator prompt history must have one current version"
                );
            }
        }

        @JsonIgnore
        public String etag() {
            return "\"push-evaluator-" + evaluatorCode
                + "-" + definitionRevision + "\"";
        }
    }

    public static String evaluatorCode(String value) {
        String normalized = bounded(value, "evaluatorCode", 120);
        if (!RULE_CODE.matcher(normalized).matches()) {
            throw new IllegalArgumentException("evaluatorCode is invalid");
        }
        return normalized;
    }

    public static UUID builtInVersionId(
        String evaluatorCode,
        String builtInVersion
    ) {
        String code = evaluatorCode(evaluatorCode);
        String version = bounded(
            builtInVersion,
            "builtInVersion",
            80
        );
        return UUID.nameUUIDFromBytes((
            "push-evaluator-prompt|" + code + "|" + version
        ).getBytes(StandardCharsets.UTF_8));
    }

    private static void positive(long value, String field) {
        if (value < 1) {
            throw new IllegalArgumentException(field + " must be positive");
        }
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

    private static String hash(String value, String field) {
        String normalized = bounded(value, field, 64);
        if (!SHA_256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }
}
