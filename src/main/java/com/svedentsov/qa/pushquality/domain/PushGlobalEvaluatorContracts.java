package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.MissingContextOutcome;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;

import java.time.Instant;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MAX_PROMPT_UTF8_BYTES;

/**
 * Global administrator-managed evaluators and their immutable version chains.
 */
public final class PushGlobalEvaluatorContracts {

    public static final String CONTRACT_VERSION = "push-global-evaluator-contract-v1";
    public static final String LEGACY_CONTENT_VERSION = "push-evaluator-template-content-v1";
    public static final String CONTENT_VERSION = "push-evaluator-template-content-v2";
    public static final String NUMERIC_CONTENT_VERSION =
        "push-evaluator-template-content-v3";
    public static final String TRACED_NUMERIC_CONTENT_VERSION =
        "push-evaluator-template-content-v4";
    public static final String SOURCE_TRACE_VERSION =
        "push-evaluator-source-trace-v1";
    public static final String RENDERER_CONFIGURATION_VERSION = "push-evaluator-template-renderer-configuration-v1";
    public static final String NUMERIC_RENDERER_CONFIGURATION_VERSION =
        "push-evaluator-template-renderer-configuration-v2";
    public static final String COMPOSED_NUMERIC_RENDERER_CONFIGURATION_VERSION =
        "push-evaluator-template-renderer-configuration-v3";
    public static final String NUMERIC_RUBRIC_VERSION =
        "push-evaluator-numeric-rubric-v1";
    private static final Pattern CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{1,119}"
    );
    private static final Pattern FAMILY = Pattern.compile(
        "[A-Z][A-Z0-9_]{1,79}"
    );
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern PLACEHOLDER = Pattern.compile(
        "\\{\\{([A-Za-z][A-Za-z0-9]*)}}"
    );

    private PushGlobalEvaluatorContracts() {
    }

    public enum LifecycleState {
        DRAFT,
        ACTIVE,
        ARCHIVED
    }

    public enum ExampleKind {
        COMPLIANT,
        VIOLATION,
        NEAR_MISS,
        EXCEPTION,
        MISSING_CONTEXT,
        GOOD,
        BAD,
        BOUNDARY,
        REFERENCE,
        MISSING_REFERENCE
    }

    public record GlobalEvaluatorEvidence(
        SemanticContentField field,
        String exactExcerpt
    ) {
        public GlobalEvaluatorEvidence {
            field = Objects.requireNonNull(field, "field");
            exactExcerpt = required(
                exactExcerpt,
                "exactExcerpt",
                512
            );
        }
    }

    public record GlobalEvaluatorExample(
        ExampleKind kind,
        String title,
        String description,
        Map<String, String> context,
        EvaluatorOutcome expectedOutcome,
        List<EvaluatorReasonCode> expectedReasonCodes,
        List<GlobalEvaluatorEvidence> expectedEvidence,
        BigDecimal expectedScore,
        String expectedReason
    ) {
        public GlobalEvaluatorExample {
            kind = Objects.requireNonNull(kind, "kind");
            title = required(title, "title", 1_024);
            description = required(description, "description", 2_048);
            context = Map.copyOf(Objects.requireNonNull(context, "context"));
            if (context.size() > 16 || context.entrySet().stream().anyMatch(
                entry -> !bounded(entry.getKey(), 80)
                    || !bounded(entry.getValue(), 2_000)
            )) {
                throw new IllegalArgumentException(
                    "Global evaluator example context is invalid"
                );
            }
            expectedReasonCodes = immutable(
                expectedReasonCodes,
                "expectedReasonCodes",
                8,
                true
            );
            expectedEvidence = immutable(
                expectedEvidence,
                "expectedEvidence",
                4,
                true
            );
            boolean numeric = expectedScore != null
                || expectedReason != null;
            if (numeric) {
                if (expectedScore == null || expectedReason == null
                    || expectedOutcome != null
                    || !expectedReasonCodes.isEmpty()) {
                    throw new IllegalArgumentException(
                        "Numeric evaluator example must contain only score and reason"
                    );
                }
                expectedScore = normalizedScore(
                    expectedScore,
                    "expectedScore"
                );
                expectedReason = required(
                    expectedReason,
                    "expectedReason",
                    1_000
                );
            } else {
                expectedOutcome = Objects.requireNonNull(
                    expectedOutcome,
                    "expectedOutcome"
                );
            }
        }

        public GlobalEvaluatorExample(
            ExampleKind kind,
            String title,
            String description,
            Map<String, String> context,
            EvaluatorOutcome expectedOutcome,
            List<EvaluatorReasonCode> expectedReasonCodes,
            List<GlobalEvaluatorEvidence> expectedEvidence
        ) {
            this(
                kind,
                title,
                description,
                context,
                expectedOutcome,
                expectedReasonCodes,
                expectedEvidence,
                null,
                null
            );
        }
    }

    /**
     * Evaluator-owned judge rubric. All wording is persisted and editable;
     * runtime code only performs bounded placeholder substitution.
     */
    public record NumericRubric(
        String rubricVersion,
        String judgeRole,
        String metricDefinition,
        List<String> allowedInputs,
        List<String> procedure,
        List<String> highScoreCriteria,
        List<String> lowScoreCriteria,
        String reasonPolicy,
        String evidencePolicy
    ) {

        public NumericRubric {
            if (!NUMERIC_RUBRIC_VERSION.equals(rubricVersion)) {
                throw new IllegalArgumentException(
                    "Unsupported numeric evaluator rubric"
                );
            }
            judgeRole = required(judgeRole, "judgeRole", 1_000);
            metricDefinition = required(
                metricDefinition,
                "metricDefinition",
                2_000
            );
            allowedInputs = textList(
                allowedInputs,
                "allowedInputs",
                true
            );
            procedure = textList(procedure, "procedure", true);
            highScoreCriteria = textList(
                highScoreCriteria,
                "highScoreCriteria",
                true
            );
            lowScoreCriteria = textList(
                lowScoreCriteria,
                "lowScoreCriteria",
                true
            );
            reasonPolicy = required(
                reasonPolicy,
                "reasonPolicy",
                1_000
            );
            evidencePolicy = required(
                evidencePolicy,
                "evidencePolicy",
                1_000
            );
        }
    }

    /**
     * Editable decisions rendered for the corresponding context policy.
     */
    public record MissingContextDecisions(
        String noContextRequired,
        String notApplicable,
        String review,
        String reviewFactCheck,
        String deferred
    ) {
        public MissingContextDecisions {
            noContextRequired = required(
                noContextRequired,
                "noContextRequired",
                1_000
            );
            notApplicable = required(
                notApplicable,
                "notApplicable",
                1_000
            );
            review = required(review, "review", 1_000);
            reviewFactCheck = required(
                reviewFactCheck,
                "reviewFactCheck",
                1_000
            );
            deferred = required(deferred, "deferred", 1_000);
        }

        public String resolve(MissingContextOutcome outcome) {
            return switch (Objects.requireNonNull(outcome, "outcome")) {
                case NO_CONTEXT_REQUIRED -> noContextRequired;
                case NOT_APPLICABLE -> notApplicable;
                case REVIEW -> review;
                case REVIEW_FACT_CHECK -> reviewFactCheck;
                case DEFERRED -> deferred;
            };
        }
    }

    /**
     * Versioned visible prompt composition. It is data, not an executable
     * format language: only the documented placeholders are accepted.
     */
    public record RendererConfiguration(
        String configurationVersion,
        String promptTemplate,
        String listItemTemplate,
        String emptyListText,
        String exampleTemplate,
        String contextEntryTemplate,
        String evidenceTemplate,
        MissingContextDecisions missingContextDecisions,
        String anchorTemplate,
        String additionalInstructions
    ) {
        private static final Set<String> PROMPT_PLACEHOLDERS = Set.of(
            "evaluatorCode",
            "objective",
            "applicability",
            "violationCriteria",
            "compliantCriteria",
            "exclusions",
            "exceptions",
            "requiredContext",
            "missingContextDecision",
            "examples"
        );
        private static final Set<String> EXAMPLE_PLACEHOLDERS = Set.of(
            "kind",
            "title",
            "description",
            "context",
            "expectedOutcome",
            "reasonCodes",
            "evidence"
        );
        private static final Set<String> NUMERIC_PROMPT_PLACEHOLDERS = Set.of(
            "evaluatorCode",
            "judgeRole",
            "metricDefinition",
            "allowedInputs",
            "applicability",
            "procedure",
            "highScoreCriteria",
            "lowScoreCriteria",
            "reasonPolicy",
            "evidencePolicy",
            "exclusions",
            "exceptions",
            "requiredContext",
            "anchors",
            "examples"
        );
        private static final Set<String> COMPOSED_NUMERIC_PROMPT_PLACEHOLDERS =
            Set.of(
                "additionalInstructions",
                "objective",
                "judgeRole",
                "metricDefinition",
                "allowedInputs",
                "applicability",
                "procedure",
                "highScoreCriteria",
                "lowScoreCriteria",
                "reasonPolicy",
                "evidencePolicy",
                "exclusions",
                "exceptions",
                "requiredContext",
                "anchors",
                "examples"
            );
        private static final String SIMPLE_NUMERIC_PROMPT_TEMPLATE =
            "{{additionalInstructions}}";
        private static final Set<String> NUMERIC_EXAMPLE_PLACEHOLDERS = Set.of(
            "kind",
            "title",
            "description",
            "context",
            "expectedScore",
            "expectedReason",
            "evidence"
        );

        public RendererConfiguration {
            boolean numeric = NUMERIC_RENDERER_CONFIGURATION_VERSION.equals(
                configurationVersion
            );
            boolean composedNumeric =
                COMPOSED_NUMERIC_RENDERER_CONFIGURATION_VERSION.equals(
                    configurationVersion
                );
            if (!numeric && !composedNumeric
                && !RENDERER_CONFIGURATION_VERSION.equals(
                configurationVersion
            )) {
                throw new IllegalArgumentException(
                    "Unsupported global evaluator renderer configuration"
                );
            }
            promptTemplate = renderPromptTemplate(
                promptTemplate,
                "promptTemplate",
                MAX_PROMPT_UTF8_BYTES,
                composedNumeric
                    ? COMPOSED_NUMERIC_PROMPT_PLACEHOLDERS
                    : numeric
                        ? NUMERIC_PROMPT_PLACEHOLDERS
                        : PROMPT_PLACEHOLDERS,
                composedNumeric
            );
            listItemTemplate = renderTemplate(
                listItemTemplate,
                "listItemTemplate",
                500,
                Set.of("item")
            );
            emptyListText = required(
                emptyListText,
                "emptyListText",
                500
            );
            exampleTemplate = renderTemplate(
                exampleTemplate,
                "exampleTemplate",
                4_000,
                numeric || composedNumeric
                    ? NUMERIC_EXAMPLE_PLACEHOLDERS
                    : EXAMPLE_PLACEHOLDERS
            );
            contextEntryTemplate = renderTemplate(
                contextEntryTemplate,
                "contextEntryTemplate",
                1_000,
                Set.of("key", "value")
            );
            evidenceTemplate = renderTemplate(
                evidenceTemplate,
                "evidenceTemplate",
                1_000,
                Set.of("field", "exactExcerpt")
            );
            missingContextDecisions = Objects.requireNonNull(
                missingContextDecisions,
                "missingContextDecisions"
            );
            if (numeric || composedNumeric) {
                anchorTemplate = renderTemplate(
                    anchorTemplate,
                    "anchorTemplate",
                    1_000,
                    Set.of("value", "label", "description")
                );
            } else if (anchorTemplate != null) {
                throw new IllegalArgumentException(
                    "Categorical renderer cannot declare score anchors"
                );
            }
            if (composedNumeric) {
                additionalInstructions = optionalUtf8(
                    additionalInstructions,
                    "additionalInstructions",
                    MAX_PROMPT_UTF8_BYTES
                );
            } else if (additionalInstructions != null
                && !additionalInstructions.isBlank()) {
                throw new IllegalArgumentException(
                    "Additional instructions require composed numeric renderer"
                );
            } else {
                additionalInstructions = null;
            }
        }

        public RendererConfiguration(
            String configurationVersion,
            String promptTemplate,
            String listItemTemplate,
            String emptyListText,
            String exampleTemplate,
            String contextEntryTemplate,
            String evidenceTemplate,
            MissingContextDecisions missingContextDecisions,
            String anchorTemplate
        ) {
            this(
                configurationVersion,
                promptTemplate,
                listItemTemplate,
                emptyListText,
                exampleTemplate,
                contextEntryTemplate,
                evidenceTemplate,
                missingContextDecisions,
                anchorTemplate,
                null
            );
        }

        public RendererConfiguration(
            String configurationVersion,
            String promptTemplate,
            String listItemTemplate,
            String emptyListText,
            String exampleTemplate,
            String contextEntryTemplate,
            String evidenceTemplate,
            MissingContextDecisions missingContextDecisions
        ) {
            this(
                configurationVersion,
                promptTemplate,
                listItemTemplate,
                emptyListText,
                exampleTemplate,
                contextEntryTemplate,
                evidenceTemplate,
                missingContextDecisions,
                null,
                null
            );
        }

        @JsonIgnore
        public boolean composedNumeric() {
            return COMPOSED_NUMERIC_RENDERER_CONFIGURATION_VERSION.equals(
                configurationVersion
            );
        }

        /**
         * Whether a writable prompt deterministically consumes every
         * model-facing constructor field for the selected content shape.
         * Literal historical prompts intentionally return {@code false}.
         */
        @JsonIgnore
        public boolean linksEveryModelFacingField(boolean numericContent) {
            if (numericContent) {
                if (!composedNumeric()) {
                    return false;
                }
                return placeholders(promptTemplate).equals(
                    COMPOSED_NUMERIC_PROMPT_PLACEHOLDERS
                ) || (SIMPLE_NUMERIC_PROMPT_TEMPLATE.equals(
                    promptTemplate.trim()
                ) && additionalInstructions != null
                    && !additionalInstructions.isBlank());
            }
            return RENDERER_CONFIGURATION_VERSION.equals(configurationVersion)
                && placeholders(promptTemplate).equals(PROMPT_PLACEHOLDERS);
        }

        private static Set<String> placeholders(String template) {
            java.util.regex.Matcher matcher = PLACEHOLDER.matcher(template);
            Set<String> result = new java.util.HashSet<>();
            while (matcher.find()) {
                result.add(matcher.group(1));
            }
            return Set.copyOf(result);
        }
    }

    /**
     * Business guidance and its visible composition are versioned together.
     */
    public record EvaluatorSourceTrace(
        String traceVersion,
        List<String> sourceClauseIds,
        List<String> sourceDigests,
        String scopeStatement,
        String contributionOwner,
        List<String> overlapExclusions
    ) {
        public EvaluatorSourceTrace {
            if (!SOURCE_TRACE_VERSION.equals(traceVersion)) {
                throw new IllegalArgumentException(
                    "Evaluator source trace version is unsupported"
                );
            }
            sourceClauseIds = identifiers(
                sourceClauseIds,
                "sourceClauseIds",
                "(?:PUSH|BRAND|CORPUS|REMARKS|SAMOKAT_[0-9]{8})-[0-9]{3}"
                    + "|SAMOKAT-[0-9]{8}-[A-Z][A-Z0-9-]{2,80}"
                    + "|E13-D[0-9]{2}",
                32
            );
            sourceDigests = identifiers(
                sourceDigests,
                "sourceDigests",
                "[0-9a-f]{64}",
                3
            );
            scopeStatement = required(
                scopeStatement,
                "scopeStatement",
                2_000
            );
            contributionOwner = required(
                contributionOwner,
                "contributionOwner",
                120
            );
            overlapExclusions = textList(
                overlapExclusions,
                "overlapExclusions",
                false
            );
        }
    }

    public record GlobalEvaluatorContent(
        String contentVersion,
        String objective,
        List<String> applicability,
        List<String> violationCriteria,
        List<String> compliantCriteria,
        List<String> exclusions,
        List<String> exceptions,
        List<String> requiredContext,
        Set<ReferenceType> requiredReferenceTypes,
        MissingContextOutcome missingContextOutcome,
        List<GlobalEvaluatorExample> examples,
        RendererConfiguration rendererConfiguration,
        NumericRubric numericRubric,
        EvaluatorSourceTrace sourceTrace
    ) {
        public GlobalEvaluatorContent {
            boolean legacy = LEGACY_CONTENT_VERSION.equals(contentVersion);
            boolean traced = TRACED_NUMERIC_CONTENT_VERSION.equals(
                contentVersion
            );
            boolean numeric = NUMERIC_CONTENT_VERSION.equals(contentVersion)
                || traced;
            if (!legacy && !numeric && !CONTENT_VERSION.equals(contentVersion)) {
                throw new IllegalArgumentException(
                    "Unsupported global evaluator content version"
                );
            }
            objective = required(objective, "objective", 2_000);
            applicability = textList(
                applicability,
                "applicability",
                false
            );
            violationCriteria = textList(
                violationCriteria,
                "violationCriteria",
                !numeric
            );
            compliantCriteria = textList(
                compliantCriteria,
                "compliantCriteria",
                !numeric
            );
            exclusions = textList(exclusions, "exclusions", false);
            exceptions = textList(exceptions, "exceptions", false);
            requiredContext = textList(
                requiredContext,
                "requiredContext",
                false
            );
            if (requiredReferenceTypes == null
                || requiredReferenceTypes.isEmpty()) {
                requiredReferenceTypes = Set.of();
            } else {
                TreeSet<ReferenceType> normalized = new TreeSet<>(
                    Comparator.comparing(ReferenceType::name)
                );
                normalized.addAll(requiredReferenceTypes);
                requiredReferenceTypes = Collections.unmodifiableSet(
                    normalized
                );
            }
            missingContextOutcome = Objects.requireNonNull(
                missingContextOutcome,
                "missingContextOutcome"
            );
            examples = immutable(examples, "examples", 8, true);
            if (legacy && rendererConfiguration != null) {
                throw new IllegalArgumentException(
                    "Legacy evaluator content cannot declare "
                        + "renderer configuration"
                );
            }
            if (!legacy) {
                rendererConfiguration = Objects.requireNonNull(
                    rendererConfiguration,
                    "rendererConfiguration"
                );
            }
            if (numeric) {
                numericRubric = Objects.requireNonNull(
                    numericRubric,
                    "numericRubric"
                );
                if (!(NUMERIC_RENDERER_CONFIGURATION_VERSION.equals(
                    rendererConfiguration.configurationVersion()
                ) || rendererConfiguration.composedNumeric())
                    || examples.size() < 3
                    || examples.stream().anyMatch(example ->
                    example.expectedScore() == null)
                    || !examples.stream().map(GlobalEvaluatorExample::kind)
                    .collect(java.util.stream.Collectors.toSet())
                    .containsAll(Set.of(
                        ExampleKind.GOOD,
                        ExampleKind.BAD,
                        ExampleKind.BOUNDARY
                    ))) {
                    throw new IllegalArgumentException(
                        "Numeric evaluator requires numeric renderer and good, bad and boundary examples"
                    );
                }
            } else if (numericRubric != null) {
                throw new IllegalArgumentException(
                    "Categorical evaluator cannot declare a numeric rubric"
                );
            }
            if (traced && sourceTrace == null) {
                throw new IllegalArgumentException(
                    "Traced evaluator content requires source lineage"
                );
            }
            if (!traced && sourceTrace != null) {
                throw new IllegalArgumentException(
                    "Source lineage requires traced evaluator content"
                );
            }
        }

        public GlobalEvaluatorContent(
            String contentVersion,
            String objective,
            List<String> applicability,
            List<String> violationCriteria,
            List<String> compliantCriteria,
            List<String> exclusions,
            List<String> exceptions,
            List<String> requiredContext,
            Set<ReferenceType> requiredReferenceTypes,
            MissingContextOutcome missingContextOutcome,
            List<GlobalEvaluatorExample> examples,
            RendererConfiguration rendererConfiguration,
            NumericRubric numericRubric
        ) {
            this(
                contentVersion,
                objective,
                applicability,
                violationCriteria,
                compliantCriteria,
                exclusions,
                exceptions,
                requiredContext,
                requiredReferenceTypes,
                missingContextOutcome,
                examples,
                rendererConfiguration,
                numericRubric,
                null
            );
        }

        public GlobalEvaluatorContent(
            String contentVersion,
            String objective,
            List<String> applicability,
            List<String> violationCriteria,
            List<String> compliantCriteria,
            List<String> exclusions,
            List<String> exceptions,
            List<String> requiredContext,
            Set<ReferenceType> requiredReferenceTypes,
            MissingContextOutcome missingContextOutcome,
            List<GlobalEvaluatorExample> examples,
            RendererConfiguration rendererConfiguration
        ) {
            this(
                contentVersion,
                objective,
                applicability,
                violationCriteria,
                compliantCriteria,
                exclusions,
                exceptions,
                requiredContext,
                requiredReferenceTypes,
                missingContextOutcome,
                examples,
                rendererConfiguration,
                null,
                null
            );
        }

        public GlobalEvaluatorContent(
            String contentVersion,
            String objective,
            List<String> applicability,
            List<String> violationCriteria,
            List<String> compliantCriteria,
            List<String> exclusions,
            List<String> exceptions,
            List<String> requiredContext,
            MissingContextOutcome missingContextOutcome,
            List<GlobalEvaluatorExample> examples,
            RendererConfiguration rendererConfiguration,
            NumericRubric numericRubric
        ) {
            this(
                contentVersion,
                objective,
                applicability,
                violationCriteria,
                compliantCriteria,
                exclusions,
                exceptions,
                requiredContext,
                Set.of(),
                missingContextOutcome,
                examples,
                rendererConfiguration,
                numericRubric,
                null
            );
        }

        public GlobalEvaluatorContent(
            String contentVersion,
            String objective,
            List<String> applicability,
            List<String> violationCriteria,
            List<String> compliantCriteria,
            List<String> exclusions,
            List<String> exceptions,
            List<String> requiredContext,
            MissingContextOutcome missingContextOutcome,
            List<GlobalEvaluatorExample> examples,
            RendererConfiguration rendererConfiguration
        ) {
            this(
                contentVersion,
                objective,
                applicability,
                violationCriteria,
                compliantCriteria,
                exclusions,
                exceptions,
                requiredContext,
                Set.of(),
                missingContextOutcome,
                examples,
                rendererConfiguration,
                null,
                null
            );
        }

        @JsonIgnore
        public boolean renderable() {
            return (CONTENT_VERSION.equals(contentVersion)
                || NUMERIC_CONTENT_VERSION.equals(contentVersion)
                || TRACED_NUMERIC_CONTENT_VERSION.equals(contentVersion))
                && rendererConfiguration != null;
        }

        @JsonIgnore
        public boolean numeric() {
            return NUMERIC_CONTENT_VERSION.equals(contentVersion)
                || TRACED_NUMERIC_CONTENT_VERSION.equals(contentVersion);
        }
    }

    public record GlobalEvaluatorVersionSummary(
        UUID versionId,
        int version,
        UUID baseVersionId,
        String contentDigest,
        String promptDigest,
        boolean current,
        boolean production,
        String createdBy,
        Instant createdAt
    ) {
        public GlobalEvaluatorVersionSummary {
            versionId = Objects.requireNonNull(versionId, "versionId");
            positive(version, "version");
            if (version == 1 && baseVersionId != null) {
                throw new IllegalArgumentException(
                    "Global evaluator version 1 cannot have a base"
                );
            }
            contentDigest = hash(contentDigest, "contentDigest");
            promptDigest = hash(promptDigest, "promptDigest");
            createdBy = required(createdBy, "createdBy", 255);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record GlobalEvaluatorDefinitionSummary(
        String evaluatorCode,
        String familyCode,
        String label,
        String description,
        LifecycleState lifecycleState,
        long definitionRevision,
        UUID currentVersionId,
        UUID productionVersionId,
        Instant createdAt,
        Instant updatedAt
    ) {
        public GlobalEvaluatorDefinitionSummary {
            evaluatorCode = PushGlobalEvaluatorContracts.evaluatorCode(
                evaluatorCode
            );
            familyCode = PushGlobalEvaluatorContracts.familyCode(
                familyCode
            );
            label = required(label, "label", 200);
            description = required(description, "description", 2_000);
            lifecycleState = Objects.requireNonNull(
                lifecycleState,
                "lifecycleState"
            );
            positive(definitionRevision, "definitionRevision");
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        }

        @JsonIgnore
        public String etag() {
            return definitionEtag(evaluatorCode, definitionRevision);
        }
    }

    public record GlobalEvaluatorVersionView(
        String contractVersion,
        String evaluatorCode,
        String familyCode,
        String label,
        String description,
        LifecycleState lifecycleState,
        long definitionRevision,
        UUID versionId,
        int version,
        UUID baseVersionId,
        GlobalEvaluatorContent content,
        String compiledPrompt,
        String contentDigest,
        String promptDigest,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        List<EvaluatorPromptSlotLintIssue> lintIssues,
        boolean current,
        boolean production,
        String createdBy,
        Instant createdAt
    ) {
        public GlobalEvaluatorVersionView {
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                    "Unsupported global evaluator contract"
                );
            }
            evaluatorCode = PushGlobalEvaluatorContracts.evaluatorCode(
                evaluatorCode
            );
            familyCode = PushGlobalEvaluatorContracts.familyCode(
                familyCode
            );
            label = required(label, "label", 200);
            description = required(description, "description", 2_000);
            lifecycleState = Objects.requireNonNull(
                lifecycleState,
                "lifecycleState"
            );
            positive(definitionRevision, "definitionRevision");
            versionId = Objects.requireNonNull(versionId, "versionId");
            positive(version, "version");
            runtimeConfiguration = Objects.requireNonNull(
                runtimeConfiguration,
                "runtimeConfiguration"
            );
            if (version == 1 && baseVersionId != null
                || version > 1 && baseVersionId == null
                    && !runtimeConfiguration.output().numeric()) {
                throw new IllegalArgumentException(
                    "Only a numeric retained lineage root may omit its base"
                );
            }
            content = Objects.requireNonNull(content, "content");
            compiledPrompt = requiredUtf8(
                compiledPrompt,
                "compiledPrompt",
                MAX_PROMPT_UTF8_BYTES
            );
            contentDigest = hash(contentDigest, "contentDigest");
            promptDigest = hash(promptDigest, "promptDigest");
            modelConfiguration = Objects.requireNonNull(
                modelConfiguration,
                "modelConfiguration"
            );
            lintIssues = immutable(
                lintIssues,
                "lintIssues",
                128,
                true
            );
            createdBy = required(createdBy, "createdBy", 255);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }

        @JsonIgnore
        public String etag() {
            return definitionEtag(evaluatorCode, definitionRevision);
        }
    }

    public record GlobalEvaluatorDetail(
        String contractVersion,
        GlobalEvaluatorDefinitionSummary definition,
        List<GlobalEvaluatorVersionSummary> versions
    ) {
        public GlobalEvaluatorDetail {
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                    "Unsupported global evaluator contract"
                );
            }
            definition = Objects.requireNonNull(definition, "definition");
            versions = immutable(versions, "versions", 10_000, true);
        }

        @JsonIgnore
        public String etag() {
            return definition.etag();
        }
    }

    public record GlobalEvaluatorCatalog(
        String contractVersion,
        List<GlobalEvaluatorDefinitionSummary> evaluators
    ) {
        public GlobalEvaluatorCatalog {
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                    "Unsupported global evaluator contract"
                );
            }
            evaluators = immutable(evaluators, "evaluators", 10_000, true);
        }
    }

    public record GlobalEvaluatorPreview(
        String contractVersion,
        GlobalEvaluatorContent content,
        String compiledPrompt,
        String contentDigest,
        String promptDigest,
        List<EvaluatorPromptSlotLintIssue> lintIssues
    ) {
        public GlobalEvaluatorPreview {
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                    "Unsupported global evaluator contract"
                );
            }
            content = Objects.requireNonNull(content, "content");
            compiledPrompt = requiredUtf8(
                compiledPrompt,
                "compiledPrompt",
                MAX_PROMPT_UTF8_BYTES
            );
            contentDigest = hash(contentDigest, "contentDigest");
            promptDigest = hash(promptDigest, "promptDigest");
            lintIssues = immutable(
                lintIssues,
                "lintIssues",
                128,
                true
            );
        }
    }

    public static String evaluatorCode(String value) {
        String normalized = required(value, "evaluatorCode", 120);
        if (!CODE.matcher(normalized).matches()) {
            throw new IllegalArgumentException("evaluatorCode is invalid");
        }
        return normalized;
    }

    public static String familyCode(String value) {
        String normalized = required(value, "familyCode", 80);
        if (!FAMILY.matcher(normalized).matches()) {
            throw new IllegalArgumentException("familyCode is invalid");
        }
        return normalized;
    }

    public static String definitionEtag(String evaluatorCode, long revision) {
        return "\"push-global-evaluator-"
            + evaluatorCode(evaluatorCode) + "-" + revision + "\"";
    }

    private static List<String> textList(
        List<String> values,
        String field,
        boolean required
    ) {
        List<String> result = immutable(values, field, 32, !required).stream()
            .map(value -> required(value, field, 2_000))
            .toList();
        if (Set.copyOf(result).size() != result.size()) {
            throw new IllegalArgumentException(field + " must be distinct");
        }
        return result;
    }

    private static List<String> identifiers(
        List<String> values,
        String field,
        String pattern,
        int maximum
    ) {
        List<String> result = immutable(
            values,
            field,
            maximum,
            false
        ).stream()
            .map(value -> required(value, field, 120))
            .sorted()
            .toList();
        if (Set.copyOf(result).size() != result.size()
            || result.stream().anyMatch(value -> !value.matches(pattern))) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return result;
    }

    private static <T> List<T> immutable(
        List<T> values,
        String field,
        int maximum,
        boolean allowEmpty
    ) {
        List<T> result = List.copyOf(Objects.requireNonNull(values, field));
        if ((!allowEmpty && result.isEmpty())
            || result.size() > maximum
            || result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return result;
    }

    private static boolean bounded(String value, int maximum) {
        return value != null && !value.isBlank() && value.length() <= maximum;
    }

    private static String renderTemplate(
        String value,
        String field,
        int maximum,
        Set<String> requiredPlaceholders
    ) {
        if (!bounded(value, maximum)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        String normalized = value;
        java.util.regex.Matcher matcher = PLACEHOLDER.matcher(normalized);
        java.util.Set<String> actual = new java.util.HashSet<>();
        while (matcher.find()) {
            actual.add(matcher.group(1));
        }
        String withoutKnownPlaceholders = PLACEHOLDER.matcher(normalized)
            .replaceAll("");
        if (!actual.equals(requiredPlaceholders)
            || withoutKnownPlaceholders.contains("{{")
            || withoutKnownPlaceholders.contains("}}")) {
            throw new IllegalArgumentException(
                field + " must contain exactly the documented placeholders"
            );
        }
        return normalized;
    }

    /**
     * The visible prompt may either use the complete documented composition
     * contract or be a literal prompt authored in the global editor. Partial
     * placeholder sets stay forbidden because they silently hide configured
     * rubric sections.
     */
    private static String renderPromptTemplate(
        String value,
        String field,
        int maximumUtf8Bytes,
        Set<String> documentedPlaceholders,
        boolean allowSimpleInstruction
    ) {
        if (value == null || value.isBlank()
            || value.getBytes(StandardCharsets.UTF_8).length
                > maximumUtf8Bytes) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        java.util.regex.Matcher matcher = PLACEHOLDER.matcher(value);
        java.util.Set<String> actual = new java.util.HashSet<>();
        while (matcher.find()) {
            actual.add(matcher.group(1));
        }
        String withoutKnownPlaceholders = PLACEHOLDER.matcher(value)
            .replaceAll("");
        boolean simpleInstruction = allowSimpleInstruction
            && "{{additionalInstructions}}".equals(value.trim());
        if ((!actual.isEmpty()
            && !actual.equals(documentedPlaceholders)
            && !simpleInstruction)
            || withoutKnownPlaceholders.contains("{{")
            || withoutKnownPlaceholders.contains("}}")) {
            throw new IllegalArgumentException(
                field + " must be literal or contain all documented placeholders"
            );
        }
        return value;
    }

    private static String hash(String value, String field) {
        String normalized = required(value, field, 64);
        if (!SHA_256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return normalized;
    }

    private static BigDecimal normalizedScore(
        BigDecimal value,
        String field
    ) {
        BigDecimal required = Objects.requireNonNull(value, field)
            .stripTrailingZeros();
        if (required.signum() < 0
            || required.compareTo(BigDecimal.ONE) > 0
            || Math.max(required.scale(), 0) > 4) {
            throw new IllegalArgumentException(
                field + " must be within [0, 1] with at most four decimals"
            );
        }
        return required.scale() < 0 ? required.setScale(0) : required;
    }

    private static void positive(long value, String field) {
        if (value < 1) {
            throw new IllegalArgumentException(field + " must be positive");
        }
    }

    private static String required(
        String value,
        String field,
        int maximum
    ) {
        if (!bounded(value, maximum)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value.strip();
    }

    private static String requiredUtf8(
        String value,
        String field,
        int maximumBytes
    ) {
        if (value == null || value.isBlank()
            || value.getBytes(StandardCharsets.UTF_8).length > maximumBytes) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value.strip();
    }

    private static String optionalUtf8(
        String value,
        String field,
        int maximumBytes
    ) {
        String authored = value == null ? "" : value;
        if (authored.getBytes(StandardCharsets.UTF_8).length
            > maximumBytes) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return authored;
    }
}
