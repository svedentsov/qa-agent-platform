package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.MissingContextOutcome;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Global, administrator-managed templates copied into project versions. */
public final class PushEvaluatorTemplateContracts {

    public static final String CONTRACT_VERSION =
            "push-evaluator-template-contract-v1";
    public static final String LEGACY_CONTENT_VERSION =
            "push-evaluator-template-content-v1";
    public static final String CONTENT_VERSION =
            "push-evaluator-template-content-v2";
    public static final String RENDERER_CONFIGURATION_VERSION =
            "push-evaluator-template-renderer-configuration-v1";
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

    private PushEvaluatorTemplateContracts() {
    }

    public enum ExampleKind {
        COMPLIANT,
        VIOLATION,
        NEAR_MISS,
        EXCEPTION,
        MISSING_CONTEXT
    }

    public record TemplateEvidence(
            SemanticContentField field,
            String exactExcerpt
    ) {
        public TemplateEvidence {
            field = Objects.requireNonNull(field, "field");
            exactExcerpt = required(
                    exactExcerpt,
                    "exactExcerpt",
                    512
            );
        }
    }

    public record TemplateExample(
            ExampleKind kind,
            String title,
            String description,
            Map<String, String> context,
            EvaluatorOutcome expectedOutcome,
            List<EvaluatorReasonCode> expectedReasonCodes,
            List<TemplateEvidence> expectedEvidence
    ) {
        public TemplateExample {
            kind = Objects.requireNonNull(kind, "kind");
            title = required(title, "title", 1_024);
            description = required(description, "description", 2_048);
            context = Map.copyOf(Objects.requireNonNull(context, "context"));
            if (context.size() > 16 || context.entrySet().stream().anyMatch(
                    entry -> !bounded(entry.getKey(), 80)
                            || !bounded(entry.getValue(), 2_000)
            )) {
                throw new IllegalArgumentException(
                        "Template example context is invalid"
                );
            }
            expectedOutcome = Objects.requireNonNull(
                    expectedOutcome,
                    "expectedOutcome"
            );
            expectedReasonCodes = immutable(
                    expectedReasonCodes,
                    "expectedReasonCodes",
                    8,
                    true
            );
            expectedEvidence = immutable(
                    expectedEvidence,
                    "expectedEvidence",
                    2,
                    true
            );
        }
    }

    /** Editable decisions rendered for the corresponding context policy. */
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
     * template language: only the documented placeholders are accepted.
     */
    public record RendererConfiguration(
            String configurationVersion,
            String promptTemplate,
            String listItemTemplate,
            String emptyListText,
            String exampleTemplate,
            String contextEntryTemplate,
            String evidenceTemplate,
            MissingContextDecisions missingContextDecisions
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

        public RendererConfiguration {
            if (!RENDERER_CONFIGURATION_VERSION.equals(
                    configurationVersion
            )) {
                throw new IllegalArgumentException(
                        "Unsupported evaluator template renderer configuration"
                );
            }
            promptTemplate = renderTemplate(
                    promptTemplate,
                    "promptTemplate",
                    12_000,
                    PROMPT_PLACEHOLDERS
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
                    EXAMPLE_PLACEHOLDERS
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
        }
    }

    /** Business guidance and its visible composition are versioned together. */
    public record TemplateContent(
            String contentVersion,
            String objective,
            List<String> applicability,
            List<String> violationCriteria,
            List<String> compliantCriteria,
            List<String> exclusions,
            List<String> exceptions,
            List<String> requiredContext,
            MissingContextOutcome missingContextOutcome,
            List<TemplateExample> examples,
            RendererConfiguration rendererConfiguration
    ) {
        public TemplateContent {
            boolean legacy = LEGACY_CONTENT_VERSION.equals(contentVersion);
            if (!legacy && !CONTENT_VERSION.equals(contentVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported evaluator template content version"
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
                    true
            );
            compliantCriteria = textList(
                    compliantCriteria,
                    "compliantCriteria",
                    true
            );
            exclusions = textList(exclusions, "exclusions", false);
            exceptions = textList(exceptions, "exceptions", false);
            requiredContext = textList(
                    requiredContext,
                    "requiredContext",
                    false
            );
            missingContextOutcome = Objects.requireNonNull(
                    missingContextOutcome,
                    "missingContextOutcome"
            );
            examples = immutable(examples, "examples", 8, true);
            if (legacy && rendererConfiguration != null) {
                throw new IllegalArgumentException(
                        "Legacy evaluator template content cannot declare "
                                + "renderer configuration"
                );
            }
            if (!legacy) {
                rendererConfiguration = Objects.requireNonNull(
                        rendererConfiguration,
                        "rendererConfiguration"
                );
            }
        }

        @JsonIgnore
        public boolean renderable() {
            return CONTENT_VERSION.equals(contentVersion)
                    && rendererConfiguration != null;
        }
    }

    public record TemplateVersionSummary(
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
        public TemplateVersionSummary {
            versionId = Objects.requireNonNull(versionId, "versionId");
            positive(version, "version");
            if ((version == 1) != (baseVersionId == null)) {
                throw new IllegalArgumentException(
                        "Only template version 1 may omit its base"
                );
            }
            contentDigest = hash(contentDigest, "contentDigest");
            promptDigest = hash(promptDigest, "promptDigest");
            createdBy = required(createdBy, "createdBy", 255);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record TemplateDefinitionSummary(
            String evaluatorCode,
            String familyCode,
            String label,
            String description,
            LifecycleState lifecycleState,
            long definitionRevision,
            UUID currentVersionId,
            UUID productionVersionId,
            Instant updatedAt
    ) {
        public TemplateDefinitionSummary {
            evaluatorCode = PushEvaluatorTemplateContracts.evaluatorCode(
                    evaluatorCode
            );
            familyCode = PushEvaluatorTemplateContracts.familyCode(
                    familyCode
            );
            label = required(label, "label", 200);
            description = required(description, "description", 2_000);
            lifecycleState = Objects.requireNonNull(
                    lifecycleState,
                    "lifecycleState"
            );
            positive(definitionRevision, "definitionRevision");
            updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        }

        @JsonIgnore
        public String etag() {
            return definitionEtag(evaluatorCode, definitionRevision);
        }
    }

    public record TemplateVersionView(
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
            TemplateContent content,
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
        public TemplateVersionView {
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported evaluator template contract"
                );
            }
            evaluatorCode = PushEvaluatorTemplateContracts.evaluatorCode(
                    evaluatorCode
            );
            familyCode = PushEvaluatorTemplateContracts.familyCode(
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
            if ((version == 1) != (baseVersionId == null)) {
                throw new IllegalArgumentException(
                        "Only template version 1 may omit its base"
                );
            }
            content = Objects.requireNonNull(content, "content");
            compiledPrompt = required(
                    compiledPrompt,
                    "compiledPrompt",
                    16_384
            );
            contentDigest = hash(contentDigest, "contentDigest");
            promptDigest = hash(promptDigest, "promptDigest");
            modelConfiguration = Objects.requireNonNull(
                    modelConfiguration,
                    "modelConfiguration"
            );
            runtimeConfiguration = Objects.requireNonNull(
                    runtimeConfiguration,
                    "runtimeConfiguration"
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

    public record TemplateDetail(
            String contractVersion,
            TemplateDefinitionSummary definition,
            List<TemplateVersionSummary> versions
    ) {
        public TemplateDetail {
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported evaluator template contract"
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

    public record TemplateCatalog(
            String contractVersion,
            List<TemplateDefinitionSummary> templates
    ) {
        public TemplateCatalog {
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported evaluator template contract"
                );
            }
            templates = immutable(templates, "templates", 10_000, true);
        }
    }

    public record TemplatePreview(
            String contractVersion,
            TemplateContent content,
            String compiledPrompt,
            String contentDigest,
            String promptDigest,
            List<EvaluatorPromptSlotLintIssue> lintIssues
    ) {
        public TemplatePreview {
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported evaluator template contract"
                );
            }
            content = Objects.requireNonNull(content, "content");
            compiledPrompt = required(
                    compiledPrompt,
                    "compiledPrompt",
                    16_384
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
        return "\"push-evaluator-template-"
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

    private static String hash(String value, String field) {
        String normalized = required(value, field, 64);
        if (!SHA_256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return normalized;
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
}
