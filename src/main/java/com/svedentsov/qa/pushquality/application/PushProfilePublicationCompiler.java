package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ValidationState;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.EvaluatorVersionBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PolicyBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PublicationSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ResolvedEvaluator;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ScoreBinding;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreFormulaDefinition;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreDecisionPolicy;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreFloorScope;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.ReferenceVersions;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.RuntimeProfile;
import com.svedentsov.qa.pushquality.application.port.profile
    .PushSemanticClusteringPublicationPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;

import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.FORM_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.SNAPSHOT_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.FORMULA_CODE;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.REDUCER_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SCORE_POLICY_DIGEST;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SCORE_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SCORE_DEFINITION_DIGEST;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SCORE_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.FORMULA_ENGINE_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.FORMULA_SNAPSHOT_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.DECISION_POLICY_SCHEMA_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.DECISION_POLICY_SNAPSHOT_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaDefinitionFactory.assignUnassignedEvaluators;


/**
 * Produces one canonical raw-text-free profile publication snapshot.
 */
@Component
public final class PushProfilePublicationCompiler {

    public static final int ADVISORY_ROW_THRESHOLD = 0;
    public static final int ADVISORY_BATCH_THRESHOLD = 0;
    public static final String ADVISORY_REACTION = "SHOW";
    private static final String STORED_POLICY_ID =
        "stored-evaluator-profile";
    private static final String STORED_POLICY_VERSION =
        "stored-evaluator-profile-v1";
    private static final String NOT_APPLICABLE = "NOT_APPLICABLE";

    private final ObjectMapper canonicalMapper;
    private final PushProfileDraftValidator validator;
    private final PushSemanticClusteringPublicationPort semanticClustering;

    @Autowired
    public PushProfilePublicationCompiler(
        ObjectMapper objectMapper,
        PushProfileDraftValidator validator,
        PushSemanticClusteringPublicationPort semanticClustering
    ) {
        Objects.requireNonNull(objectMapper, "objectMapper");
        this.canonicalMapper = objectMapper.copy()
            .configure(
                MapperFeature.SORT_PROPERTIES_ALPHABETICALLY,
                true
            )
            .configure(
                SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS,
                true
        );
        this.validator = Objects.requireNonNull(validator, "validator");
        this.semanticClustering = Objects.requireNonNull(
            semanticClustering,
            "semanticClustering"
        );
    }

    public PushProfilePublicationCompiler(
        ObjectMapper objectMapper,
        PushProfileDraftValidator validator
    ) {
        this(objectMapper, validator, Optional::empty);
    }

    public PublicationSnapshot compile(
        ProfileDraft draft,
        Map<String, EvaluatorVersionBinding> evaluatorVersions
    ) {
        ProfileDraft required = Objects.requireNonNull(draft, "draft");
        if (required.status() != DraftStatus.DRAFT
            || required.validationState() != ValidationState.VALID
            || required.configFingerprint() == null
            || !required.configFingerprint().equals(
            validator.fingerprint(required.form())
        )) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "PROFILE_DRAFT_VALIDATION_REQUIRED"
            );
        }
        ConfigurableProfileForm publicationForm = publicationForm(required.form());
        if (!PROFILE_SCHEMA_VERSION.equals(publicationForm.schemaVersion())) {
            throw new IllegalArgumentException(
                "only the current profile schema can be published"
            );
        }
        String publicationFingerprint = validator.fingerprint(publicationForm);
        ScoreBinding score = score(publicationForm);
        Map<String, EvaluatorVersionBinding> exactEvaluatorVersions =
            Map.copyOf(Objects.requireNonNull(
                evaluatorVersions,
                "evaluatorVersions"
            ));
        PolicyBinding policyBinding = storedPolicyBinding(
            exactEvaluatorVersions
        );
        PushEvaluatorSelectionResolver.Resolution selection =
            PushEvaluatorSelectionResolver.resolve(
                publicationForm
            );
        List<ResolvedEvaluator> resolvedEvaluators = resolvedEvaluators(
            policyBinding,
            selection,
            exactEvaluatorVersions
        );
        RuntimeProfile semanticClusteringProfile = Objects.requireNonNull(
            semanticClustering.configuredProfile(),
            "configured semantic clustering profile"
        ).orElse(null);

        Map<String, Object> unsigned = new LinkedHashMap<>();
        unsigned.put("snapshotVersion", SNAPSHOT_VERSION);
        unsigned.put("formSchemaVersion", FORM_SCHEMA_VERSION);
        unsigned.put("profileSchemaVersion", PROFILE_SCHEMA_VERSION);
        unsigned.put("form", publicationForm);
        unsigned.put("formFingerprint", publicationFingerprint);
        unsigned.put("policy", policyBinding);
        unsigned.put("score", score);
        unsigned.put("resolvedEvaluators", resolvedEvaluators);
        if (semanticClusteringProfile != null) {
            unsigned.put("semanticClustering", semanticClusteringProfile);
        }
        PublicationSnapshot snapshot = new PublicationSnapshot(
            SNAPSHOT_VERSION,
            FORM_SCHEMA_VERSION,
            PROFILE_SCHEMA_VERSION,
            publicationForm,
            publicationFingerprint,
            policyBinding,
            score,
            resolvedEvaluators,
            semanticClusteringProfile,
            persistedDigest(unsigned)
        );
        assertStoredSnapshotRoundTrip(snapshot);
        return snapshot;
    }

    public boolean valid(PublicationSnapshot snapshot) {
        PublicationSnapshot required = Objects.requireNonNull(
            snapshot,
            "snapshot"
        );
        Map<String, Object> unsigned = new LinkedHashMap<>();
        unsigned.put("snapshotVersion", required.snapshotVersion());
        unsigned.put("formSchemaVersion", required.formSchemaVersion());
        unsigned.put("profileSchemaVersion", required.profileSchemaVersion());
        unsigned.put("form", required.form());
        unsigned.put("formFingerprint", required.formFingerprint());
        unsigned.put("policy", required.policy());
        unsigned.put("score", required.score());
        unsigned.put("resolvedEvaluators", required.resolvedEvaluators());
        if (required.semanticClustering() != null) {
            unsigned.put(
                "semanticClustering",
                required.semanticClustering()
            );
        }
        return validator.fingerprint(required.form()).equals(
            required.formFingerprint()
        ) && persistedDigest(unsigned).equals(
            required.snapshotFingerprint()
        );
    }

    /**
     * Verifies the exact persisted JSON before mapping it to the current
     * domain shape. The migration removes retired profile fields before this
     * reader is allowed to consume the active snapshot store.
     */
    public boolean validStoredSnapshot(JsonNode storedSnapshot) {
        return storedSnapshotValidationFailure(storedSnapshot) == null;
    }

    private void assertStoredSnapshotRoundTrip(
        PublicationSnapshot snapshot
    ) {
        JsonNode stored = canonicalMapper.valueToTree(snapshot);
        String failure = storedSnapshotValidationFailure(stored);
        if (failure != null) {
            if ("SNAPSHOT_FINGERPRINT_MISMATCH".equals(failure)) {
                failure += '_' + firstRoundTripMismatch(
                    snapshot,
                    stored
                );
            }
            throw new IllegalStateException(
                "Compiled profile snapshot cannot survive JSON storage: "
                    + failure
            );
        }
    }

    private String firstRoundTripMismatch(
        PublicationSnapshot snapshot,
        JsonNode stored
    ) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("snapshotVersion", snapshot.snapshotVersion());
        values.put("formSchemaVersion", snapshot.formSchemaVersion());
        values.put("profileSchemaVersion", snapshot.profileSchemaVersion());
        values.put("form", snapshot.form());
        values.put("formFingerprint", snapshot.formFingerprint());
        values.put("policy", snapshot.policy());
        values.put("score", snapshot.score());
        values.put("resolvedEvaluators", snapshot.resolvedEvaluators());
        if (snapshot.semanticClustering() != null) {
            values.put(
                "semanticClustering",
                snapshot.semanticClustering()
            );
        }
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            JsonNode roundTrip = stored.get(entry.getKey());
            if (roundTrip == null || !digest(entry.getValue()).equals(
                digest(canonicalTree(roundTrip))
            )) {
                return entry.getKey().toUpperCase(
                    java.util.Locale.ROOT
                );
            }
        }
        return "OBJECT_ORDER";
    }

    private String storedSnapshotValidationFailure(
        JsonNode storedSnapshot
    ) {
        if (storedSnapshot == null || !storedSnapshot.isObject()) {
            return "INVALID_SHAPE";
        }
        try {
            JsonNode formNode = storedSnapshot.get("form");
            JsonNode formFingerprintNode = storedSnapshot.get(
                "formFingerprint"
            );
            JsonNode snapshotFingerprintNode = storedSnapshot.get(
                "snapshotFingerprint"
            );
            if (formNode == null || !formNode.isObject()
                || formFingerprintNode == null
                || !formFingerprintNode.isTextual()
                || snapshotFingerprintNode == null
                || !snapshotFingerprintNode.isTextual()) {
                return "REQUIRED_FIELDS_MISSING";
            }
            // The snapshot fingerprint covers the exact persisted form. The
            // separate form fingerprint predates several additive numeric
            // fields and therefore cannot be recomputed with today's domain
            // defaults for every historical publication. Still deserialize
            // the form through the current contract so malformed data is
            // rejected, but treat its persisted fingerprint as an opaque,
            // versioned historical value.
            ConfigurableProfileForm form = canonicalMapper.treeToValue(
                formNode,
                com.svedentsov.qa.pushquality.domain
                    .PushProfileCatalogContracts.ConfigurableProfileForm.class
            );
            if (!formFingerprintNode.textValue().matches("[0-9a-f]{64}")) {
                return "FORM_FINGERPRINT_INVALID";
            }
            JsonNode scoreNode = storedSnapshot.get("score");
            if (scoreNode == null || !scoreNode.isObject()) {
                return "SCORE_MISSING";
            }
            JsonNode scoreFormulaNode = scoreNode.get("scoreFormula");
            ScoreFormulaSnapshot scoreFormula = scoreFormulaNode == null
                || scoreFormulaNode.isNull()
                ? null
                : canonicalMapper.treeToValue(
                    scoreFormulaNode,
                    ScoreFormulaSnapshot.class
                );
            if ((form.scoreFormula() != null) != (scoreFormula != null)
                || form.scoreFormula() != null
                && !form.scoreFormula().equals(scoreFormula.definition())) {
                return "FORMULA_LINEAGE_MISMATCH";
            }
            if (scoreFormula != null) {
                // Verify the definition that was actually signed. Mapping it
                // to today's record adds default fields to older publications;
                // those fields were never part of their persisted digest.
                // The typed form/definition lineage checks above still apply.
                if (!Objects.equals(
                    scoreNode.path("definitionVersion").textValue(),
                    scoreFormula.definition().schemaVersion()
                ) || !Objects.equals(
                    scoreNode.path("definitionDigest").textValue(),
                    scoreFormula.formulaDigest()
                ) || !Objects.equals(
                    scoreNode.path("reducerVersion").textValue(),
                    scoreFormula.engineVersion()
                ) || !digest(canonicalTree(scoreFormulaNode.get("definition"))).equals(
                    scoreFormula.formulaDigest()
                )) {
                    return "FORMULA_BINDING_MISMATCH";
                }
            }
            JsonNode decisionPolicyNode = scoreNode.get("decisionPolicy");
            ScoreDecisionPolicySnapshot decisionPolicy =
                decisionPolicyNode == null || decisionPolicyNode.isNull()
                    ? null
                    : canonicalMapper.treeToValue(
                        decisionPolicyNode,
                        ScoreDecisionPolicySnapshot.class
                    );
            if ((form.decisionPolicy() != null)
                != (decisionPolicy != null)
                || form.decisionPolicy() != null
                && !form.decisionPolicy().equals(
                    decisionPolicy.definition()
                )) {
                return "DECISION_POLICY_LINEAGE_MISMATCH";
            }
            if (decisionPolicy != null && (
                !Objects.equals(
                    scoreNode.path("scorePolicyVersion").textValue(),
                    decisionPolicy.definition().schemaVersion()
                ) || !Objects.equals(
                    scoreNode.path("scorePolicyDigest").textValue(),
                    decisionPolicy.policyDigest()
                ) || !digest(canonicalTree(decisionPolicyNode.get("definition"))).equals(
                    decisionPolicy.policyDigest()
                ))) {
                return "DECISION_POLICY_BINDING_MISMATCH";
            }
            ObjectNode unsigned = ((ObjectNode) storedSnapshot).deepCopy();
            unsigned.remove("snapshotFingerprint");
            return digest(canonicalTree(unsigned)).equals(
                snapshotFingerprintNode.textValue()
            ) ? null : "SNAPSHOT_FINGERPRINT_MISMATCH";
        } catch (Exception error) {
            return "DESERIALIZATION_FAILED_"
                + error.getClass().getSimpleName();
        }
    }

    public Map<String, Object> profileMetadata(
        PublicationSnapshot snapshot
    ) {
        return Map.of("formSchemaVersion", snapshot.formSchemaVersion());
    }

    public Map<String, Object> brandPolicy(PublicationSnapshot snapshot) {
        return Map.of("policy", snapshot.policy());
    }

    public Map<String, Object> rules(PublicationSnapshot snapshot) {
        return Map.of(
            "policyId", snapshot.policy().policyId(),
            "policyVersion", snapshot.policy().policyVersion(),
            "policyDigest", snapshot.policy().policyDigest(),
            "ruleCatalogDigest", snapshot.policy().ruleCatalogDigest(),
            "selectedRuleCodes",
            selectedRuleCodes(snapshot)
        );
    }

    private List<String> selectedRuleCodes(PublicationSnapshot snapshot) {
        return snapshot.resolvedEvaluators().stream()
            .map(ResolvedEvaluator::evaluatorCode)
            .toList();
    }

    private List<ResolvedEvaluator> resolvedEvaluators(
        PolicyBinding policy,
        PushEvaluatorSelectionResolver.Resolution selection,
        Map<String, EvaluatorVersionBinding> evaluatorVersions
    ) {
        if (evaluatorVersions != null
            && !evaluatorVersions.keySet().containsAll(
            Set.copyOf(selection.ruleCodes()))) {
            throw new IllegalArgumentException(
                "Evaluator version pins must match exact selection"
            );
        }
        return selection.ruleCodes().stream().map(code -> {
            EvaluatorVersionBinding versionBinding = evaluatorVersions == null
                ? null
                : evaluatorVersions.get(code);
            if (versionBinding == null || !versionBinding.promptBacked()
                || !versionBinding.definitionBacked()) {
                throw new IllegalArgumentException(
                    "Every evaluator must bind exact stored definition and prompt versions"
                );
            }
            String implementationVersion = "stored-evaluator-version-"
                + versionBinding.evaluatorVersion();
            Map<String, Object> definitionIdentity = new LinkedHashMap<>();
            definitionIdentity.put("evaluatorCode", code);
            definitionIdentity.put("familyCode", versionBinding.familyCode());
            definitionIdentity.put(
                "definitionRevision",
                versionBinding.definitionRevision()
            );
            definitionIdentity.put(
                "evaluatorVersionId",
                versionBinding.evaluatorVersionId()
            );
            definitionIdentity.put(
                "evaluatorVersion",
                versionBinding.evaluatorVersion()
            );
            definitionIdentity.put(
                "promptDigest",
                versionBinding.promptDigest()
            );
            return new ResolvedEvaluator(
                code,
                policy.policyVersion(),
                digest(definitionIdentity),
                versionBinding.familyCode(),
                List.of(RuleMechanism.SEMANTIC),
                selection.strictnessByRule().get(code),
                "push-evaluator-result-contract-v1",
                implementationVersion,
                versionBinding
            );
        }).toList();
    }

    private PolicyBinding storedPolicyBinding(
        Map<String, EvaluatorVersionBinding> evaluatorVersions
    ) {
        Map<String, EvaluatorVersionBinding> sorted = new java.util.TreeMap<>(
            evaluatorVersions
        );
        String catalogDigest = digest(sorted);
        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put("version", STORED_POLICY_VERSION);
        identity.put("evaluators", sorted);
        String policyDigest = digest(identity);
        ReferenceVersions noLegacyReferences = new ReferenceVersions(
            NOT_APPLICABLE,
            NOT_APPLICABLE,
            NOT_APPLICABLE,
            NOT_APPLICABLE,
            NOT_APPLICABLE,
            NOT_APPLICABLE,
            NOT_APPLICABLE,
            NOT_APPLICABLE
        );
        return new PolicyBinding(
            STORED_POLICY_ID,
            STORED_POLICY_VERSION,
            "PUBLISHED",
            catalogDigest,
            catalogDigest,
            policyDigest,
            catalogDigest,
            noLegacyReferences
        );
    }

    public Map<String, Object> thresholds(PublicationSnapshot snapshot) {
        Map<String, Integer> weights = new LinkedHashMap<>();
        snapshot.score().weights().forEach(weights::put);
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("batchThreshold", snapshot.score().batchThreshold());
        value.put("reaction", snapshot.score().reaction());
        value.put("rowThreshold", snapshot.score().rowThreshold());
        value.put("weights", weights);
        value.put(
            "scoreDefinitionVersion",
            snapshot.score().definitionVersion()
        );
        value.put(
            "scoreDefinitionDigest",
            snapshot.score().definitionDigest()
        );
        if (snapshot.score().scoreFormula() != null) {
            value.put("scoreFormula", snapshot.score().scoreFormula());
        }
        if (snapshot.score().decisionPolicy() != null) {
            value.put("decisionPolicy", snapshot.score().decisionPolicy());
        }
        if (snapshot.semanticClustering() != null) {
            value.put(
                "semanticClustering",
                semanticClusteringThresholds(snapshot.semanticClustering())
            );
        }
        return Map.copyOf(value);
    }

    private static Map<String, Object> semanticClusteringThresholds(
        RuntimeProfile profile
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("enabled", true);
        value.put("profileVersion", profile.profileVersion());
        value.put(
            "algorithmVersion",
            profile.analyzerProfile().algorithmVersion()
        );
        value.put(
            "candidateIndexVersion",
            profile.analyzerProfile().candidateIndexVersion()
        );
        value.put(
            "embeddingVersion",
            profile.analyzerProfile().embeddingVersion()
        );
        value.put(
            "thresholdVersion",
            profile.analyzerProfile().thresholdVersion()
        );
        value.put(
            "cosineThreshold",
            profile.analyzerProfile().cosineThreshold()
        );
        value.put(
            "maxCandidatesPerContent",
            profile.analyzerProfile().maxCandidatesPerContent()
        );
        value.put(
            "embeddingModelDigest",
            profile.embeddingModelDigest()
        );
        value.put("normalizationVersion", profile.normalizationVersion());
        value.put("dimensions", profile.dimensions());
        value.put("embeddingBatchSize", profile.embeddingBatchSize());
        value.put("candidatePageSize", profile.candidatePageSize());
        value.put(
            "minimumEffectiveVariants",
            profile.minimumEffectiveVariants()
        );
        return Map.copyOf(value);
    }

    public Map<String, Object> modelCapabilityProfile(
        PublicationSnapshot snapshot
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("profileSchemaVersion", snapshot.profileSchemaVersion());
        value.put("evaluators", snapshot.resolvedEvaluators());
        value.put("policyDigest", snapshot.policy().policyDigest());
        if (snapshot.semanticClustering() != null) {
            value.put("semanticClustering", snapshot.semanticClustering());
        }
        return Map.copyOf(value);
    }

    private ConfigurableProfileForm publicationForm(
        ConfigurableProfileForm source
    ) {
        ConfigurableProfileForm required = Objects.requireNonNull(
            source,
            "source"
        );
        if (required.scoreFormula() == null) {
            return required;
        }
        Set<String> excludedEvaluatorCodes = required.decisionPolicy() == null
            ? Set.of()
            : required.decisionPolicy().floorRules().stream()
                .filter(rule -> rule.scope() == ScoreFloorScope.EVALUATOR)
                .filter(rule -> rule.allowAdvisory())
                .flatMap(rule -> rule.targets().stream())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        ScoreFormulaDefinition effectiveFormula = assignUnassignedEvaluators(
            required.scoreFormula(),
            required.evaluatorBindings(),
            excludedEvaluatorCodes
        );
        if (effectiveFormula == required.scoreFormula()) {
            return required;
        }
        return new ConfigurableProfileForm(
            required.schemaVersion(),
            required.name(),
            required.description(),
            required.preset(),
            required.evaluatorBindings(),
            effectiveFormula,
            required.decisionPolicy()
        );
    }

    private ScoreBinding score(ConfigurableProfileForm form) {
        if (form.scoreFormula() != null) {
            ScoreFormulaSnapshot formula = compileScoreFormula(
                form.scoreFormula()
            );
            ScoreDecisionPolicy decisionPolicyDefinition =
                form.decisionPolicy();
            if (decisionPolicyDefinition == null) {
                throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                    "PROFILE_DECISION_POLICY_REQUIRED"
                );
            }
            decisionPolicyDefinition.validateAgainst(
                form.scoreFormula(),
                form.evaluatorBindings().stream()
                    .map(EvaluatorSelection::evaluatorCode)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet())
            );
            ScoreDecisionPolicySnapshot decisionPolicy =
                compileDecisionPolicy(decisionPolicyDefinition);
            String formulaDigest = formula.formulaDigest();
            Map<String, Integer> weights = form.scoreFormula()
                .evaluatorWeights().stream()
                .collect(java.util.stream.Collectors.toMap(
                    com.svedentsov.qa.pushquality.domain.numeric
                        .PushScoreFormulaContracts.EvaluatorWeight
                        ::evaluatorCode,
                    com.svedentsov.qa.pushquality.domain.numeric
                        .PushScoreFormulaContracts.EvaluatorWeight::weight,
                    (left, right) -> left,
                    LinkedHashMap::new
                ));
            return new ScoreBinding(
                FORMULA_SCHEMA_VERSION,
                formulaDigest,
                FORMULA_ENGINE_VERSION,
                "WEIGHTED_GROUP_MEAN",
                DECISION_POLICY_SCHEMA_VERSION,
                decisionPolicy.policyDigest(),
                weights,
                ADVISORY_ROW_THRESHOLD,
                ADVISORY_BATCH_THRESHOLD,
                ADVISORY_REACTION,
                formula,
                decisionPolicy
            );
        }
        Map<String, Integer> weights = form.evaluatorBindings()
            .stream()
            .collect(java.util.stream.Collectors.toMap(
                EvaluatorSelection::evaluatorCode,
                ignored -> 1,
                (left, right) -> left,
                LinkedHashMap::new
            ));
        return new ScoreBinding(
            SCORE_DEFINITION_VERSION,
            SCORE_DEFINITION_DIGEST,
            REDUCER_VERSION,
            FORMULA_CODE,
            SCORE_POLICY_VERSION,
            SCORE_POLICY_DIGEST,
            weights,
            ADVISORY_ROW_THRESHOLD,
            ADVISORY_BATCH_THRESHOLD,
            ADVISORY_REACTION,
            null
        );
    }

    /**
     * Compiles the exact immutable formula snapshot used by publication and
     * by the server-side editor preview. Keeping this boundary shared avoids
     * a second client-side digest or calculation authority.
     */
    public ScoreFormulaSnapshot compileScoreFormula(
        ScoreFormulaDefinition definition
    ) {
        ScoreFormulaDefinition required = Objects.requireNonNull(
            definition,
            "definition"
        );
        required.requireBalancedParticipatingWeights();
        return new ScoreFormulaSnapshot(
            FORMULA_SNAPSHOT_VERSION,
            FORMULA_ENGINE_VERSION,
            required,
            digest(required)
        );
    }

    /**
     * Compiles an immutable profile-owned decision policy using the same
     * canonical JSON authority as formula and publication fingerprints.
     */
    public ScoreDecisionPolicySnapshot compileDecisionPolicy(
        ScoreDecisionPolicy definition
    ) {
        ScoreDecisionPolicy required = Objects.requireNonNull(
            definition,
            "definition"
        );
        return new ScoreDecisionPolicySnapshot(
            DECISION_POLICY_SNAPSHOT_VERSION,
            required,
            digest(required)
        );
    }

    private String digest(Object value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    canonicalMapper.writeValueAsBytes(value)
                )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not fingerprint profile publication",
                error
            );
        }
    }

    private String persistedDigest(Object value) {
        return digest(canonicalTree(canonicalMapper.valueToTree(value)));
    }

    private JsonNode canonicalTree(JsonNode value) {
        if (value.isObject()) {
            ObjectNode result = canonicalMapper.createObjectNode();
            java.util.stream.StreamSupport.stream(
                    java.util.Spliterators.spliteratorUnknownSize(
                        value.fieldNames(),
                        java.util.Spliterator.ORDERED
                    ),
                    false
                )
                .sorted()
                .forEach(name -> result.set(
                    name,
                    canonicalTree(value.get(name))
                ));
            return result;
        }
        if (value.isArray()) {
            ArrayNode result = canonicalMapper.createArrayNode();
            value.forEach(item -> result.add(canonicalTree(item)));
            return result;
        }
        return value.deepCopy();
    }

    public static String fingerprint(String... values) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    String.join("\n", values)
                        .getBytes(StandardCharsets.UTF_8)
                )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not fingerprint profile lifecycle command",
                error
            );
        }
    }
}
