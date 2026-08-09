package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ValidationState;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .EvaluatorVersionBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .PolicyBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .PublicationSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .ResolvedEvaluator;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .ScoreBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .RuleMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .ReferenceVersions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.pushquality.domain
        .PushProfileCatalogContracts.FORM_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePublicationContracts.SNAPSHOT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorScoringContracts.FORMULA_CODE;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorScoringContracts.REDUCER_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorScoringContracts.SCORE_POLICY_DIGEST;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorScoringContracts.SCORE_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorScoringContracts.SCORE_DEFINITION_DIGEST;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorScoringContracts.SCORE_DEFINITION_VERSION;

/** Produces one canonical raw-text-free profile publication snapshot. */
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

    @Autowired
    public PushProfilePublicationCompiler(
            ObjectMapper objectMapper,
            PushProfileDraftValidator validator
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
        ScoreBinding score = score(required);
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
                        required.form()
                );
        List<ResolvedEvaluator> resolvedEvaluators = resolvedEvaluators(
                policyBinding,
                selection,
                exactEvaluatorVersions
        );

        Map<String, Object> unsigned = new LinkedHashMap<>();
        unsigned.put("snapshotVersion", SNAPSHOT_VERSION);
        unsigned.put("formSchemaVersion", FORM_SCHEMA_VERSION);
        unsigned.put("profileSchemaVersion", PROFILE_SCHEMA_VERSION);
        unsigned.put("form", required.form());
        unsigned.put("formFingerprint", required.configFingerprint());
        unsigned.put("policy", policyBinding);
        unsigned.put("score", score);
        unsigned.put("resolvedEvaluators", resolvedEvaluators);
        return new PublicationSnapshot(
                SNAPSHOT_VERSION,
                FORM_SCHEMA_VERSION,
                PROFILE_SCHEMA_VERSION,
                required.form(),
                required.configFingerprint(),
                policyBinding,
                score,
                resolvedEvaluators,
                digest(unsigned)
        );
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
        return validator.fingerprint(required.form()).equals(
                required.formFingerprint()
        ) && digest(unsigned).equals(required.snapshotFingerprint());
    }

    public Map<String, Object> platformProfile(
            PublicationSnapshot snapshot
    ) {
        return Map.of(
                "scope", snapshot.form().scope(),
                "allowances", snapshot.form().allowances(),
                "formSchemaVersion", snapshot.formSchemaVersion()
        );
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
                && !evaluatorVersions.keySet().equals(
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
                    null,
                    null,
                    null,
                    null,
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
                "ru-RU",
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
        return Map.copyOf(value);
    }

    public Map<String, Object> modelCapabilityProfile(
            PublicationSnapshot snapshot
    ) {
        return Map.of(
                "profileSchemaVersion", snapshot.profileSchemaVersion(),
                "evaluators", snapshot.resolvedEvaluators(),
                "policyDigest", snapshot.policy().policyDigest()
        );
    }

    private static ScoreBinding score(ProfileDraft draft) {
        Map<String, Integer> weights = draft.form().evaluatorBindings()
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
                ADVISORY_REACTION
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
