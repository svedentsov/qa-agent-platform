package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.StrictnessCode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.ReferenceVersions;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleMechanism;

import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts;

import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.FORM_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION;

/**
 * Immutable profile publication, history and runtime binding contracts.
 *
 * <p>Raw prompt text is deliberately absent from the publication snapshot.
 * It is resolved from its immutable database version only after a separate
 * permission check.</p>
 */
public final class PushProfilePublicationContracts {

    public static final String SNAPSHOT_VERSION = "push-profile-publication-snapshot-v1";
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    private PushProfilePublicationContracts() {
    }

    public enum AvailabilityStatus {
        PUBLISHED,
        RETIRED
    }

    public enum FamilyStatus {
        DRAFT,
        PUBLISHED,
        RETIRED,
        ABANDONED
    }

    public record PolicyBinding(
        String policyId,
        String policyVersion,
        String policyStatus,
        String sourceDigest,
        String sourceCoverageDigest,
        String policyDigest,
        String ruleCatalogDigest,
        ReferenceVersions referenceVersions
    ) {

        public PolicyBinding {
            policyId = bounded(policyId, "policyId", 160);
            policyVersion = bounded(policyVersion, "policyVersion", 160);
            policyStatus = bounded(policyStatus, "policyStatus", 80);
            sourceDigest = hash(sourceDigest, "sourceDigest");
            sourceCoverageDigest = hash(
                sourceCoverageDigest,
                "sourceCoverageDigest"
            );
            policyDigest = hash(policyDigest, "policyDigest");
            ruleCatalogDigest = hash(
                ruleCatalogDigest,
                "ruleCatalogDigest"
            );
            referenceVersions = Objects.requireNonNull(
                referenceVersions,
                "referenceVersions"
            );
        }
    }

    /**
     * Server-owned equal-weight score policy for the selected evaluators.
     */
    public record ScoreBinding(
        String definitionVersion,
        String definitionDigest,
        String reducerVersion,
        String formulaCode,
        String scorePolicyVersion,
        String scorePolicyDigest,
        Map<String, Integer> weights,
        int rowThreshold,
        int batchThreshold,
        String reaction,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PushScoreSnapshotContracts.ScoreFormulaSnapshot scoreFormula,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot decisionPolicy
    ) {

        public ScoreBinding(
            String definitionVersion,
            String definitionDigest,
            String reducerVersion,
            String formulaCode,
            String scorePolicyVersion,
            String scorePolicyDigest,
            Map<String, Integer> weights,
            int rowThreshold,
            int batchThreshold,
            String reaction
        ) {
            this(
                definitionVersion,
                definitionDigest,
                reducerVersion,
                formulaCode,
                scorePolicyVersion,
                scorePolicyDigest,
                weights,
                rowThreshold,
                batchThreshold,
                reaction,
                null,
                null
            );
        }

        /**
         * Historical score binding shape retained for append-only snapshots.
         */
        public ScoreBinding(
            String definitionVersion,
            String definitionDigest,
            String reducerVersion,
            String formulaCode,
            String scorePolicyVersion,
            String scorePolicyDigest,
            Map<String, Integer> weights,
            int rowThreshold,
            int batchThreshold,
            String reaction,
            PushScoreSnapshotContracts.ScoreFormulaSnapshot scoreFormula
        ) {
            this(
                definitionVersion,
                definitionDigest,
                reducerVersion,
                formulaCode,
                scorePolicyVersion,
                scorePolicyDigest,
                weights,
                rowThreshold,
                batchThreshold,
                reaction,
                scoreFormula,
                null
            );
        }

        public ScoreBinding {
            definitionVersion = bounded(
                definitionVersion,
                "definitionVersion",
                160
            );
            definitionDigest = hash(
                definitionDigest,
                "definitionDigest"
            );
            reducerVersion = bounded(
                reducerVersion,
                "reducerVersion",
                160
            );
            formulaCode = machineCode(formulaCode, "formulaCode");
            scorePolicyVersion = bounded(
                scorePolicyVersion,
                "scorePolicyVersion",
                160
            );
            scorePolicyDigest = hash(
                scorePolicyDigest,
                "scorePolicyDigest"
            );
            Map<String, Integer> copy = new LinkedHashMap<>();
            Objects.requireNonNull(weights, "weights").forEach(
                (code, weight) -> copy.put(
                    machineCode(code, "evaluatorCode"),
                    weight
                )
            );
            boolean invalidLegacyWeights = scoreFormula == null
                && copy.values().stream().anyMatch(value ->
                value == null || value != 1);
            boolean invalidNumericWeights = scoreFormula != null
                && (copy.values().stream().anyMatch(value ->
                value == null || value < 1 || value > 100)
                || !copy.keySet().equals(scoreFormula.definition()
                    .evaluatorWeights().stream()
                    .map(PushScoreFormulaContracts.EvaluatorWeight
                        ::evaluatorCode)
                    .collect(java.util.stream.Collectors.toSet())));
            if (copy.isEmpty() || invalidLegacyWeights
                || invalidNumericWeights) {
                throw new IllegalArgumentException(
                    "Score binding must cover every selected evaluator"
                );
            }
            if (rowThreshold < 0 || rowThreshold > 100
                || batchThreshold < 0 || batchThreshold > 100) {
                throw new IllegalArgumentException(
                    "Profile score thresholds are invalid"
                );
            }
            reaction = bounded(reaction, "reaction", 24).toUpperCase();
            if (!"SHOW".equals(reaction)) {
                throw new IllegalArgumentException(
                    "Profile rollout reaction must be SHOW"
                );
            }
            if (decisionPolicy != null && scoreFormula == null) {
                throw new IllegalArgumentException(
                    "Decision policy requires a numeric score formula"
                );
            }
            if (scoreFormula != null && (
                !definitionVersion.equals(
                    scoreFormula.definition().schemaVersion()
                )
                || !definitionDigest.equals(scoreFormula.formulaDigest())
                || !reducerVersion.equals(scoreFormula.engineVersion())
            )) {
                throw new IllegalArgumentException(
                    "Score binding formula lineage mismatch"
                );
            }
            if (decisionPolicy != null && (
                !scorePolicyVersion.equals(
                    decisionPolicy.definition().schemaVersion()
                )
                || !scorePolicyDigest.equals(decisionPolicy.policyDigest())
            )) {
                throw new IllegalArgumentException(
                    "Score binding decision policy lineage mismatch"
                );
            }
            weights = Map.copyOf(copy);
        }
    }

    /**
     * Server-compiled immutable atomic evaluator binding.
     */
    public record EvaluatorVersionBinding(
        UUID evaluatorVersionId,
        int evaluatorVersion,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String promptDigest,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ModelBinding modelBinding,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String familyCode,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long definitionRevision
    ) {

        public EvaluatorVersionBinding(
            UUID evaluatorVersionId,
            int evaluatorVersion,
            String promptDigest,
            ModelBinding modelBinding
        ) {
            this(evaluatorVersionId, evaluatorVersion, promptDigest,
                modelBinding, null, null);
        }

        public EvaluatorVersionBinding {
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            if (evaluatorVersion < 1) {
                throw new IllegalArgumentException(
                    "Evaluator version must be positive"
                );
            }
            if ((promptDigest == null) != (modelBinding == null)) {
                throw new IllegalArgumentException(
                    "Evaluator prompt binding must be complete"
                );
            }
            if (promptDigest != null) {
                promptDigest = hash(promptDigest, "promptDigest");
            }
            if ((familyCode == null) != (definitionRevision == null)) {
                throw new IllegalArgumentException(
                    "Evaluator definition binding must be complete"
                );
            }
            if (familyCode != null) {
                familyCode = machineCode(familyCode, "familyCode");
                if (definitionRevision < 1) {
                    throw new IllegalArgumentException(
                        "Evaluator definition revision must be positive"
                    );
                }
            }
        }

        public boolean promptBacked() {
            return promptDigest != null;
        }

        public boolean definitionBacked() {
            return familyCode != null;
        }
    }

    /**
     * Server-compiled immutable atomic evaluator binding.
     */
    public record ResolvedEvaluator(
        String evaluatorCode,
        String policyVersion,
        String definitionDigest,
        String familyCode,
        List<RuleMechanism> mechanisms,
        StrictnessCode effectiveStrictness,
        String resultContractVersion,
        String implementationVersion,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        EvaluatorVersionBinding versionBinding
    ) {

        public ResolvedEvaluator {
            evaluatorCode = machineCode(evaluatorCode, "evaluatorCode");
            policyVersion = bounded(policyVersion, "policyVersion", 160);
            definitionDigest = hash(
                definitionDigest,
                "definitionDigest"
            );
            if (familyCode == null && versionBinding != null
                && versionBinding.definitionBacked()) {
                // Historical v1 snapshots written before familyCode became a
                // top-level field already pin the same immutable value inside
                // versionBinding. Recover only from that stored lineage; never
                // consult the mutable definition catalog.
                familyCode = versionBinding.familyCode();
            }
            familyCode = machineCode(familyCode, "familyCode");
            mechanisms = List.copyOf(Objects.requireNonNull(
                mechanisms,
                "mechanisms"
            ));
            if (mechanisms.isEmpty()) {
                throw new IllegalArgumentException(
                    "Resolved evaluator mechanisms cannot be empty"
                );
            }
            effectiveStrictness = Objects.requireNonNull(
                effectiveStrictness,
                "effectiveStrictness"
            );
            resultContractVersion = bounded(
                resultContractVersion,
                "resultContractVersion",
                160
            );
            implementationVersion = bounded(
                implementationVersion,
                "implementationVersion",
                160
            );
            if (versionBinding != null) {
                if (versionBinding.definitionBacked()
                    && !familyCode.equals(versionBinding.familyCode())) {
                    throw new IllegalArgumentException(
                        "Evaluator family lineage mismatch"
                    );
                }
                boolean promptBacked = mechanisms.contains(
                    RuleMechanism.SEMANTIC
                ) || mechanisms.contains(RuleMechanism.HYBRID);
                if (versionBinding.promptBacked() != promptBacked) {
                    throw new IllegalArgumentException(
                        "Evaluator version binding mechanism mismatch"
                    );
                }
            }
        }

    }

    /**
     * Canonical raw-text-free configuration frozen at publication.
     */
    public record PublicationSnapshot(
        String snapshotVersion,
        String formSchemaVersion,
        String profileSchemaVersion,
        ConfigurableProfileForm form,
        String formFingerprint,
        PolicyBinding policy,
        ScoreBinding score,
        List<ResolvedEvaluator> resolvedEvaluators,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PushSemanticClusteringContracts.RuntimeProfile semanticClustering,
        String snapshotFingerprint
    ) {

        public PublicationSnapshot {
            form = Objects.requireNonNull(form, "form");
            if (!SNAPSHOT_VERSION.equals(snapshotVersion)
                || !FORM_SCHEMA_VERSION.equals(formSchemaVersion)
                || !PushEvaluationProfileSchemaCatalog.managed(
                    profileSchemaVersion
                )
                || !profileSchemaVersion.equals(form.schemaVersion())) {
                throw new IllegalArgumentException(
                    "Profile publication schema is invalid"
                );
            }
            formFingerprint = hash(formFingerprint, "formFingerprint");
            policy = Objects.requireNonNull(policy, "policy");
            score = Objects.requireNonNull(score, "score");
            boolean formHasFormula = form.scoreFormula() != null;
            boolean scoreHasFormula = score.scoreFormula() != null;
            if (formHasFormula != scoreHasFormula
                || formHasFormula && !form.scoreFormula().equals(
                    score.scoreFormula().definition()
                )) {
                throw new IllegalArgumentException(
                    "Publication formula snapshot must match the form"
                );
            }
            boolean formHasDecisionPolicy = form.decisionPolicy() != null;
            boolean scoreHasDecisionPolicy = score.decisionPolicy() != null;
            if (formHasDecisionPolicy != scoreHasDecisionPolicy
                || formHasDecisionPolicy && !form.decisionPolicy().equals(
                    score.decisionPolicy().definition()
                )) {
                throw new IllegalArgumentException(
                    "Publication decision policy snapshot must match the form"
                );
            }
            resolvedEvaluators = List.copyOf(Objects.requireNonNull(
                resolvedEvaluators,
                "resolvedEvaluators"
            ));
            List<String> resolvedCodes = resolvedEvaluators.stream()
                .map(ResolvedEvaluator::evaluatorCode)
                .toList();
            if (resolvedCodes.isEmpty()
                || new HashSet<>(resolvedCodes).size() != resolvedCodes.size()
                || resolvedEvaluators.stream().anyMatch(evaluator ->
                evaluator.versionBinding() == null)) {
                throw new IllegalArgumentException(
                    "Publication evaluator version lineage is invalid"
                );
            }
            Map<String, UUID> selectedVersions = form.enabledEvaluatorBindings()
                .stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(
                    PushProfileCatalogContracts.EvaluatorSelection
                        ::evaluatorCode,
                    PushProfileCatalogContracts.EvaluatorSelection
                        ::evaluatorVersionId
                ));
            boolean exactEvaluatorVersions = selectedVersions.size()
                == resolvedEvaluators.size()
                && resolvedEvaluators.stream().allMatch(evaluator ->
                Objects.equals(
                    selectedVersions.get(evaluator.evaluatorCode()),
                    evaluator.versionBinding().evaluatorVersionId()
                ));
            if (!exactEvaluatorVersions) {
                throw new IllegalArgumentException(
                    "Resolved evaluator versions must match the profile"
                );
            }
            snapshotFingerprint = hash(
                snapshotFingerprint,
                "snapshotFingerprint"
            );
        }

    }

    public record ProfileFamilySummary(
        UUID profileFamilyId,
        String name,
        String description,
        FamilyStatus status,
        UUID draftId,
        Long draftRevision,
        UUID latestProfileId,
        Integer latestVersion,
        boolean defaultProfile,
        Instant createdAt,
        Instant updatedAt,
        String updatedBy
    ) {

        public ProfileFamilySummary {
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            name = bounded(name, "name", 160);
            description = optional(description, "description", 1_000);
            status = Objects.requireNonNull(status, "status");
            if ((draftId == null) != (draftRevision == null)
                || draftRevision != null && draftRevision < 1
                || (latestProfileId == null) != (latestVersion == null)
                || latestVersion != null && latestVersion < 1) {
                throw new IllegalArgumentException(
                    "Profile family resource identity is invalid"
                );
            }
            if (status == FamilyStatus.DRAFT && draftId == null) {
                throw new IllegalArgumentException(
                    "Draft family must expose its draft"
                );
            }
            if ((status == FamilyStatus.PUBLISHED
                || status == FamilyStatus.RETIRED)
                && latestProfileId == null) {
                throw new IllegalArgumentException(
                    "Published family must expose its latest version"
                );
            }
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(updatedAt, "updatedAt");
            if (updatedAt.isBefore(createdAt)) {
                throw new IllegalArgumentException(
                    "Profile family timestamps are invalid"
                );
            }
            updatedBy = bounded(updatedBy, "updatedBy", 255);
        }
    }

    public record ProfileVersion(
        UUID profileFamilyId,
        UUID profileId,
        int version,
        String name,
        String description,
        AvailabilityStatus availabilityStatus,
        boolean defaultProfile,
        String configFingerprint,
        PolicyBinding policy,
        ScoreBinding score,
        String publishedBy,
        Instant publishedAt,
        String retiredBy,
        Instant retiredAt,
        String retirementReasonCode
    ) {

        public ProfileVersion {
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            Objects.requireNonNull(profileId, "profileId");
            if (version < 1) {
                throw new IllegalArgumentException(
                    "Profile version must be positive"
                );
            }
            name = bounded(name, "name", 160);
            description = optional(description, "description", 1_000);
            availabilityStatus = Objects.requireNonNull(
                availabilityStatus,
                "availabilityStatus"
            );
            configFingerprint = hash(
                configFingerprint,
                "configFingerprint"
            );
            policy = Objects.requireNonNull(policy, "policy");
            score = Objects.requireNonNull(score, "score");
            publishedBy = bounded(publishedBy, "publishedBy", 255);
            Objects.requireNonNull(publishedAt, "publishedAt");
            if (availabilityStatus == AvailabilityStatus.PUBLISHED
                && (retiredBy != null || retiredAt != null
                || retirementReasonCode != null)) {
                throw new IllegalArgumentException(
                    "Published version cannot have retirement metadata"
                );
            }
            if (availabilityStatus == AvailabilityStatus.RETIRED) {
                retiredBy = bounded(retiredBy, "retiredBy", 255);
                Objects.requireNonNull(retiredAt, "retiredAt");
                retirementReasonCode = machineCode(
                    retirementReasonCode,
                    "retirementReasonCode"
                );
            }
        }
    }

    public record ProfileVersionDetail(
        ProfileVersion version,
        ConfigurableProfileForm form,
        String formFingerprint
    ) {

        public ProfileVersionDetail {
            version = Objects.requireNonNull(version, "version");
            form = Objects.requireNonNull(form, "form");
            formFingerprint = hash(formFingerprint, "formFingerprint");
        }
    }

    public record PublishProfileCommand(
        UUID projectId,
        UUID draftId,
        long expectedRevision,
        PublicationSnapshot snapshot,
        String idempotencyKeyHash,
        String requestFingerprint,
        String actorId,
        Instant occurredAt
    ) {

        public PublishProfileCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(draftId, "draftId");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                    "Expected revision must be positive"
                );
            }
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            idempotencyKeyHash = hash(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            requestFingerprint = hash(
                requestFingerprint,
                "requestFingerprint"
            );
            actorId = bounded(actorId, "actorId", 255);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    /**
     * One immutable global-catalog head expected by an exact successor
     * publication.  The policy version is part of the caller-observed
     * catalog identity, not a display-only attribute.
     */
    public record ExpectedEvaluatorHead(
        String evaluatorCode,
        UUID evaluatorVersionId,
        String policyVersion
    ) {

        public ExpectedEvaluatorHead {
            evaluatorCode = machineCode(
                evaluatorCode,
                "evaluatorCode"
            );
            Objects.requireNonNull(
                evaluatorVersionId,
                "evaluatorVersionId"
            );
            policyVersion = bounded(
                policyVersion,
                "policyVersion",
                160
            );
        }
    }

    /**
     * Fail-closed atomic command for publishing exactly one successor and
     * selecting it as the project default in the same transaction.
     */
    public record PublishExactSuccessorCommand(
        UUID projectId,
        UUID draftId,
        long expectedRevision,
        PublicationSnapshot snapshot,
        UUID expectedSourceProfileId,
        int expectedSourceVersion,
        String expectedSourceSnapshotDigest,
        boolean expectedSourceDefault,
        int expectedTargetVersion,
        int expectedActiveEvaluatorCount,
        String expectedActiveEvaluatorCatalogDigest,
        List<ExpectedEvaluatorHead> expectedActiveEvaluatorHeads,
        String idempotencyKeyHash,
        String requestFingerprint,
        String actorId,
        Instant occurredAt
    ) {

        public PublishExactSuccessorCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(draftId, "draftId");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                    "Expected revision must be positive"
                );
            }
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            Objects.requireNonNull(
                expectedSourceProfileId,
                "expectedSourceProfileId"
            );
            if (expectedSourceVersion < 1
                || expectedTargetVersion != expectedSourceVersion + 1) {
                throw new IllegalArgumentException(
                    "Exact successor version coordinates are invalid"
                );
            }
            expectedSourceSnapshotDigest = hash(
                expectedSourceSnapshotDigest,
                "expectedSourceSnapshotDigest"
            );
            if (!expectedSourceDefault) {
                throw new IllegalArgumentException(
                    "Exact successor source must be the current default"
                );
            }
            if (expectedActiveEvaluatorCount < 1) {
                throw new IllegalArgumentException(
                    "Expected active evaluator count must be positive"
                );
            }
            expectedActiveEvaluatorCatalogDigest = hash(
                expectedActiveEvaluatorCatalogDigest,
                "expectedActiveEvaluatorCatalogDigest"
            );
            expectedActiveEvaluatorHeads = List.copyOf(
                Objects.requireNonNull(
                    expectedActiveEvaluatorHeads,
                    "expectedActiveEvaluatorHeads"
                )
            );
            Set<String> headCodes = expectedActiveEvaluatorHeads.stream()
                .map(ExpectedEvaluatorHead::evaluatorCode)
                .collect(java.util.stream.Collectors.toSet());
            if (expectedActiveEvaluatorHeads.size()
                    != expectedActiveEvaluatorCount
                || headCodes.size() != expectedActiveEvaluatorCount) {
                throw new IllegalArgumentException(
                    "Expected active evaluator heads are incomplete"
                );
            }
            idempotencyKeyHash = hash(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            requestFingerprint = hash(
                requestFingerprint,
                "requestFingerprint"
            );
            actorId = bounded(actorId, "actorId", 255);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record VersionCommand(
        UUID projectId,
        UUID profileFamilyId,
        int version,
        String reasonCode,
        String idempotencyKeyHash,
        String requestFingerprint,
        String actorId,
        Instant occurredAt
    ) {

        public VersionCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            if (version < 1) {
                throw new IllegalArgumentException(
                    "Profile version must be positive"
                );
            }
            if (reasonCode != null) {
                reasonCode = machineCode(reasonCode, "reasonCode");
            }
            idempotencyKeyHash = hash(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            requestFingerprint = hash(
                requestFingerprint,
                "requestFingerprint"
            );
            actorId = bounded(actorId, "actorId", 255);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    /**
     * Hides one profile family from the working catalog while retaining all
     * immutable drafts, versions and lifecycle evidence.
     */
    public record RemoveFamilyCommand(
        UUID projectId,
        UUID profileFamilyId,
        String idempotencyKeyHash,
        String requestFingerprint,
        String actorId,
        Instant occurredAt
    ) {

        public RemoveFamilyCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            idempotencyKeyHash = hash(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            requestFingerprint = hash(
                requestFingerprint,
                "requestFingerprint"
            );
            actorId = bounded(actorId, "actorId", 255);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    private static String hash(String value, String field) {
        String normalized = bounded(value, field, 64);
        if (!SHA_256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String machineCode(String value, String field) {
        String normalized = bounded(value, field, 100).toUpperCase();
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
        return value.trim();
    }

    private static String optional(
        String value,
        String field,
        int maximum
    ) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }
}
