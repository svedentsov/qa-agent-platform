package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionPlan;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;

import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Immutable evaluator-pinned profile publication contract.
 */
public final class PushEvaluatorProfileContracts {

    public static final String PROFILE_SCHEMA_VERSION = "push-evaluation-profile-configurable-v1";
    public static final String PUBLICATION_VERSION = "push-evaluator-profile-v1-publication-v1";
    public static final String RUNTIME_CONFIGURATION_VERSION = "push-evaluator-profile-runtime-v1";

    private PushEvaluatorProfileContracts() {
    }

    public record EvaluatorBinding(
        String evaluatorCode,
        String familyCode,
        SemanticTaskType taskType,
        UUID evaluatorVersionId,
        int evaluatorVersion,
        String definitionDigest,
        String promptVersion,
        String promptDigest,
        PushEvaluatorPromptContracts.RuntimeConfiguration
        executionConfiguration
    ) {

        public EvaluatorBinding {
            evaluatorCode = machineCode(evaluatorCode, "evaluatorCode", 120);
            familyCode = machineCode(familyCode, "familyCode", 80);
            taskType = Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            if (evaluatorVersion < 1) {
                throw new IllegalArgumentException("evaluatorVersion must be positive");
            }
            definitionDigest = digest(definitionDigest, "definitionDigest");
            if ((promptVersion == null) != (promptDigest == null)) {
                throw new IllegalArgumentException(
                    "evaluator prompt lineage must be complete"
                );
            }
            if (promptVersion != null) {
                promptVersion = Objects.requireNonNull(promptVersion).trim();
                if (promptVersion.isEmpty()) {
                    throw new IllegalArgumentException(
                        "promptVersion must not be blank"
                    );
                }
                promptDigest = digest(promptDigest, "promptDigest");
            }
            executionConfiguration = executionConfiguration == null
                ? (promptVersion == null
                   ? PushEvaluatorPromptContracts.RuntimeConfiguration
                     .DEFAULT_DETERMINISTIC
                   : PushEvaluatorPromptContracts.RuntimeConfiguration
                     .DEFAULT_LLM)
                : executionConfiguration;
        }

        public EvaluatorBinding(
            String evaluatorCode,
            String familyCode,
            SemanticTaskType taskType,
            UUID evaluatorVersionId,
            int evaluatorVersion,
            String definitionDigest,
            Map<String, String> variableMapping,
            String promptVersion,
            String promptDigest
        ) {
            this(
                evaluatorCode, familyCode, taskType, evaluatorVersionId,
                evaluatorVersion, definitionDigest,
                promptVersion, promptDigest, null
            );
        }

        public EvaluatorBinding(
            String evaluatorCode,
            String familyCode,
            SemanticTaskType taskType,
            UUID evaluatorVersionId,
            int evaluatorVersion,
            String definitionDigest,
            Map<String, String> variableMapping
        ) {
            this(
                evaluatorCode, familyCode, taskType, evaluatorVersionId,
                evaluatorVersion, definitionDigest,
                (String) null, null, null
            );
        }

        public EvaluatorBinding(
            String evaluatorCode,
            String familyCode,
            SemanticTaskType taskType,
            UUID evaluatorVersionId,
            int evaluatorVersion,
            String definitionDigest
        ) {
            this(
                evaluatorCode, familyCode, taskType, evaluatorVersionId,
                evaluatorVersion, definitionDigest, (String) null, null,
                null
            );
        }

        /**
         * Inputs are owned by the evaluator version, not by the profile.
         */
        public EvaluatorBinding(
            String evaluatorCode,
            String familyCode,
            SemanticTaskType taskType,
            UUID evaluatorVersionId,
            int evaluatorVersion,
            String definitionDigest,
            Map<String, String> ignoredVariableMapping,
            String promptVersion,
            String promptDigest,
            PushEvaluatorPromptContracts.RuntimeConfiguration
                executionConfiguration
        ) {
            this(
                evaluatorCode, familyCode, taskType, evaluatorVersionId,
                evaluatorVersion, definitionDigest, promptVersion,
                promptDigest, executionConfiguration
            );
        }

        public boolean hasPromptLineage() {
            return promptVersion != null;
        }
    }

    /**
     * Raw-text-free composite prompt identity for a configurable evaluator plan.
     * The actual prompt text remains owned by the exact immutable global
     * evaluator version and is never copied into project storage. This
     * record pins the complete selected evaluator set and the digest of the
     * material compiled from those exact versions.
     */
    public record EvaluatorPromptLineage(
        String lineageVersion,
        String evaluatorBindingDigest,
        String promptVersion,
        String promptDigest,
        boolean semanticMaterialRequired
    ) {

        public static final String LINEAGE_VERSION = "push-evaluator-composite-prompt-v1";
        private static final String VERSION_PREFIX = "evaluator-set:";

        public EvaluatorPromptLineage {
            if (!LINEAGE_VERSION.equals(lineageVersion)) {
                throw new IllegalArgumentException(
                    "Unsupported evaluator prompt lineage"
                );
            }
            evaluatorBindingDigest = digest(
                evaluatorBindingDigest,
                "evaluatorBindingDigest"
            );
            promptVersion = Objects.requireNonNull(
                promptVersion,
                "promptVersion"
            ).trim();
            if (!promptVersion.equals(VERSION_PREFIX
                + evaluatorBindingDigest)) {
                throw new IllegalArgumentException(
                    "Evaluator prompt version is invalid"
                );
            }
            promptDigest = digest(promptDigest, "promptDigest");
        }

        public static EvaluatorPromptLineage materialized(
            List<EvaluatorBinding> bindings,
            String promptDigest
        ) {
            String bindingDigest = evaluatorBindingDigest(bindings);
            return new EvaluatorPromptLineage(
                LINEAGE_VERSION,
                bindingDigest,
                VERSION_PREFIX + bindingDigest,
                promptDigest,
                true
            );
        }

        /**
         * A deterministic/reference-only plan never calls a model, but
         * still needs a frozen task-version coordinate for its run snapshot.
         */
        public static EvaluatorPromptLineage noSemanticMaterial(
            List<EvaluatorBinding> bindings
        ) {
            String bindingDigest = evaluatorBindingDigest(bindings);
            return new EvaluatorPromptLineage(
                LINEAGE_VERSION,
                bindingDigest,
                VERSION_PREFIX + bindingDigest,
                calculatedDigest(
                    "push-evaluator-no-semantic-material-v1\n"
                        + bindingDigest
                ),
                false
            );
        }

        public boolean matchesBindings(List<EvaluatorBinding> bindings) {
            List<EvaluatorBinding> required = List.copyOf(
                Objects.requireNonNull(bindings, "bindings")
            );
            return evaluatorBindingDigest.equals(
                evaluatorBindingDigest(required)
            );
        }

        public static boolean hasConfigurableEvaluatorBindings(
            List<EvaluatorBinding> bindings
        ) {
            return List.copyOf(Objects.requireNonNull(bindings, "bindings"))
                .stream()
                .anyMatch(binding -> binding.taskType()
                    == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE);
        }

        private static String evaluatorBindingDigest(
            List<EvaluatorBinding> bindings
        ) {
            List<EvaluatorBinding> configurableEvaluators = List.copyOf(
                    Objects.requireNonNull(bindings, "bindings")
                ).stream()
                .filter(binding -> binding.taskType()
                    == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE)
                .sorted(Comparator.comparing(
                    EvaluatorBinding::evaluatorCode
                ))
                .toList();
            if (configurableEvaluators.isEmpty()) {
                throw new IllegalArgumentException(
                    "Evaluator prompt lineage requires a configurable evaluator binding"
                );
            }
            StringBuilder canonical = new StringBuilder(
                LINEAGE_VERSION.length()
                    + configurableEvaluators.size() * 220
            );
            canonical.append(LINEAGE_VERSION).append('\n');
            for (EvaluatorBinding binding : configurableEvaluators) {
                canonical.append(binding.evaluatorCode()).append('\n')
                    .append(binding.familyCode()).append('\n')
                    .append(binding.taskType().name()).append('\n')
                    .append(binding.evaluatorVersionId()).append('\n')
                    .append(binding.evaluatorVersion()).append('\n')
                    .append(binding.definitionDigest()).append('\n')
                    .append(executionConfigurationDigestMaterial(
                        binding.executionConfiguration()
                    ))
                    .append('\n');
            }
            return calculatedDigest(canonical.toString());
        }

        /**
         * Stable serialization used only for evaluator-binding identity.
         * Record {@code toString()} is unsuitable because an allowed-outcome
         * set may have a different iteration order after JSON persistence.
         */
        private static String executionConfigurationDigestMaterial(
            PushEvaluatorPromptContracts.RuntimeConfiguration configuration
        ) {
            PushEvaluatorPromptContracts.RuntimeConfiguration required =
                Objects.requireNonNull(
                    configuration,
                    "executionConfiguration"
                );
            StringBuilder canonical = new StringBuilder(512);
            appendCanonical(
                canonical,
                "configurationVersion",
                required.configurationVersion()
            );
            appendCanonical(
                canonical,
                "mechanism",
                required.mechanism().name()
            );
            appendCanonical(
                canonical,
                "inputCount",
                Integer.toString(required.inputs().size())
            );
            for (int index = 0; index < required.inputs().size(); index++) {
                PushEvaluatorPromptContracts.InputVariable input =
                    required.inputs().get(index);
                String prefix = "input[" + index + "].";
                appendCanonical(canonical, prefix + "name", input.name());
                appendCanonical(
                    canonical,
                    prefix + "source",
                    input.source().name()
                );
                appendCanonical(
                    canonical,
                    prefix + "required",
                    Boolean.toString(input.required())
                );
                appendCanonical(
                    canonical,
                    prefix + "referenceType",
                    input.referenceType() == null
                        ? null
                        : input.referenceType().name()
                );
                appendCanonical(
                    canonical,
                    prefix + "referenceVersionId",
                    input.referenceVersionId() == null
                        ? null
                        : input.referenceVersionId().toString()
                );
                appendCanonical(
                    canonical,
                    prefix + "inputSchemaVersion",
                    input.inputSchemaVersion()
                );
                appendCanonical(
                    canonical,
                    prefix + "requiredJsonPointerCount",
                    Integer.toString(input.requiredJsonPointers().size())
                );
                for (int pointerIndex = 0;
                     pointerIndex < input.requiredJsonPointers().size();
                     pointerIndex++) {
                    appendCanonical(
                        canonical,
                        prefix + "requiredJsonPointer[" + pointerIndex + "]",
                        input.requiredJsonPointers().get(pointerIndex)
                    );
                }
                appendCanonical(
                    canonical,
                    prefix + "referenceEntryIdCount",
                    Integer.toString(input.referenceEntryIds().size())
                );
                for (int entryIndex = 0;
                     entryIndex < input.referenceEntryIds().size();
                     entryIndex++) {
                    appendCanonical(
                        canonical,
                        prefix + "referenceEntryId[" + entryIndex + "]",
                        input.referenceEntryIds().get(entryIndex).toString()
                    );
                }
            }
            appendCanonical(
                canonical,
                "output.schemaVersion",
                required.output().schemaVersion()
            );
            List<String> outcomes = required.output().allowedOutcomes()
                .stream()
                .sorted()
                .toList();
            appendCanonical(
                canonical,
                "output.allowedOutcomeCount",
                Integer.toString(outcomes.size())
            );
            for (int index = 0; index < outcomes.size(); index++) {
                appendCanonical(
                    canonical,
                    "output.allowedOutcome[" + index + "]",
                    outcomes.get(index)
                );
            }
            appendCanonical(
                canonical,
                "output.evidenceRequired",
                Boolean.toString(required.output().evidenceRequired())
            );
            PushEvaluatorPromptContracts.ScoreScale scoreScale =
                required.output().scoreScale();
            if (scoreScale != null) {
                appendCanonical(
                    canonical,
                    "output.scoreScale.scaleVersion",
                    scoreScale.scaleVersion()
                );
                appendCanonical(
                    canonical,
                    "output.scoreScale.direction",
                    scoreScale.direction().name()
                );
                if (scoreScale.mode() != null) {
                    appendCanonical(
                        canonical,
                        "output.scoreScale.mode",
                        scoreScale.mode().name()
                    );
                }
                appendCanonical(
                    canonical,
                    "output.scoreScale.allowedValueCount",
                    Integer.toString(scoreScale.allowedValues().size())
                );
                for (int index = 0;
                     index < scoreScale.allowedValues().size();
                     index++) {
                    appendCanonical(
                        canonical,
                        "output.scoreScale.allowedValue[" + index + "]",
                        scoreScale.allowedValues().get(index).toPlainString()
                    );
                }
                appendCanonical(
                    canonical,
                    "output.scoreScale.anchorCount",
                    Integer.toString(scoreScale.anchors().size())
                );
                for (int index = 0;
                     index < scoreScale.anchors().size();
                     index++) {
                    PushEvaluatorPromptContracts.ScoreAnchor anchor =
                        scoreScale.anchors().get(index);
                    String prefix = "output.scoreScale.anchor[" + index
                        + "].";
                    appendCanonical(
                        canonical,
                        prefix + "value",
                        anchor.value().toPlainString()
                    );
                    appendCanonical(canonical, prefix + "label", anchor.label());
                    appendCanonical(
                        canonical,
                        prefix + "description",
                        anchor.description()
                    );
                }
            }
            appendCanonical(
                canonical,
                "failureAction",
                required.failureAction().name()
            );
            PushEvaluatorPromptContracts.ApplicabilityPolicy policy =
                required.applicabilityPolicy();
            if (policy != null) {
                appendCanonical(
                    canonical,
                    "applicability.policyVersion",
                    policy.policyVersion()
                );
                appendCanonical(
                    canonical,
                    "applicability.conditionCount",
                    Integer.toString(policy.conditions().size())
                );
                for (int index = 0;
                     index < policy.conditions().size();
                     index++) {
                    PushEvaluatorPromptContracts.ApplicabilityCondition
                        condition = policy.conditions().get(index);
                    String prefix = "applicability.condition[" + index
                        + "].";
                    appendCanonical(
                        canonical,
                        prefix + "inputName",
                        condition.inputName()
                    );
                    appendCanonical(
                        canonical,
                        prefix + "operator",
                        condition.operator().name()
                    );
                    appendCanonical(
                        canonical,
                        prefix + "valueCount",
                        Integer.toString(condition.values().size())
                    );
                    for (int valueIndex = 0;
                         valueIndex < condition.values().size();
                         valueIndex++) {
                        appendCanonical(
                            canonical,
                            prefix + "value[" + valueIndex + "]",
                            condition.values().get(valueIndex)
                        );
                    }
                    PushEvaluatorPromptContracts.ReferenceMatchProjection
                        projection = condition.referenceMatchProjection();
                    if (projection != null) {
                        appendCanonical(
                            canonical,
                            prefix + "referenceMatch.projectionVersion",
                            projection.projectionVersion()
                        );
                        appendCanonical(
                            canonical,
                            prefix + "referenceMatch.entryScope",
                            projection.entryScope().name()
                        );
                        appendCanonical(
                            canonical,
                            prefix + "referenceMatch.eligibleEntryTermCount",
                            Integer.toString(
                                projection.eligibleEntryTerms().size()
                            )
                        );
                        for (int termIndex = 0;
                             termIndex
                                 < projection.eligibleEntryTerms().size();
                             termIndex++) {
                            appendCanonical(
                                canonical,
                                prefix + "referenceMatch.eligibleEntryTerm["
                                    + termIndex + "]",
                                projection.eligibleEntryTerms().get(termIndex)
                            );
                        }
                        appendCanonical(
                            canonical,
                            prefix + "referenceMatch.fieldCount",
                            Integer.toString(projection.fields().size())
                        );
                        for (int fieldIndex = 0;
                             fieldIndex < projection.fields().size();
                             fieldIndex++) {
                            appendCanonical(
                                canonical,
                                prefix + "referenceMatch.field["
                                    + fieldIndex + "]",
                                projection.fields().get(fieldIndex).name()
                            );
                        }
                    }
                }
            }
            return canonical.toString();
        }

        private static void appendCanonical(
            StringBuilder target,
            String field,
            String value
        ) {
            target.append(field).append('=');
            if (value == null) {
                target.append("null");
            } else {
                target.append(value.length()).append(':').append(value);
            }
            target.append('\n');
        }

        private static String calculatedDigest(String value) {
            try {
                return HexFormat.of().formatHex(MessageDigest
                    .getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
            } catch (Exception error) {
                throw new IllegalStateException(
                    "Could not digest evaluator prompt lineage",
                    error
                );
            }
        }
    }

    /**
     * Raw-text-free profile authority copied into an evaluator publication.
     * Exact evaluator versions and evaluator-owned prompts live in the
     * publication bindings and prompt lineage, not in the profile.
     */
    public record RuntimeConfiguration(
        String snapshotVersion,
        UUID profileFamilyId,
        String profileSchemaVersion,
        String profileConfigFingerprint,
        String requestedAiMode,
        ProfileScorePolicy scorePolicy,
        EvaluatorPromptLineage
        evaluatorPromptLineage
    ) {

        public RuntimeConfiguration {
            if (!RUNTIME_CONFIGURATION_VERSION.equals(snapshotVersion)) {
                throw new IllegalArgumentException(
                    "Unsupported evaluator runtime configuration version"
                );
            }
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            profileSchemaVersion = Objects.requireNonNull(
                profileSchemaVersion,
                "profileSchemaVersion"
            ).trim();
            PushEvaluationProfileSchemaCatalog.Definition schema =
                PushEvaluationProfileSchemaCatalog.require(
                    profileSchemaVersion
                );
            if (!schema.managed()) {
                throw new IllegalArgumentException(
                    "evaluator runtime configuration requires a managed profile"
                );
            }
            profileConfigFingerprint = digest(
                profileConfigFingerprint,
                "profileConfigFingerprint"
            );
            requestedAiMode = Objects.requireNonNull(
                requestedAiMode,
                "requestedAiMode"
            ).trim().toUpperCase(java.util.Locale.ROOT);
            if (!List.of("ADVISORY", "DECISION").contains(
                requestedAiMode
            )) {
                throw new IllegalArgumentException(
                    "evaluator runtime configuration AI mode is invalid"
                );
            }
            if (scorePolicy != null && !scorePolicy.supports(
                profileSchemaVersion
            )) {
                throw new IllegalArgumentException(
                    "evaluator runtime configuration score policy is incompatible"
                );
            }
        }

        public static RuntimeConfiguration from(PublishedProfile profile) {
            PublishedProfile required = Objects.requireNonNull(
                profile,
                "profile"
            );
            return new RuntimeConfiguration(
                RUNTIME_CONFIGURATION_VERSION,
                required.profileFamilyId(),
                required.profileSchemaVersion(),
                required.configFingerprint(),
                required.requestedAiMode(),
                required.scorePolicy(),
                null
            );
        }

        public RuntimeConfiguration withEvaluatorPromptLineage(
            EvaluatorPromptLineage lineage
        ) {
            return new RuntimeConfiguration(
                snapshotVersion,
                profileFamilyId,
                profileSchemaVersion,
                profileConfigFingerprint,
                requestedAiMode,
                scorePolicy,
                Objects.requireNonNull(
                    lineage,
                    "evaluatorPromptLineage"
                )
            );
        }

        public PublishedProfile materialize(
            UUID projectId,
            UUID profileId,
            long profileVersion
        ) {
            return new PublishedProfile(
                Objects.requireNonNull(profileId, "profileId"),
                Objects.requireNonNull(projectId, "projectId"),
                profileFamilyId,
                Math.toIntExact(profileVersion),
                "PUBLISHED",
                profileSchemaVersion,
                profileConfigFingerprint,
                requestedAiMode,
                true,
                scorePolicy
            );
        }
    }

    public record Publication(
        String publicationVersion,
        UUID projectId,
        UUID profileId,
        long profileVersion,
        List<EvaluatorBinding> bindings,
        String executionPlanDigest,
        Instant publishedAt,
        RuntimeConfiguration runtimeConfiguration
    ) {

        public Publication {
            if (!PUBLICATION_VERSION.equals(publicationVersion)) {
                throw new IllegalArgumentException("Unsupported evaluator publication version");
            }
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileId, "profileId");
            if (profileVersion < 1) {
                throw new IllegalArgumentException("profileVersion must be positive");
            }
            bindings = List.copyOf(bindings);
            if (bindings.isEmpty()
                || bindings.stream().map(EvaluatorBinding::evaluatorCode)
                .distinct().count() != bindings.size()) {
                throw new IllegalArgumentException(
                    "Evaluator bindings must be non-empty and unique"
                );
            }
            executionPlanDigest = digest(executionPlanDigest,
                "executionPlanDigest");
            publishedAt = Objects.requireNonNull(publishedAt, "publishedAt");
            runtimeConfiguration = Objects.requireNonNull(
                runtimeConfiguration,
                "runtimeConfiguration"
            );
            assertExactPlan(bindings, executionPlanDigest);
        }

        public boolean hasRuntimeConfiguration() {
            return true;
        }

        /**
         * Returns whether all evaluator-owned prompt material is pinned.
         */
        public boolean hasStandaloneRuntimeConfiguration() {
            boolean hasConfigurableEvaluators = EvaluatorPromptLineage
                .hasConfigurableEvaluatorBindings(bindings);
            EvaluatorPromptLineage lineage = runtimeConfiguration
                .evaluatorPromptLineage();
            return hasConfigurableEvaluators
                ? lineage != null && lineage.matchesBindings(bindings)
                : lineage == null;
        }

        /**
         * Rehydrates a separate immutable runtime sidecar for a read-only
         * runtime projection. The persisted publication itself is never
         * modified.
         */
        public Publication withRuntimeConfiguration(
            RuntimeConfiguration configuration
        ) {
            return new Publication(
                publicationVersion,
                projectId,
                profileId,
                profileVersion,
                bindings,
                executionPlanDigest,
                publishedAt,
                Objects.requireNonNull(configuration, "configuration")
            );
        }

        private static void assertExactPlan(
            List<EvaluatorBinding> bindings,
            String executionPlanDigest
        ) {
            PushEvaluatorExecutionPlan plan = PushEvaluatorExecutionPlan
                .compileBindings(bindings);
            if (!plan.digest().equals(executionPlanDigest)
                || !Set.copyOf(plan.evaluatorCodes()).equals(bindings.stream()
                .map(EvaluatorBinding::evaluatorCode).collect(
                    java.util.stream.Collectors.toSet()))
                || !Set.copyOf(plan.taskTypes()).equals(bindings.stream()
                .map(EvaluatorBinding::taskType).collect(
                    java.util.stream.Collectors.toSet()))) {
                throw new IllegalArgumentException(
                    "Evaluator bindings do not match execution plan"
                );
            }
        }
    }

    private static String machineCode(String value, String field, int maximum) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (!normalized.matches("[A-Z][A-Z0-9_]*")
            || normalized.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String digest(String value, String field) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

}
