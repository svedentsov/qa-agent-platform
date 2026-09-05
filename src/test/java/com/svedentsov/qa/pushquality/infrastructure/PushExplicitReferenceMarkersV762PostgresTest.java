package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushEvaluatorBindingDigest;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptCompiler;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptLintValidator;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationCompiler;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorBindingConfiguration;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorRenderer;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.application.PushProfileDraftValidator;
import com.svedentsov.qa.pushquality.application.PushProfilePublicationCompiler;
import com.svedentsov.qa.pushquality.application.PushSemanticOutputSchemaRegistry;
import com.svedentsov.qa.pushquality.application.PushSemanticRubricRegistry;
import com.svedentsov.qa.pushquality.application.PushSemanticTaskContractRegistry;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayBand;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayRoundingMode;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorAggregation;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorWeight;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.GroupAggregation;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.MissingResultPolicy;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.Reducer;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.RoundingPolicy;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreFormulaDefinition;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreGroup;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ValidationState;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.EvaluatorVersionBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PublicationSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ScoreBinding;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.migratedCurrentBehaviorDecisionPolicy;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PushExplicitReferenceMarkersV762PostgresTest {

    private static final String PGVECTOR_IMAGE =
        "pgvector/pgvector:pg16@sha256:"
            + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
            + "52983d8789179f0fb";
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(DockerImageName.parse(PGVECTOR_IMAGE)
            .asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("push_quality_v762")
            .withUsername("qa")
            .withPassword("qa");
    private static final ObjectMapper MAPPER =
        new ObjectMapper().findAndRegisterModules();
    private static final UUID PROJECT_ID = UUID.fromString(
        "76200000-0000-4000-8000-000000000001"
    );
    private static final UUID FAMILY_ID = UUID.fromString(
        "76200000-0000-4000-8000-000000000002"
    );
    private static final UUID BASE_PROFILE_ID = UUID.fromString(
        "76200000-0000-4000-8000-000000000003"
    );
    private static final UUID BASE_PUBLICATION_ID = UUID.fromString(
        "76200000-0000-4000-8000-000000000004"
    );
    private static final UUID BASE_DEFAULT_EVENT_ID = UUID.fromString(
        "76200000-0000-4000-8000-000000000005"
    );
    private static final UUID DRAFT_ID = UUID.fromString(
        "76200000-0000-4000-8000-000000000006"
    );
    private static final Instant NOW = Instant.now().minusSeconds(5);
    private static final String ACTOR = "v762-postgres-test";
    private static final int BASE_PROFILE_VERSION = 38;
    private static final int SUCCESSOR_PROFILE_VERSION = 39;
    private static final Map<String, Set<ReferenceType>>
        LIVE_REQUIRED_REFERENCES = Map.ofEntries(
        Map.entry("TOV_ALCOHOL_REFERENCE", refs(
            ReferenceType.LEGAL_REFERENCE,
            ReferenceType.PRODUCT_CATALOG
        )),
        Map.entry("TOV_BRAND_CANONICAL_FORM", refs(
            ReferenceType.BRAND_DICTIONARY,
            ReferenceType.EXCEPTIONS
        )),
        Map.entry("TOV_BRAND_CAPS", refs(
            ReferenceType.BRAND_DICTIONARY,
            ReferenceType.EXCEPTIONS
        )),
        Map.entry("TOV_BRAND_QUOTES", refs(
            ReferenceType.BRAND_DICTIONARY,
            ReferenceType.EXCEPTIONS
        )),
        Map.entry("TOV_COUNTRY_CONTEXT", refs(
            ReferenceType.COUNTRY_POLICY
        )),
        Map.entry("TOV_COURIER_LEGAL_NAMING", refs(
            ReferenceType.EXCEPTIONS,
            ReferenceType.LEGAL_REFERENCE
        )),
        Map.entry("TOV_CTA_WITH_DISCOUNT", refs(
            ReferenceType.PRODUCT_CATALOG
        )),
        Map.entry("TOV_CULTURAL_REFERENCE_CLARITY", refs(
            ReferenceType.EDITORIAL_LEXICON,
            ReferenceType.EXCEPTIONS
        )),
        Map.entry("TOV_DARKSTORE_TERMINOLOGY", refs(
            ReferenceType.LEGAL_REFERENCE
        )),
        Map.entry("TOV_DISCOUNT_NUMBER", refs(
            ReferenceType.PRODUCT_CATALOG
        )),
        Map.entry("TOV_DISCOUNT_PLACEMENT", refs(
            ReferenceType.PRODUCT_CATALOG
        )),
        Map.entry("TOV_DISPUTED_WORD", refs(
            ReferenceType.EDITORIAL_LEXICON,
            ReferenceType.EXCEPTIONS,
            ReferenceType.LEGAL_REFERENCE
        )),
        Map.entry("TOV_EDITORIAL_LEXICON", refs(
            ReferenceType.EDITORIAL_LEXICON,
            ReferenceType.EXCEPTIONS,
            ReferenceType.WORD_REPLACEMENTS
        )),
        Map.entry("TOV_EMOJI_DEVICE_COMPATIBILITY", refs(
            ReferenceType.EMOJI_ALLOWLIST,
            ReferenceType.EMOJI_COMPATIBILITY_POLICY
        )),
        Map.entry("TOV_EMOJI_OMISSION_CONTEXT", refs(
            ReferenceType.EMOJI_COMPATIBILITY_POLICY,
            ReferenceType.EXCEPTIONS
        )),
        Map.entry("TOV_EMOJI_PROHIBITED_CLASS", refs(
            ReferenceType.EMOJI_ALLOWLIST,
            ReferenceType.EXCEPTIONS
        )),
        Map.entry("TOV_EXCLAMATION", refs(
            ReferenceType.EDITORIAL_LEXICON,
            ReferenceType.EXCEPTIONS
        )),
        Map.entry("TOV_HEALTH_CLAIM_GROUNDING", refs(
            ReferenceType.LEGAL_REFERENCE
        )),
        Map.entry("TOV_HEALTH_PROMISE", refs(
            ReferenceType.LEGAL_REFERENCE,
            ReferenceType.PRODUCT_CATALOG
        )),
        Map.entry("TOV_HOLIDAY_REFERENCE", refs(
            ReferenceType.EXCEPTIONS,
            ReferenceType.HOLIDAY_POLICY
        )),
        Map.entry("TOV_HUMOR_SAFETY", refs(
            ReferenceType.EDITORIAL_LEXICON,
            ReferenceType.EXCEPTIONS
        )),
        Map.entry("TOV_INCLUSIVE_LANGUAGE", refs(
            ReferenceType.EDITORIAL_LEXICON,
            ReferenceType.LEGAL_REFERENCE
        )),
        Map.entry("TOV_INTIMATE_PRODUCT_ETHICS", refs(
            ReferenceType.LEGAL_REFERENCE
        )),
        Map.entry("TOV_LETTER_YO", refs(
            ReferenceType.EDITORIAL_LEXICON,
            ReferenceType.EXCEPTIONS
        )),
        Map.entry("TOV_MONEY_FORMAT", refs(
            ReferenceType.LEGAL_REFERENCE
        )),
        Map.entry("TOV_NUMBER_BELOW_TEN", refs(
            ReferenceType.PRODUCT_CATALOG
        )),
        Map.entry("TOV_NUMBER_TEN_PLUS", refs(
            ReferenceType.PRODUCT_CATALOG
        )),
        Map.entry("TOV_OWN_BRAND_NAMING", refs(
            ReferenceType.BRAND_DICTIONARY,
            ReferenceType.EXCEPTIONS
        )),
        Map.entry("TOV_PAIN_WORD_POSITION", refs(
            ReferenceType.EXCEPTIONS,
            ReferenceType.PAIN_WORD_LIST
        )),
        Map.entry("TOV_POLITICAL_NEUTRALITY", refs(
            ReferenceType.LEGAL_REFERENCE
        )),
        Map.entry("TOV_POSITIONING_CLAIM", refs(
            ReferenceType.LEGAL_REFERENCE
        )),
        Map.entry("TOV_PRODUCT_NAME_WORD_ORDER", refs(
            ReferenceType.PRODUCT_CATALOG
        )),
        Map.entry("TOV_PRODUCT_PROPERTY_GROUNDING", refs(
            ReferenceType.PRODUCT_CATALOG
        )),
        Map.entry("TOV_PRODUCT_SCENARIO_FIT", refs(
            ReferenceType.PRODUCT_CATALOG
        )),
        Map.entry("TOV_PROMO_CLICHE", refs(
            ReferenceType.EDITORIAL_LEXICON,
            ReferenceType.EXCEPTIONS
        )),
        Map.entry("TOV_PROMO_SUPERLATIVE", refs(
            ReferenceType.LEGAL_REFERENCE,
            ReferenceType.PRODUCT_CATALOG
        )),
        Map.entry("TOV_SARCASM_MOCKERY", refs(
            ReferenceType.EDITORIAL_LEXICON
        )),
        Map.entry("TOV_SENSITIVE_BODY_ETHICS", refs(
            ReferenceType.LEGAL_REFERENCE
        )),
        Map.entry("TOV_SITUATIONAL_FACT_GROUNDING", refs(
            ReferenceType.PRODUCT_CATALOG
        )),
        Map.entry("TOV_UNFAMILIAR_EXPLANATION", refs(
            ReferenceType.EDITORIAL_LEXICON,
            ReferenceType.EXCEPTIONS
        ))
    );
    private static final Set<String> LIVE_ACTIVE_CODES = Set.of(
        "INSIGHT_RUSSIAN_AGREEMENT",
        "INSIGHT_RUSSIAN_COLLOCATION",
        "INSIGHT_RUSSIAN_GOVERNMENT",
        "INSIGHT_RUSSIAN_ORTHOGRAPHY",
        "INSIGHT_RUSSIAN_SYNTAX",
        "INSIGHT_TITLE_DESCRIPTION_ALIGNMENT",
        "TOV_AGE_RATING",
        "TOV_ALCOHOL_REFERENCE",
        "TOV_AUDIENCE_ASSUMPTION_GROUNDING",
        "TOV_BRAND_CANONICAL_FORM",
        "TOV_BRAND_CAPS",
        "TOV_BRAND_QUOTES",
        "TOV_COMPOUND_TITLE_PUNCTUATION",
        "TOV_CONCISE_STYLE",
        "TOV_COUNTRY_CONTEXT",
        "TOV_COURIER_LEGAL_NAMING",
        "TOV_CTA_WITH_DISCOUNT",
        "TOV_CULTURAL_REFERENCE_CLARITY",
        "TOV_DARKSTORE_TERMINOLOGY",
        "TOV_DASH_HYPHEN",
        "TOV_DISCOUNT_NUMBER",
        "TOV_DISCOUNT_PLACEMENT",
        "TOV_DISPUTED_WORD",
        "TOV_EDITORIAL_LEXICON",
        "TOV_EMOJI_COUNT",
        "TOV_EMOJI_DEVICE_COMPATIBILITY",
        "TOV_EMOJI_OMISSION_CONTEXT",
        "TOV_EMOJI_PLACEMENT",
        "TOV_EMOJI_PROHIBITED_CLASS",
        "TOV_EMOJI_SEMANTIC_FIT",
        "TOV_EMOJI_SPACING",
        "TOV_EMOJI_WORD_REPLACEMENT",
        "TOV_EXCLAMATION",
        "TOV_FIRST_PERSON_VOICE",
        "TOV_FLAG_EMOJI",
        "TOV_FORMAT_FIT",
        "TOV_FRIENDLY_TONE",
        "TOV_HEALTH_CLAIM_GROUNDING",
        "TOV_HEALTH_PROMISE",
        "TOV_HOLIDAY_REFERENCE",
        "TOV_HUMOR_SAFETY",
        "TOV_INCLUSIVE_LANGUAGE",
        "TOV_INFORMATION_ORDER",
        "TOV_INLINE_ASIDE",
        "TOV_INSIGHT_UTILIZATION",
        "TOV_INTIMATE_PRODUCT_ETHICS",
        "TOV_KEYCAP_DIGIT",
        "TOV_LETTER_YO",
        "TOV_MESSAGE_SPECIFICITY",
        "TOV_METAPHOR_NATURALNESS",
        "TOV_MONEY_FORMAT",
        "TOV_NO_DECEPTION",
        "TOV_NUMBER_BELOW_TEN",
        "TOV_NUMBER_NOUN_AGREEMENT",
        "TOV_NUMBER_TEN_PLUS",
        "TOV_ORDINAL_NUMBER_FORMAT",
        "TOV_OWN_BRAND_NAMING",
        "TOV_PAIN_WORD_POSITION",
        "TOV_PART_COHERENCE",
        "TOV_PART_INDEPENDENCE",
        "TOV_PERSONALIZATION_CONFIDENCE",
        "TOV_PERSONALIZATION_GROUNDING",
        "TOV_POLITE_YOU",
        "TOV_POLITICAL_NEUTRALITY",
        "TOV_POSITIONING_CLAIM",
        "TOV_PRAGMATIC_APPROPRIATENESS",
        "TOV_PRODUCT_NAME_WORD_ORDER",
        "TOV_PRODUCT_PROPERTY_GROUNDING",
        "TOV_PRODUCT_SCENARIO_FIT",
        "TOV_PROMO_CLICHE",
        "TOV_PROMO_FOMO",
        "TOV_PROMO_HYPE",
        "TOV_PROMO_RHYME",
        "TOV_PROMO_SUPERLATIVE",
        "TOV_PUNCTUATION_SPACING",
        "TOV_RAW_EXTERNAL_LINK",
        "TOV_RELATIVE_LENGTH",
        "TOV_RUSSIAN_AGREEMENT",
        "TOV_RUSSIAN_COLLOCATION",
        "TOV_RUSSIAN_GOVERNMENT",
        "TOV_RUSSIAN_ORTHOGRAPHY",
        "TOV_RUSSIAN_SYNTAX",
        "TOV_SARCASM_MOCKERY",
        "TOV_SEMANTIC_REDUNDANCY",
        "TOV_SENSITIVE_BODY_ETHICS",
        "TOV_SENSITIVE_INFERENCE_DISCLOSURE",
        "TOV_SIMPLE_LANGUAGE",
        "TOV_SITUATIONAL_FACT_GROUNDING",
        "TOV_SUBTITLE_LENGTH_EXTENDED",
        "TOV_SUBTITLE_LENGTH_STANDARD",
        "TOV_TITLE_LENGTH",
        "TOV_TYPOGRAPHIC_QUOTES",
        "TOV_UNFAMILIAR_EXPLANATION",
        "TOV_USER_BENEFIT",
        "TOV_WORD_REPETITION"
    );
    private static final Set<String> LIVE_LLM_REFERENCE_CODES = Set.of(
        "TOV_ALCOHOL_REFERENCE",
        "TOV_COUNTRY_CONTEXT",
        "TOV_CULTURAL_REFERENCE_CLARITY",
        "TOV_EMOJI_OMISSION_CONTEXT",
        "TOV_HEALTH_CLAIM_GROUNDING",
        "TOV_HEALTH_PROMISE",
        "TOV_HUMOR_SAFETY",
        "TOV_INCLUSIVE_LANGUAGE",
        "TOV_INTIMATE_PRODUCT_ETHICS",
        "TOV_POLITICAL_NEUTRALITY",
        "TOV_PRODUCT_NAME_WORD_ORDER",
        "TOV_PRODUCT_PROPERTY_GROUNDING",
        "TOV_PRODUCT_SCENARIO_FIT",
        "TOV_SARCASM_MOCKERY",
        "TOV_SENSITIVE_BODY_ETHICS",
        "TOV_SITUATIONAL_FACT_GROUNDING",
        "TOV_UNFAMILIAR_EXPLANATION"
    );

    private static PushProfileDraftValidator validator;
    private static PushProfilePublicationCompiler profileCompiler;
    private static List<String> targetCodes;
    private static List<String> selectedCodes;
    private static Map<String, Map<ReferenceType, UUID>> referenceBindings;
    private static Map<String, Map<ReferenceType, List<UUID>>>
        referenceEntryBindings;
    private static ProfileArtifacts baseArtifacts;
    private static ProfileArtifacts successorArtifacts;
    private static Map<UUID, String> immutableBaseRows;
    private static Map<String, String> immutableNonTargetDefinitions;
    private static Map<UUID, String> immutableNonTargetVersionRows;
    private static int requiredReferenceCount;
    private static int targetLlmCount;
    private static int targetDeterministicCount;
    private static UUID successorProfileId;
    private static UUID successorPublicationId;

    @BeforeAll
    static void migrateFixture() throws Exception {
        POSTGRES.start();
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }

        migrateCatalogToV761();
        augmentMissingLiveDefinitions();
        alignCatalogWithLiveReferenceManifest();
        insertProject();
        validator = new PushProfileDraftValidator(MAPPER);
        profileCompiler = new PushProfilePublicationCompiler(
            MAPPER,
            validator
        );

        List<StoredGlobalEvaluatorVersion> targetVersions = loadTargetHeads();
        targetCodes = targetVersions.stream()
            .map(value -> value.definition().evaluatorCode())
            .sorted()
            .toList();
        assertThat(targetCodes).hasSize(40);
        requiredReferenceCount = targetVersions.stream()
            .mapToInt(value -> value.content().requiredReferenceTypes().size())
            .sum();
        assertThat(requiredReferenceCount).isEqualTo(64);
        targetLlmCount = (int) targetVersions.stream()
            .filter(value -> value.runtimeConfiguration().mechanism()
                == ExecutionMechanism.LLM)
            .count();
        targetDeterministicCount = targetVersions.size() - targetLlmCount;
        assertThat(targetLlmCount).isPositive();
        assertThat(targetDeterministicCount).isPositive();

        List<StoredGlobalEvaluatorVersion> selectedVersions =
            loadHeadsByPredicate("TRUE");
        selectedCodes = selectedVersions.stream()
            .map(value -> value.definition().evaluatorCode())
            .sorted()
            .toList();
        assertThat(selectedCodes).hasSize(95);
        referenceBindings = referenceBindings(targetVersions);
        referenceEntryBindings = referenceEntryBindings(targetVersions);
        baseArtifacts = compileArtifacts(
            selectedVersions,
            BASE_PROFILE_ID,
            BASE_PROFILE_VERSION
        );
        insertBaseProfile(baseArtifacts);
        immutableBaseRows = immutableRows(targetCodes);
        List<String> nonTargetCodes = selectedCodes.stream()
            .filter(code -> !targetCodes.contains(code))
            .toList();
        assertThat(nonTargetCodes).hasSize(55);
        immutableNonTargetDefinitions = immutableDefinitionRows(
            nonTargetCodes
        );
        immutableNonTargetVersionRows = immutableVersionRows(
            nonTargetCodes
        );

        migrateTo("762");

        List<StoredGlobalEvaluatorVersion> successorVersions =
            loadHeads(selectedCodes);
        successorPublicationId = uuidScalar("""
            SELECT event.publication_id
              FROM push_evaluator_profile_default_events event
             WHERE event.project_id = '%s'
             ORDER BY event.selected_at DESC, event.id DESC
             LIMIT 1
            """.formatted(PROJECT_ID));
        successorProfileId = uuidScalar("""
            SELECT publication.profile_id
              FROM push_evaluator_profile_publications publication
             WHERE publication.id = '%s'
            """.formatted(successorPublicationId));
        successorArtifacts = compileArtifacts(
            successorVersions,
            successorProfileId,
            SUCCESSOR_PROFILE_VERSION
        );
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void publishesEveryDynamicTargetWithoutMutatingHistory() throws Exception {
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_template_versions
             WHERE created_by = 'explicit-reference-markers-v762'
            """)).isEqualTo(targetCodes.size());
        assertThat(immutableRows(targetCodes)).isEqualTo(immutableBaseRows);
        List<String> nonTargetCodes = selectedCodes.stream()
            .filter(code -> !targetCodes.contains(code))
            .toList();
        assertThat(immutableDefinitionRows(nonTargetCodes))
            .isEqualTo(immutableNonTargetDefinitions);
        assertThat(immutableVersionRows(nonTargetCodes))
            .isEqualTo(immutableNonTargetVersionRows);

        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_template_definitions definition
              JOIN push_evaluator_template_versions successor
                ON successor.id = definition.current_version_id
               AND successor.id = definition.production_version_id
              JOIN push_evaluator_template_versions base
                ON base.id = successor.base_version_id
             WHERE successor.created_by = 'explicit-reference-markers-v762'
               AND successor.version_number = base.version_number + 1
               AND successor.model_configuration_json =
                   base.model_configuration_json
               AND successor.runtime_configuration_json =
                   base.runtime_configuration_json
               AND jsonb_typeof(successor.lint_issues_json) = 'array'
               AND successor.content_json - 'rendererConfiguration' =
                   base.content_json - 'rendererConfiguration'
               AND successor.content_json #>>
                   '{rendererConfiguration,promptTemplate}' =
                   '{{additionalInstructions}}'
               AND successor.content_json #>>
                   '{rendererConfiguration,additionalInstructions}' =
                   successor.compiled_prompt
               AND successor.compiled_prompt LIKE
                   '%%## Справочные данные%%'
               AND octet_length(convert_to(
                   successor.compiled_prompt, 'UTF8'
               )) <= 16375
            """)).isEqualTo(targetCodes.size());

        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_template_definitions definition
              JOIN push_evaluator_template_versions version
                ON version.id = definition.current_version_id
               AND version.id = definition.production_version_id
              CROSS JOIN LATERAL jsonb_array_elements_text(
                  coalesce(
                      version.content_json -> 'requiredReferenceTypes',
                      '[]'::jsonb
                  )
              ) reference_type
             WHERE definition.lifecycle_state = 'ACTIVE'
               AND position(
                   '{{reference:' || reference_type || '}}'
                   IN version.compiled_prompt
               ) = 0
            """)).isZero();
    }

    @Test
    void createsOneCompilerEquivalentSuccessorDefaultProfile()
        throws Exception {
        assertThat(successorProfileId).isNotEqualTo(BASE_PROFILE_ID);
        assertThat(successorPublicationId).isNotEqualTo(BASE_PUBLICATION_ID);
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluation_profiles
             WHERE project_id = '%s'
               AND name = 'V762 explicit references'
               AND version IN (38, 39)
            """.formatted(PROJECT_ID))).isEqualTo(2);
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluation_profiles
             WHERE project_id = '%s'
               AND name = 'V762 explicit references'
               AND (
                   (id = '%s' AND version = 38)
                   OR (id = '%s' AND version = 39)
               )
            """.formatted(
            PROJECT_ID,
            BASE_PROFILE_ID,
            successorProfileId
        ))).isEqualTo(2);
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_profile_publications publication
             WHERE publication.id = '%s'
               AND publication.profile_version = 39
               AND jsonb_array_length(publication.evaluator_bindings_json) = %d
            """.formatted(
            successorPublicationId,
            selectedCodes.size()
        ))).isOne();

        JsonNode storedSnapshot = jsonScalar("""
            SELECT publication_snapshot_json
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(successorProfileId));
        assertThat(profileCompiler.validStoredSnapshot(
            currentReaderSnapshot(storedSnapshot)
        )).isTrue();
        assertThat(firstJsonDifference(
            storedSnapshot,
            successorArtifacts.persistedSnapshot(),
            "$"
        )).isNull();

        ObjectNode expectedBrandPolicy = MAPPER.createObjectNode();
        expectedBrandPolicy.set(
            "policy",
            MAPPER.valueToTree(successorArtifacts.snapshot().policy())
        );
        assertThat(firstJsonDifference(jsonScalar("""
            SELECT brand_policy
              FROM push_evaluation_profiles
             WHERE id = '%s'
            """.formatted(successorProfileId)), expectedBrandPolicy, "$"))
            .isNull();
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluation_profiles
             WHERE id = '%s'
               AND brand_policy ? 'policyId'
            """.formatted(successorProfileId))).isZero();

        assertThat(firstJsonDifference(jsonScalar("""
            SELECT evaluator_bindings_json
              FROM push_evaluator_profile_publications
             WHERE id = '%s'
            """.formatted(successorPublicationId)),
            MAPPER.valueToTree(successorArtifacts.publication().bindings()),
            "$.bindings"
        )).isNull();
        assertThat(firstJsonDifference(jsonScalar("""
            SELECT runtime_configuration_json
              FROM push_evaluator_profile_publications
             WHERE id = '%s'
            """.formatted(successorPublicationId)),
            persistedRuntimeConfiguration(
                successorArtifacts.publication(),
                successorArtifacts.persistedSnapshot()
                    .path("snapshotFingerprint")
                    .textValue()
            ),
            "$.runtime"
        )).isNull();
        assertThat(textScalar("""
            SELECT execution_plan_digest
              FROM push_evaluator_profile_publications
             WHERE id = '%s'
            """.formatted(successorPublicationId))).isEqualTo(
            successorArtifacts.publication().executionPlanDigest()
        );

        assertThat(uuidScalar("""
            SELECT profile_id
              FROM push_evaluation_profile_defaults
             WHERE project_id = '%s'
            """.formatted(PROJECT_ID))).isEqualTo(successorProfileId);
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluation_profile_events
             WHERE project_id = '%s'
               AND profile_id = '%s'
               AND event_type IN ('PROFILE_PUBLISHED', 'DEFAULT_CHANGED')
               AND reason_code = 'EXPLICIT_REFERENCE_MARKERS_V762'
            """.formatted(PROJECT_ID, successorProfileId))).isEqualTo(2);
    }

    @Test
    void preservesProjectReferenceBindingsAndUpdatesEveryExactPin()
        throws Exception {
        JsonNode baseBindings = MAPPER.valueToTree(
            baseArtifacts.publication().bindings()
        );
        JsonNode successorBindings = MAPPER.valueToTree(
            successorArtifacts.publication().bindings()
        );
        assertThat(successorBindings.size()).isEqualTo(baseBindings.size());

        for (String code : targetCodes) {
            JsonNode before = binding(baseBindings, code);
            JsonNode after = binding(successorBindings, code);
            assertThat(after.path("evaluatorVersionId").asText())
                .isNotEqualTo(before.path("evaluatorVersionId").asText());
            assertThat(after.path("evaluatorVersion").asInt())
                .isEqualTo(before.path("evaluatorVersion").asInt() + 1);
            assertThat(after.path("executionConfiguration"))
                .isEqualTo(before.path("executionConfiguration"));
            assertThat(after.path("executionConfiguration").path("inputs"))
                .anyMatch(input -> "PROJECT_REFERENCE".equals(
                    input.path("source").asText()
                ));
        }

        List<String> nonTargets = selectedCodes.stream()
            .filter(code -> !targetCodes.contains(code))
            .toList();
        assertThat(nonTargets).hasSize(55);
        for (String nonTarget : nonTargets) {
            assertThat(binding(successorBindings, nonTarget))
                .isEqualTo(binding(baseBindings, nonTarget));
        }

        assertThat(projectReferenceInputCount(baseBindings)).isEqualTo(64);
        assertThat(projectReferenceInputCount(successorBindings))
            .isEqualTo(64);
        assertExactProjectReferenceInputs(baseBindings);
        assertExactProjectReferenceInputs(successorBindings);
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_template_definitions definition
              JOIN push_evaluator_template_versions version
                ON version.id = definition.current_version_id
             CROSS JOIN LATERAL jsonb_array_elements(
                 version.runtime_configuration_json -> 'inputs'
             ) input
             WHERE definition.lifecycle_state = 'ACTIVE'
               AND definition.current_version_id =
                   definition.production_version_id
               AND input ->> 'source' = 'PROJECT_REFERENCE'
            """)).as("global evaluator runtime stays project-unbound")
            .isZero();

        JsonNode baseFormula = MAPPER.valueToTree(
            baseArtifacts.snapshot().form().scoreFormula()
        );
        JsonNode successorFormula = MAPPER.valueToTree(
            successorArtifacts.snapshot().form().scoreFormula()
        );
        int changedTargetFormulaPins = 0;
        for (String code : targetCodes) {
            JsonNode before = formulaWeight(baseFormula, code);
            JsonNode after = formulaWeight(successorFormula, code);
            if ("TOV_PRODUCT_SCENARIO_FIT".equals(code)) {
                assertThat(before.isMissingNode()).isTrue();
                assertThat(after.isMissingNode()).isTrue();
            } else {
                assertThat(after.path("evaluatorVersionId").asText())
                    .isNotEqualTo(before.path("evaluatorVersionId").asText());
                changedTargetFormulaPins++;
            }
        }
        assertThat(changedTargetFormulaPins).isEqualTo(39);
        for (String code : nonTargets) {
            assertThat(formulaWeight(successorFormula, code))
                .as("non-target formula pin " + code)
                .isEqualTo(formulaWeight(baseFormula, code));
        }
    }

    @Test
    void catalogShapeMatchesExpectedDynamicFixture() {
        assertThat(targetCodes).hasSize(40);
        assertThat(requiredReferenceCount).isEqualTo(64);
        assertThat(selectedCodes).hasSize(95);
        assertThat(targetLlmCount).isPositive();
        assertThat(targetDeterministicCount).isPositive();
    }

    @Test
    void recomputesEverySuccessorWithTheProductionRendererAndCompiler()
        throws Exception {
        List<StoredGlobalEvaluatorVersion> successors = loadHeads(targetCodes);
        assertThat(successors).hasSize(40);
        PushGlobalEvaluatorRenderer renderer =
            new PushGlobalEvaluatorRenderer();
        PushEvaluatorPromptCompiler compiler = new PushEvaluatorPromptCompiler(
            new PushEvaluatorPromptLintValidator(),
            new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
            )
        );
        ObjectMapper canonicalContent = MAPPER.copy().enable(
            SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS
        );
        int markerCount = 0;
        for (StoredGlobalEvaluatorVersion successor : successors) {
            String evaluatorCode = successor.definition().evaluatorCode();
            String rendered = renderer.render(
                evaluatorCode,
                successor.content(),
                successor.runtimeConfiguration()
            );
            assertThat(rendered)
                .as(evaluatorCode + " renderer parity")
                .isEqualTo(successor.compiledPrompt());
            assertThat(compiler.digest(compiler.encode(rendered)))
                .as(evaluatorCode + " prompt digest")
                .isEqualTo(successor.promptDigest());
            byte[] javaContentBytes = canonicalContent.writeValueAsBytes(
                successor.content()
            );
            String javaContentCanonical = new String(
                javaContentBytes,
                StandardCharsets.UTF_8
            );
            assertThat(sha256(javaContentBytes))
                .withFailMessage(() -> evaluatorCode
                    + " content digest; canonical difference: "
                    + sqlContentCanonicalDifference(
                        successor.content(),
                        javaContentCanonical
                    ))
                .isEqualTo(successor.contentDigest());
            List<EvaluatorPromptSlotLintIssue> recomputedLint = compiler.lint(
                rendered,
                successor.content().requiredReferenceTypes(),
                successor.runtimeConfiguration()
            );
            assertThat(firstJsonDifference(
                MAPPER.valueToTree(successor.lintIssues()),
                MAPPER.valueToTree(recomputedLint),
                "$[" + evaluatorCode + "].lint"
            )).withFailMessage(() -> evaluatorCode + " stored lint="
                + successor.lintIssues() + ", recomputed=" + recomputedLint)
                .isNull();
            for (ReferenceType referenceType
                : successor.content().requiredReferenceTypes()) {
                assertThat(rendered)
                    .as(evaluatorCode + ':' + referenceType)
                    .contains("{{reference:" + referenceType.name() + "}}");
                markerCount++;
            }
        }
        assertThat(markerCount).isEqualTo(64);
    }

    private static ProfileArtifacts compileArtifacts(
        List<StoredGlobalEvaluatorVersion> versions,
        UUID profileId,
        int profileVersion
    ) {
        List<StoredGlobalEvaluatorVersion> ordered = versions.stream()
            .sorted(Comparator.comparing(
                value -> value.definition().evaluatorCode()
            ))
            .toList();
        List<EvaluatorSelection> selections = ordered.stream()
            .map(value -> new EvaluatorSelection(
                value.definition().evaluatorCode(),
                value.versionId(),
                referenceBindings.getOrDefault(
                    value.definition().evaluatorCode(),
                    Map.of()
                ),
                referenceEntryBindings.getOrDefault(
                    value.definition().evaluatorCode(),
                    Map.of()
                ),
                true
            ))
            .toList();
        ScoreFormulaDefinition formula = scoreFormula(selections.stream()
            .filter(selection -> !"TOV_PRODUCT_SCENARIO_FIT".equals(
                selection.evaluatorCode()
            ))
            .toList());
        ConfigurableProfileForm preset =
            com.svedentsov.qa.pushquality.domain
                .PushProfileCatalogContracts.recommendedPreset();
        ConfigurableProfileForm legacyForm = new ConfigurableProfileForm(
            preset.schemaVersion(),
            "V762 explicit references",
            "Dynamic exact profile fixture.",
            preset.preset(),
            selections,
            formula
        );
        ConfigurableProfileForm compilableForm = new ConfigurableProfileForm(
            preset.schemaVersion(),
            "V762 explicit references",
            "Dynamic exact profile fixture.",
            preset.preset(),
            selections,
            formula,
            migratedCurrentBehaviorDecisionPolicy()
        );
        ProfileDraft draft = new ProfileDraft(
            DRAFT_ID,
            PROJECT_ID,
            FAMILY_ID,
            null,
            null,
            DraftStatus.DRAFT,
            1,
            compilableForm,
            ValidationState.VALID,
            List.of(),
            validator.fingerprint(compilableForm),
            ACTOR,
            NOW,
            ACTOR,
            NOW
        );
        Map<String, EvaluatorVersionBinding> versionsByCode = ordered.stream()
            .collect(Collectors.toMap(
                value -> value.definition().evaluatorCode(),
                value -> new EvaluatorVersionBinding(
                    value.versionId(),
                    value.version(),
                    value.promptDigest(),
                    new ModelBinding(
                        ModelBindingMode.PROJECT_DEFAULT,
                        null,
                        "model-binding-v1"
                    ),
                    value.definition().familyCode(),
                    value.definition().definitionRevision()
                ),
                (left, right) -> left,
                TreeMap::new
            ));
        PublicationSnapshot snapshot = legacyPolicylessSnapshot(
            profileCompiler.compile(draft, versionsByCode),
            legacyForm
        );
        JsonNode persistedSnapshot = legacyPersistedSnapshot(snapshot);

        List<EvaluatorBinding> bindings = ordered.stream().map(value -> {
            RuntimeConfiguration runtime =
                PushGlobalEvaluatorBindingConfiguration.bind(
                    value,
                    referenceBindings.getOrDefault(
                        value.definition().evaluatorCode(),
                        Map.of()
                    ),
                    referenceEntryBindings.getOrDefault(
                        value.definition().evaluatorCode(),
                        Map.of()
                    )
                );
            return new EvaluatorBinding(
                value.definition().evaluatorCode(),
                value.definition().familyCode(),
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                value.versionId(),
                value.version(),
                PushEvaluatorBindingDigest.calculate(value, runtime),
                "global-evaluator-version:" + value.versionId() + ":"
                    + value.version(),
                value.promptDigest(),
                runtime
            );
        }).toList();
        String promptDigest = compositePromptDigest(ordered);
        EvaluatorPromptLineage lineage = EvaluatorPromptLineage.materialized(
            bindings,
            promptDigest
        );
        ProfileScorePolicy scorePolicy = new ProfileScorePolicy(
            snapshot.score().weights(),
            snapshot.score().rowThreshold(),
            snapshot.score().batchThreshold(),
            snapshot.score().reaction(),
            snapshot.score().scoreFormula(),
            null
        );
        var runtime = new com.svedentsov.qa.pushquality.domain
            .PushEvaluatorProfileContracts.RuntimeConfiguration(
                com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorProfileContracts.RUNTIME_CONFIGURATION_VERSION,
                FAMILY_ID,
                snapshot.profileSchemaVersion(),
                snapshot.snapshotFingerprint(),
                "ADVISORY",
                scorePolicy,
                lineage
            );
        Publication publication = new PushEvaluatorProfilePublicationCompiler()
            .compileBindings(
                PROJECT_ID,
                profileId,
                profileVersion,
                bindings,
                runtime,
                NOW
            );
        return new ProfileArtifacts(snapshot, publication, persistedSnapshot);
    }

    private static PublicationSnapshot legacyPolicylessSnapshot(
        PublicationSnapshot compiled,
        ConfigurableProfileForm legacyForm
    ) {
        // V762 reads the pre-V866 profile shape.  Keep the authored formula
        // (which intentionally does not contain the later auto-assigned
        // standalone evaluator) and materialize the matching historical
        // score snapshot instead of retaining the current compiler output.
        ScoreBinding score = compiled.score();
        ScoreFormulaSnapshot legacyFormula = profileCompiler.compileScoreFormula(
            legacyForm.scoreFormula()
        );
        Map<String, Integer> legacyWeights = legacyForm.scoreFormula()
            .evaluatorWeights()
            .stream()
            .collect(Collectors.toMap(
                EvaluatorWeight::evaluatorCode,
                EvaluatorWeight::weight,
                (left, right) -> left,
                LinkedHashMap::new
            ));
        ScoreBinding legacyScore = new ScoreBinding(
            score.definitionVersion(),
            legacyFormula.formulaDigest(),
            score.reducerVersion(),
            score.formulaCode(),
            legacyFormula.snapshotVersion(),
            legacyFormula.formulaDigest(),
            legacyWeights,
            score.rowThreshold(),
            score.batchThreshold(),
            score.reaction(),
            legacyFormula
        );
        String formFingerprint = validator.fingerprint(legacyForm);
        Map<String, Object> unsigned = new LinkedHashMap<>();
        unsigned.put("snapshotVersion", compiled.snapshotVersion());
        unsigned.put("formSchemaVersion", compiled.formSchemaVersion());
        unsigned.put("profileSchemaVersion", compiled.profileSchemaVersion());
        unsigned.put("form", legacyForm);
        unsigned.put("formFingerprint", formFingerprint);
        unsigned.put("policy", compiled.policy());
        unsigned.put("score", legacyScore);
        unsigned.put("resolvedEvaluators", compiled.resolvedEvaluators());
        if (compiled.semanticClustering() != null) {
            unsigned.put("semanticClustering", compiled.semanticClustering());
        }
        PublicationSnapshot legacy = new PublicationSnapshot(
            compiled.snapshotVersion(),
            compiled.formSchemaVersion(),
            compiled.profileSchemaVersion(),
            legacyForm,
            formFingerprint,
            compiled.policy(),
            legacyScore,
            compiled.resolvedEvaluators(),
            compiled.semanticClustering(),
            persistedDigest(unsigned)
        );
        assertThat(profileCompiler.valid(legacy)).isTrue();
        return legacy;
    }

    /**
     * V762 persists the pre-V866 form shape. The current Java form no longer
     * has the retired allowances member, so this fixture restores the
     * historical true/true/true/false slots for the migration contract.
     * Keep that compatibility in the isolated migration fixture only.
     */
    private static JsonNode legacyPersistedSnapshot(
        PublicationSnapshot snapshot
    ) {
        ObjectNode persisted = (ObjectNode) MAPPER.valueToTree(snapshot);
        persisted.set("form", legacyFormJson(snapshot.form()));
        persisted.put(
            "formFingerprint",
            legacyFormFingerprint(snapshot.form())
        );
        persisted.remove("snapshotFingerprint");
        persisted.put("snapshotFingerprint", persistedDigest(persisted));
        return persisted;
    }

    private static JsonNode currentReaderSnapshot(JsonNode storedSnapshot) {
        ObjectNode readable = storedSnapshot.deepCopy();
        JsonNode form = readable.get("form");
        if (form != null && form.isObject()) {
            ((ObjectNode) form).remove("allowances");
        }
        readable.remove("snapshotFingerprint");
        readable.put("snapshotFingerprint", persistedDigest(readable));
        return readable;
    }

    private static ObjectNode legacyFormJson(ConfigurableProfileForm form) {
        ObjectNode persistedForm = (ObjectNode) MAPPER.valueToTree(form);
        ObjectNode allowances = MAPPER.createObjectNode();
        allowances.put("emojiAllowed", true);
        allowances.put("discountsAllowed", true);
        allowances.put("freeDeliveryAllowed", true);
        allowances.put("limitedUrgencyAllowed", false);
        persistedForm.set("allowances", allowances);
        return persistedForm;
    }

    private static String legacyFormFingerprint(
        ConfigurableProfileForm form
    ) {
        try {
            return sha256(
                MAPPER.writeValueAsBytes(
                    legacyFormFingerprintJson(form)
                )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not fingerprint V762 legacy profile form",
                error
            );
        }
    }

    private static ObjectNode legacyFormFingerprintJson(
        ConfigurableProfileForm form
    ) {
        ObjectNode source = legacyFormJson(form);
        ObjectNode result = MAPPER.createObjectNode();
        ObjectNode allowances = MAPPER.createObjectNode();
        allowances.set("discountsAllowed", source.path("allowances")
            .path("discountsAllowed"));
        allowances.set("emojiAllowed", source.path("allowances")
            .path("emojiAllowed"));
        allowances.set("freeDeliveryAllowed", source.path("allowances")
            .path("freeDeliveryAllowed"));
        allowances.set("limitedUrgencyAllowed", source.path("allowances")
            .path("limitedUrgencyAllowed"));
        result.set("allowances", allowances);
        result.set("description", source.path("description"));

        ArrayNode evaluatorBindings = result.putArray("evaluatorBindings");
        for (JsonNode sourceBinding : source.path("evaluatorBindings")) {
            ObjectNode binding = MAPPER.createObjectNode();
            binding.set("evaluatorCode", sourceBinding.path("evaluatorCode"));
            binding.set(
                "evaluatorVersionId",
                sourceBinding.path("evaluatorVersionId")
            );
            binding.set(
                "referenceBindings",
                legacyReferenceMap(sourceBinding.path("referenceBindings"))
            );
            binding.set(
                "referenceEntryBindings",
                legacyReferenceMap(
                    sourceBinding.path("referenceEntryBindings")
                )
            );
            evaluatorBindings.add(binding);
        }

        result.set("name", source.path("name"));
        result.set("preset", source.path("preset"));
        result.set("schemaVersion", source.path("schemaVersion"));
        JsonNode sourceFormula = source.get("scoreFormula");
        if (sourceFormula != null && !sourceFormula.isNull()) {
            ObjectNode formula = MAPPER.createObjectNode();
            ArrayNode displayBands = formula.putArray("displayBands");
            for (JsonNode sourceBand : sourceFormula.path("displayBands")) {
                ObjectNode band = MAPPER.createObjectNode();
                band.set("bandCode", sourceBand.path("bandCode"));
                band.set("colorToken", sourceBand.path("colorToken"));
                band.set("label", sourceBand.path("label"));
                band.set(
                    "lowerInclusive",
                    sourceBand.path("lowerInclusive")
                );
                band.set(
                    "upperExclusive",
                    sourceBand.path("upperExclusive")
                );
                displayBands.add(band);
            }
            ArrayNode evaluatorWeights = formula.putArray(
                "evaluatorWeights"
            );
            for (JsonNode sourceWeight
                : sourceFormula.path("evaluatorWeights")) {
                ObjectNode weight = MAPPER.createObjectNode();
                weight.set(
                    "evaluatorCode",
                    sourceWeight.path("evaluatorCode")
                );
                weight.set(
                    "evaluatorVersionId",
                    sourceWeight.path("evaluatorVersionId")
                );
                weight.set("groupId", sourceWeight.path("groupId"));
                weight.set("weight", sourceWeight.path("weight"));
                evaluatorWeights.add(weight);
            }
            ArrayNode groups = formula.putArray("groups");
            for (JsonNode sourceGroup : sourceFormula.path("groups")) {
                ObjectNode group = MAPPER.createObjectNode();
                group.set("groupId", sourceGroup.path("groupId"));
                group.set("label", sourceGroup.path("label"));
                group.set("order", sourceGroup.path("order"));
                group.set("weight", sourceGroup.path("weight"));
                groups.add(group);
            }
            formula.set(
                "minimumCoverage",
                sourceFormula.path("minimumCoverage")
            );
            formula.set(
                "missingResultPolicy",
                sourceFormula.path("missingResultPolicy")
            );
            formula.set("reducer", sourceFormula.path("reducer"));
            ObjectNode roundingPolicy = formula.putObject("roundingPolicy");
            roundingPolicy.set(
                "displayScale",
                sourceFormula.path("roundingPolicy").path("displayScale")
            );
            roundingPolicy.set(
                "mode",
                sourceFormula.path("roundingPolicy").path("mode")
            );
            formula.set("schemaVersion", sourceFormula.path("schemaVersion"));
            result.set("scoreFormula", formula);
        }
        return result;
    }

    private static ObjectNode legacyReferenceMap(JsonNode source) {
        ObjectNode result = MAPPER.createObjectNode();
        for (ReferenceType type : ReferenceType.values()) {
            JsonNode value = source.get(type.name());
            if (value != null) {
                result.set(type.name(), value);
            }
        }
        return result;
    }

    private static ScoreFormulaDefinition scoreFormula(
        List<EvaluatorSelection> selections
    ) {
        int baseWeight = 100 / selections.size();
        int remainder = 100 % selections.size();
        List<EvaluatorWeight> weights = new ArrayList<>();
        for (int index = 0; index < selections.size(); index++) {
            EvaluatorSelection selection = selections.get(index);
            weights.add(new EvaluatorWeight(
                selection.evaluatorCode(),
                selection.evaluatorVersionId(),
                "QUALITY",
                baseWeight + (index < remainder ? 1 : 0),
                EvaluatorAggregation.AVERAGE,
                true,
                true
            ));
        }
        return new ScoreFormulaDefinition(
            FORMULA_SCHEMA_VERSION,
            Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true, true)),
            weights,
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            new BigDecimal("0.80"),
            List.of(new DisplayBand(
                "QUALITY",
                "Quality",
                BigDecimal.ZERO,
                BigDecimal.ONE,
                "quality-neutral"
            )),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1),
            List.of()
        );
    }

    private static String compositePromptDigest(
        List<StoredGlobalEvaluatorVersion> versions
    ) {
        List<StoredGlobalEvaluatorVersion> llm = versions.stream()
            .filter(value -> value.runtimeConfiguration().mechanism()
                == ExecutionMechanism.LLM)
            .sorted(Comparator.comparing(
                value -> value.definition().evaluatorCode()
            ))
            .toList();
        assertThat(llm).isNotEmpty();
        if (llm.size() == 1) {
            return llm.getFirst().promptDigest();
        }
        String canonical = llm.stream().map(value ->
            value.definition().evaluatorCode() + '\n'
                + value.versionId() + '\n'
                + value.version() + '\n'
                + value.promptDigest() + '\n'
                + value.promptDigest() + '\n'
                + value.modelConfiguration().temperature().toPlainString()
                + '\n' + value.modelConfiguration().maxOutputTokens()
        ).collect(Collectors.joining("\n---\n"));
        return sha256(canonical);
    }

    private static void insertProject() throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, """
                INSERT INTO test_case_projects (id, name, created_by)
                VALUES (?, 'V762 production-like project', ?)
                """,
                PROJECT_ID,
                ACTOR
            );
        }
    }

    private static void insertBaseProfile(ProfileArtifacts artifacts)
        throws Exception {
        PublicationSnapshot snapshot = artifacts.snapshot();
        Publication publication = artifacts.publication();
        JsonNode persistedSnapshot = artifacts.persistedSnapshot();
        String persistedFormFingerprint = persistedSnapshot
            .path("formFingerprint")
            .textValue();
        String persistedSnapshotFingerprint = persistedSnapshot
            .path("snapshotFingerprint")
            .textValue();
        assertThat(persistedFormFingerprint).matches("[0-9a-f]{64}");
        assertThat(persistedSnapshotFingerprint).matches("[0-9a-f]{64}");
        try (Connection connection = connection()) {
            execute(connection, """
                INSERT INTO push_evaluation_profile_families (
                    id, project_id, stable_key, display_name, description,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                FAMILY_ID, PROJECT_ID, "v762-explicit-references",
                snapshot.form().name(), snapshot.form().description(),
                ACTOR, time(NOW), ACTOR, time(NOW)
            );
            execute(connection, """
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile,
                    brand_policy, rules_json, thresholds_json,
                    model_capability_profile, config_fingerprint,
                    created_by, created_at, updated_at
                ) VALUES (
                    ?, ?, ?, ?, 'PUBLISHED', ?, ?::jsonb, ?::jsonb,
                    ?::jsonb, ?::jsonb, ?::jsonb, ?, ?, ?, ?
                )
                """,
                BASE_PROFILE_ID, PROJECT_ID, snapshot.form().name(),
                BASE_PROFILE_VERSION,
                snapshot.profileSchemaVersion(),
                json(profileCompiler.profileMetadata(snapshot)),
                json(profileCompiler.brandPolicy(snapshot)),
                json(profileCompiler.rules(snapshot)),
                json(profileCompiler.thresholds(snapshot)),
                json(profileCompiler.modelCapabilityProfile(snapshot)),
                persistedSnapshotFingerprint, ACTOR, time(NOW), time(NOW)
            );
            execute(connection, """
                INSERT INTO push_evaluation_profile_version_bindings (
                    profile_id, project_id, profile_family_id,
                    availability_status, profile_schema_version,
                    published_at
                ) VALUES (?, ?, ?, 'PUBLISHED', ?, ?)
                """,
                BASE_PROFILE_ID, PROJECT_ID, FAMILY_ID,
                snapshot.profileSchemaVersion(), time(NOW)
            );
            execute(connection, """
                INSERT INTO push_profile_publication_snapshots (
                    project_id, profile_id, profile_family_id,
                    snapshot_version, form_schema_version,
                    profile_schema_version, form_fingerprint,
                    snapshot_fingerprint, policy_version, policy_digest,
                    rule_catalog_digest, score_definition_version,
                    score_definition_digest, publication_snapshot_json,
                    created_by, created_at
                ) VALUES (
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb,
                    ?, ?
                )
                """,
                PROJECT_ID, BASE_PROFILE_ID, FAMILY_ID,
                snapshot.snapshotVersion(), snapshot.formSchemaVersion(),
                snapshot.profileSchemaVersion(), persistedFormFingerprint,
                persistedSnapshotFingerprint,
                snapshot.policy().policyVersion(),
                snapshot.policy().policyDigest(),
                snapshot.policy().ruleCatalogDigest(),
                snapshot.score().definitionVersion(),
                snapshot.score().definitionDigest(),
                json(persistedSnapshot), ACTOR, time(NOW)
            );
            execute(connection, """
                INSERT INTO push_evaluator_profile_publications (
                    id, project_id, profile_id, profile_version,
                    publication_version, evaluator_bindings_json,
                    execution_plan_digest, runtime_configuration_json,
                    published_by, published_at
                ) VALUES (
                    ?, ?, ?, ?, ?, ?::jsonb, ?, ?::jsonb, ?, ?
                )
                """,
                BASE_PUBLICATION_ID, PROJECT_ID, BASE_PROFILE_ID,
                BASE_PROFILE_VERSION,
                publication.publicationVersion(),
                json(publication.bindings()),
                publication.executionPlanDigest(),
                json(persistedRuntimeConfiguration(
                    publication,
                    persistedSnapshotFingerprint
                )),
                ACTOR, time(NOW)
            );
            execute(connection, """
                INSERT INTO push_evaluation_profile_defaults (
                    project_id, profile_family_id, profile_id, set_by, set_at
                ) VALUES (?, ?, ?, ?, ?)
                """,
                PROJECT_ID, FAMILY_ID, BASE_PROFILE_ID, ACTOR, time(NOW)
            );
            execute(connection, """
                INSERT INTO push_evaluator_profile_default_events (
                    id, project_id, publication_id, selected_by, selected_at
                ) VALUES (?, ?, ?, ?, ?)
                """,
                BASE_DEFAULT_EVENT_ID, PROJECT_ID, BASE_PUBLICATION_ID,
                ACTOR, time(NOW)
            );
        }
    }

    private static List<StoredGlobalEvaluatorVersion> loadTargetHeads()
        throws Exception {
        return loadHeadsByPredicate("""
            jsonb_array_length(coalesce(
                version.content_json -> 'requiredReferenceTypes',
                '[]'::jsonb
            )) > 0
            AND EXISTS (
                SELECT 1
                  FROM jsonb_array_elements_text(
                      version.content_json -> 'requiredReferenceTypes'
                  ) reference_type
                 WHERE position(
                     '{{reference:' || reference_type || '}}'
                     IN version.compiled_prompt
                 ) = 0
            )
            """);
    }

    private static void augmentMissingLiveDefinitions() throws Exception {
        assertThat(LIVE_ACTIVE_CODES).hasSize(95);
        List<StoredGlobalEvaluatorVersion> existing =
            loadHeadsByPredicate("TRUE");
        Set<String> existingCodes = existing.stream()
            .map(value -> value.definition().evaluatorCode())
            .collect(Collectors.toSet());
        assertThat(LIVE_ACTIVE_CODES).containsAll(existingCodes);
        List<String> missingCodes = LIVE_ACTIVE_CODES.stream()
            .filter(code -> !existingCodes.contains(code))
            .sorted()
            .toList();
        assertThat(missingCodes).hasSize(23);

        StoredGlobalEvaluatorVersion llmSource = loadHeads(List.of(
            "TOV_ALCOHOL_REFERENCE"
        )).getFirst();
        StoredGlobalEvaluatorVersion deterministicSource = existing.stream()
            .filter(value -> value.runtimeConfiguration().mechanism()
                != ExecutionMechanism.LLM)
            .findFirst()
            .orElseThrow();
        assertThat(llmSource.runtimeConfiguration().mechanism())
            .isEqualTo(ExecutionMechanism.LLM);
        assertThat(deterministicSource.runtimeConfiguration().mechanism())
            .isNotEqualTo(ExecutionMechanism.LLM);

        for (String evaluatorCode : missingCodes) {
            StoredGlobalEvaluatorVersion source =
                LIVE_LLM_REFERENCE_CODES.contains(evaluatorCode)
                    ? llmSource
                    : deterministicSource;
            insertLiveLikeDefinition(
                evaluatorCode,
                source,
                LIVE_REQUIRED_REFERENCES.getOrDefault(
                    evaluatorCode,
                    Set.of()
                )
            );
        }
        assertThat(loadHeadsByPredicate("TRUE").stream()
            .map(value -> value.definition().evaluatorCode())
            .collect(Collectors.toSet()))
            .isEqualTo(LIVE_ACTIVE_CODES);
    }

    private static void insertLiveLikeDefinition(
        String evaluatorCode,
        StoredGlobalEvaluatorVersion source,
        Set<ReferenceType> requiredReferences
    ) throws Exception {
        UUID versionId = UUID.nameUUIDFromBytes(
            ("v762-live-like-definition-version:" + evaluatorCode)
                .getBytes(StandardCharsets.UTF_8)
        );
        ObjectNode content = (ObjectNode) MAPPER.valueToTree(source.content());
        ArrayNode references = MAPPER.createArrayNode();
        requiredReferences.stream()
            .sorted(Comparator.comparing(ReferenceType::name))
            .map(ReferenceType::name)
            .forEach(references::add);
        content.set("requiredReferenceTypes", references);

        try (Connection connection = connection()) {
            connection.setAutoCommit(false);
            try {
                execute(connection, """
                    INSERT INTO push_evaluator_template_definitions (
                        evaluator_code, family_code, label, description,
                        lifecycle_state, definition_revision,
                        current_version_id, production_version_id,
                        idempotency_key_hash, request_fingerprint,
                        created_by, created_at, updated_by, updated_at
                    ) VALUES (
                        ?, ?, ?, ?, 'DRAFT', 1, NULL, NULL,
                        ?, ?, 'v762-live-like-fixture', ?,
                        'v762-live-like-fixture', ?
                    )
                    """,
                    evaluatorCode,
                    source.definition().familyCode(),
                    "Live-like " + evaluatorCode,
                    "Production-like V762 fixture for " + evaluatorCode,
                    sha256("v762-live-like-definition:" + evaluatorCode),
                    sha256("v762-live-like-definition-request:"
                        + evaluatorCode),
                    time(NOW),
                    time(NOW)
                );
                execute(connection, """
                    INSERT INTO push_evaluator_template_versions (
                        id, evaluator_code, version_number,
                        base_version_id, content_version, content_json,
                        compiled_prompt, content_digest, prompt_digest,
                        model_configuration_json,
                        runtime_configuration_json, lint_issues_json,
                        idempotency_key_hash, request_fingerprint,
                        created_by, created_at
                    ) VALUES (
                        ?, ?, 1, NULL, ?, ?::jsonb, ?,
                        encode(digest(convert_to(
                            ?::jsonb::text, 'UTF8'
                        ), 'sha256'), 'hex'),
                        ?, ?::jsonb, ?::jsonb, ?::jsonb,
                        ?, ?, 'v762-live-like-fixture', ?
                    )
                    """,
                    versionId,
                    evaluatorCode,
                    source.content().contentVersion(),
                    json(content),
                    source.compiledPrompt(),
                    json(content),
                    source.promptDigest(),
                    json(source.modelConfiguration()),
                    json(source.runtimeConfiguration()),
                    json(source.lintIssues()),
                    sha256("v762-live-like-version:" + evaluatorCode),
                    sha256("v762-live-like-version-request:" + evaluatorCode),
                    time(NOW)
                );
                execute(connection, """
                    UPDATE push_evaluator_template_definitions
                       SET lifecycle_state = 'ACTIVE',
                           current_version_id = ?,
                           production_version_id = ?,
                           definition_revision = 2,
                           updated_by = 'v762-live-like-fixture',
                           updated_at = ?
                     WHERE evaluator_code = ?
                       AND lifecycle_state = 'DRAFT'
                       AND definition_revision = 1
                       AND current_version_id IS NULL
                       AND production_version_id IS NULL
                    """,
                    versionId,
                    versionId,
                    time(NOW),
                    evaluatorCode
                );
                connection.commit();
            } catch (Exception error) {
                connection.rollback();
                throw error;
            }
        }
    }

    private static void alignCatalogWithLiveReferenceManifest()
        throws Exception {
        List<StoredGlobalEvaluatorVersion> activeHeads =
            loadHeadsByPredicate("TRUE");
        assertThat(activeHeads).hasSize(95);
        assertThat(LIVE_REQUIRED_REFERENCES).hasSize(40);
        assertThat(LIVE_REQUIRED_REFERENCES.values().stream()
            .mapToInt(Set::size)
            .sum()).isEqualTo(64);
        assertThat(activeHeads.stream()
            .map(value -> value.definition().evaluatorCode())
            .collect(Collectors.toSet()))
            .containsAll(LIVE_REQUIRED_REFERENCES.keySet());
        ObjectNode canonicalRenderer = activeHeads.stream()
            .map(value -> value.content().rendererConfiguration())
            .filter(java.util.Objects::nonNull)
            .filter(value -> "push-evaluator-template-renderer-configuration-v3"
                .equals(value.configurationVersion()))
            .filter(value -> value.additionalInstructions() != null)
            .findFirst()
            .map(value -> (ObjectNode) MAPPER.valueToTree(value))
            .orElseThrow();
        RuntimeConfiguration llmRuntime = activeHeads.stream()
            .map(StoredGlobalEvaluatorVersion::runtimeConfiguration)
            .filter(value -> value.mechanism() == ExecutionMechanism.LLM)
            .findFirst()
            .orElseThrow();
        RuntimeConfiguration deterministicRuntime = activeHeads.stream()
            .map(StoredGlobalEvaluatorVersion::runtimeConfiguration)
            .filter(value -> value.mechanism() != ExecutionMechanism.LLM)
            .findFirst()
            .orElseThrow();

        int changed = 0;
        for (StoredGlobalEvaluatorVersion head : activeHeads) {
            String evaluatorCode = head.definition().evaluatorCode();
            Set<ReferenceType> expected = LIVE_REQUIRED_REFERENCES
                .getOrDefault(evaluatorCode, Set.of());
            boolean target = !expected.isEmpty();
            if (head.content().requiredReferenceTypes().equals(expected)
                && !target) {
                continue;
            }
            publishLiveLikeReferenceSuccessor(
                head,
                expected,
                target ? canonicalRenderer : null,
                target
                    ? (LIVE_LLM_REFERENCE_CODES.contains(evaluatorCode)
                        ? llmRuntime
                        : deterministicRuntime)
                    : head.runtimeConfiguration()
            );
            changed++;
        }
        assertThat(changed).isPositive();

        List<StoredGlobalEvaluatorVersion> aligned =
            loadHeadsByPredicate("TRUE");
        assertThat(aligned).hasSize(95);
        assertThat(aligned.stream().collect(Collectors.toMap(
            value -> value.definition().evaluatorCode(),
            value -> value.content().requiredReferenceTypes()
        ))).containsAllEntriesOf(LIVE_REQUIRED_REFERENCES);
        assertThat(aligned.stream()
            .filter(value -> !LIVE_REQUIRED_REFERENCES.containsKey(
                value.definition().evaluatorCode()
            ))
            .allMatch(value -> value.content().requiredReferenceTypes()
                .isEmpty())).isTrue();
    }

    private static void publishLiveLikeReferenceSuccessor(
        StoredGlobalEvaluatorVersion head,
        Set<ReferenceType> requiredReferences,
        ObjectNode rendererTemplate,
        RuntimeConfiguration runtimeConfiguration
    ) throws Exception {
        String evaluatorCode = head.definition().evaluatorCode();
        UUID successorId = UUID.nameUUIDFromBytes(
            ("v762-live-like-reference-head:" + evaluatorCode)
                .getBytes(StandardCharsets.UTF_8)
        );
        ObjectNode successorContent = (ObjectNode) MAPPER.valueToTree(
            head.content()
        );
        ArrayNode references = MAPPER.createArrayNode();
        requiredReferences.stream()
            .sorted(Comparator.comparing(ReferenceType::name))
            .map(ReferenceType::name)
            .forEach(references::add);
        successorContent.set("requiredReferenceTypes", references);
        if (rendererTemplate != null) {
            ObjectNode renderer = rendererTemplate.deepCopy();
            renderer.put("promptTemplate", "{{additionalInstructions}}");
            renderer.put("additionalInstructions", head.compiledPrompt());
            successorContent.set("rendererConfiguration", renderer);
        }

        try (Connection connection = connection()) {
            connection.setAutoCommit(false);
            try {
                execute(connection, """
                    INSERT INTO push_evaluator_template_versions (
                        id, evaluator_code, version_number,
                        base_version_id, content_version, content_json,
                        compiled_prompt, content_digest, prompt_digest,
                        model_configuration_json,
                        runtime_configuration_json, lint_issues_json,
                        idempotency_key_hash, request_fingerprint,
                        created_by, created_at
                    )
                    SELECT ?, source.evaluator_code,
                           (
                               SELECT max(candidate.version_number) + 1
                                 FROM push_evaluator_template_versions candidate
                                WHERE candidate.evaluator_code =
                                      source.evaluator_code
                           ),
                           source.id, source.content_version, ?::jsonb,
                           source.compiled_prompt,
                           encode(digest(convert_to(
                               ?::jsonb::text, 'UTF8'
                           ), 'sha256'), 'hex'),
                           source.prompt_digest,
                           source.model_configuration_json,
                           ?::jsonb,
                           source.lint_issues_json,
                           ?, ?, 'v762-live-like-fixture',
                           statement_timestamp()
                      FROM push_evaluator_template_versions source
                     WHERE source.id = ?
                       AND source.evaluator_code = ?
                    """,
                    successorId,
                    json(successorContent),
                    json(successorContent),
                    json(runtimeConfiguration),
                    sha256("v762-live-like-idempotency:" + evaluatorCode),
                    sha256("v762-live-like-request:" + evaluatorCode),
                    head.versionId(),
                    evaluatorCode
                );
                execute(connection, """
                    UPDATE push_evaluator_template_definitions
                       SET current_version_id = ?,
                           production_version_id = ?,
                           definition_revision = definition_revision + 1,
                           updated_by = 'v762-live-like-fixture',
                           updated_at = greatest(
                               updated_at,
                               statement_timestamp()
                           )
                     WHERE evaluator_code = ?
                       AND lifecycle_state = 'ACTIVE'
                       AND definition_revision = ?
                       AND current_version_id = ?
                       AND production_version_id = ?
                    """,
                    successorId,
                    successorId,
                    evaluatorCode,
                    head.definition().definitionRevision(),
                    head.versionId(),
                    head.versionId()
                );
                connection.commit();
            } catch (Exception error) {
                connection.rollback();
                throw error;
            }
        }
    }

    private static Set<ReferenceType> refs(ReferenceType... values) {
        return Set.of(values);
    }

    private static List<StoredGlobalEvaluatorVersion> loadHeads(
        List<String> codes
    ) throws Exception {
        String quoted = codes.stream()
            .map(code -> "'" + code.replace("'", "''") + "'")
            .collect(Collectors.joining(","));
        return loadHeadsByPredicate(
            "definition.evaluator_code IN (" + quoted + ")"
        );
    }

    private static List<StoredGlobalEvaluatorVersion> loadHeadsByPredicate(
        String predicate
    ) throws Exception {
        List<StoredGlobalEvaluatorVersion> values = new ArrayList<>();
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT definition.evaluator_code,
                        definition.family_code,
                        definition.label,
                        definition.description,
                        definition.lifecycle_state,
                        definition.definition_revision,
                        definition.current_version_id,
                        definition.production_version_id,
                        definition.created_by,
                        definition.created_at,
                        definition.updated_by,
                        definition.updated_at,
                        version.id,
                        version.version_number,
                        version.base_version_id,
                        version.content_json::text,
                        version.compiled_prompt,
                        version.content_digest,
                        version.prompt_digest,
                        version.model_configuration_json::text,
                        version.runtime_configuration_json::text,
                        version.lint_issues_json::text,
                        version.created_by,
                        version.created_at
                   FROM push_evaluator_template_definitions definition
                   JOIN push_evaluator_template_versions version
                     ON version.id = definition.current_version_id
                    AND version.id = definition.production_version_id
                  WHERE definition.lifecycle_state = 'ACTIVE'
                    AND (""" + predicate + ")\n"
                    + " ORDER BY definition.evaluator_code")) {
            while (rows.next()) {
                StoredGlobalEvaluatorDefinition definition =
                    new StoredGlobalEvaluatorDefinition(
                        rows.getString(1),
                        rows.getString(2),
                        rows.getString(3),
                        rows.getString(4),
                        LifecycleState.valueOf(rows.getString(5)),
                        rows.getLong(6),
                        rows.getObject(7, UUID.class),
                        rows.getObject(8, UUID.class),
                        rows.getString(9),
                        rows.getTimestamp(10).toInstant(),
                        rows.getString(11),
                        rows.getTimestamp(12).toInstant()
                    );
                values.add(new StoredGlobalEvaluatorVersion(
                    definition,
                    rows.getObject(13, UUID.class),
                    rows.getInt(14),
                    rows.getObject(15, UUID.class),
                    MAPPER.readValue(
                        rows.getString(16),
                        GlobalEvaluatorContent.class
                    ),
                    rows.getString(17),
                    rows.getString(18),
                    rows.getString(19),
                    MAPPER.readValue(
                        rows.getString(20),
                        ModelConfiguration.class
                    ),
                    MAPPER.readValue(
                        rows.getString(21),
                        RuntimeConfiguration.class
                    ),
                    List.of(MAPPER.readValue(
                        rows.getString(22),
                        EvaluatorPromptSlotLintIssue[].class
                    )),
                    true,
                    true,
                    rows.getString(23),
                    rows.getTimestamp(24).toInstant()
                ));
            }
        }
        return List.copyOf(values);
    }

    private static Map<String, Map<ReferenceType, UUID>> referenceBindings(
        List<StoredGlobalEvaluatorVersion> versions
    ) {
        Map<String, Map<ReferenceType, UUID>> result = new TreeMap<>();
        for (StoredGlobalEvaluatorVersion version : versions) {
            Map<ReferenceType, UUID> references = new TreeMap<>();
            for (ReferenceType type : version.content()
                .requiredReferenceTypes()) {
                references.put(type, UUID.nameUUIDFromBytes(
                    ("v762-reference:" + type.name())
                        .getBytes(StandardCharsets.UTF_8)
                ));
            }
            result.put(version.definition().evaluatorCode(), Map.copyOf(
                references
            ));
        }
        return Map.copyOf(result);
    }

    private static Map<String, Map<ReferenceType, List<UUID>>>
        referenceEntryBindings(List<StoredGlobalEvaluatorVersion> versions) {
        List<String> selectedPairs = versions.stream()
            .flatMap(version -> version.content().requiredReferenceTypes()
                .stream().map(type -> version.definition().evaluatorCode()
                    + ':' + type.name()))
            .sorted()
            .limit(20)
            .toList();
        assertThat(selectedPairs).hasSize(20);
        Map<String, Map<ReferenceType, List<UUID>>> result = new TreeMap<>();
        for (StoredGlobalEvaluatorVersion version : versions) {
            String evaluatorCode = version.definition().evaluatorCode();
            Map<ReferenceType, List<UUID>> references = new TreeMap<>();
            for (ReferenceType type : version.content()
                .requiredReferenceTypes()) {
                String pair = evaluatorCode + ':' + type.name();
                int selectedIndex = selectedPairs.indexOf(pair);
                if (selectedIndex >= 0) {
                    List<UUID> entryIds = new ArrayList<>();
                    entryIds.add(UUID.nameUUIDFromBytes(
                        ("v762-reference-entry:" + pair + ":1")
                            .getBytes(StandardCharsets.UTF_8)
                    ));
                    if (selectedIndex < 11) {
                        entryIds.add(UUID.nameUUIDFromBytes(
                            ("v762-reference-entry:" + pair + ":2")
                                .getBytes(StandardCharsets.UTF_8)
                        ));
                    }
                    references.put(type, entryIds.stream().sorted().toList());
                }
            }
            result.put(evaluatorCode, Map.copyOf(references));
        }
        assertThat(result.values().stream().mapToInt(Map::size).sum())
            .isEqualTo(20);
        assertThat(result.values().stream()
            .flatMap(value -> value.values().stream())
            .mapToInt(List::size).sum()).isEqualTo(31);
        return Map.copyOf(result);
    }

    private static Map<UUID, String> immutableRows(List<String> codes)
        throws SQLException {
        Map<UUID, String> result = new LinkedHashMap<>();
        String quoted = codes.stream()
            .map(code -> "'" + code.replace("'", "''") + "'")
            .collect(Collectors.joining(","));
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT version.id, to_jsonb(version)::text
                   FROM push_evaluator_template_versions version
                  WHERE version.evaluator_code IN (""" + quoted + ")\n"
                    + " ORDER BY version.id")) {
            while (rows.next()) {
                UUID id = rows.getObject(1, UUID.class);
                if (!"explicit-reference-markers-v762".equals(
                    MAPPER.readTree(rows.getString(2))
                        .path("created_by").asText()
                )) {
                    result.put(id, rows.getString(2));
                }
            }
        } catch (Exception error) {
            if (error instanceof SQLException sql) {
                throw sql;
            }
            throw new IllegalStateException(error);
        }
        return Map.copyOf(result);
    }

    private static Map<String, String> immutableDefinitionRows(
        List<String> codes
    ) throws SQLException {
        Map<String, String> result = new TreeMap<>();
        String quoted = quotedCodes(codes);
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT evaluator_code, to_jsonb(definition)::text
                   FROM push_evaluator_template_definitions definition
                  WHERE evaluator_code IN (""" + quoted + ")\n"
                     + " ORDER BY evaluator_code")) {
            while (rows.next()) {
                result.put(rows.getString(1), rows.getString(2));
            }
        }
        return Map.copyOf(result);
    }

    private static Map<UUID, String> immutableVersionRows(List<String> codes)
        throws SQLException {
        Map<UUID, String> result = new LinkedHashMap<>();
        String quoted = quotedCodes(codes);
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT id, to_jsonb(version)::text
                   FROM push_evaluator_template_versions version
                  WHERE evaluator_code IN (""" + quoted + ")\n"
                     + " ORDER BY id")) {
            while (rows.next()) {
                result.put(
                    rows.getObject(1, UUID.class),
                    rows.getString(2)
                );
            }
        }
        return Map.copyOf(result);
    }

    private static String quotedCodes(List<String> codes) {
        return codes.stream()
            .map(code -> "'" + code.replace("'", "''") + "'")
            .collect(Collectors.joining(","));
    }

    private static JsonNode binding(JsonNode bindings, String code) {
        for (JsonNode binding : bindings) {
            if (code.equals(binding.path("evaluatorCode").asText())) {
                return binding;
            }
        }
        throw new IllegalArgumentException("Missing binding " + code);
    }

    private static int projectReferenceInputCount(JsonNode bindings) {
        int count = 0;
        for (JsonNode binding : bindings) {
            for (JsonNode input : binding.path("executionConfiguration")
                .path("inputs")) {
                if ("PROJECT_REFERENCE".equals(input.path("source").asText())) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void assertExactProjectReferenceInputs(JsonNode bindings) {
        int verified = 0;
        for (String evaluatorCode : targetCodes) {
            Map<ReferenceType, UUID> expectedVersions = referenceBindings.get(
                evaluatorCode
            );
            Map<ReferenceType, List<UUID>> expectedEntries =
                referenceEntryBindings.get(evaluatorCode);
            Map<ReferenceType, JsonNode> actual = new TreeMap<>();
            for (JsonNode input : binding(bindings, evaluatorCode)
                .path("executionConfiguration").path("inputs")) {
                if ("PROJECT_REFERENCE".equals(
                    input.path("source").asText())) {
                    actual.put(
                        ReferenceType.valueOf(
                            input.path("referenceType").asText()
                        ),
                        input
                    );
                }
            }
            assertThat(actual.keySet())
                .as(evaluatorCode + " reference types")
                .containsExactlyInAnyOrderElementsOf(
                    expectedVersions.keySet()
                );
            for (Map.Entry<ReferenceType, UUID> expected
                : expectedVersions.entrySet()) {
                JsonNode input = actual.get(expected.getKey());
                assertThat(input.path("referenceVersionId").asText())
                    .as(evaluatorCode + ':' + expected.getKey())
                    .isEqualTo(expected.getValue().toString());
                List<UUID> entryIds = expectedEntries.get(expected.getKey());
                if (entryIds == null) {
                    assertThat(input.has("referenceEntryIds"))
                        .as(evaluatorCode + ':' + expected.getKey()
                            + " has no entry selection")
                        .isFalse();
                } else {
                    assertThat(input.path("referenceEntryIds"))
                        .as(evaluatorCode + ':' + expected.getKey()
                            + " entry selection")
                        .isEqualTo(MAPPER.valueToTree(entryIds));
                }
                verified++;
            }
        }
        assertThat(verified).isEqualTo(64);
        assertThat(referenceEntryBindings.values().stream()
            .mapToInt(Map::size).sum()).isEqualTo(20);
        assertThat(referenceEntryBindings.values().stream()
            .flatMap(value -> value.values().stream())
            .mapToInt(List::size).sum()).isEqualTo(31);
    }

    private static JsonNode formulaWeight(JsonNode formula, String code) {
        for (JsonNode weight : formula.path("evaluatorWeights")) {
            if (code.equals(weight.path("evaluatorCode").asText())) {
                return weight;
            }
        }
        return MAPPER.getNodeFactory().missingNode();
    }

    private static void migrateTo(String target) {
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .target(target)
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        assertThat(PushQualityMigrationTestSupport.migrateAllPending(flyway))
            .isPositive();
        flyway.validate();
    }

    private static void migrateCatalogToV761() throws SQLException {
        migrateTo("637");
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            PushQualityMigrationPostgresTest
                .insertExternallyPublishedGlobalEvaluatorBases(statement);
        }
        migrateTo("642");
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            PushQualityMigrationPostgresTest
                .normalizeExternalCatalogPublicationTimes(statement);
            PushQualityMigrationPostgresTest
                .insertExternallyPublishedCurrentVersions(statement);
        }
        migrateTo("656");
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            PushQualityMigrationPostgresTest
                .insertExternallyCompactedUserBenefitVersion(statement);
        }
        migrateTo("761");
    }

    private static void execute(
        Connection connection,
        String sql,
        Object... values
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + 1, values[index]);
            }
            assertThat(statement.executeUpdate()).isOne();
        }
    }

    private static Connection connection() throws SQLException {
        return POSTGRES.createConnection("");
    }

    private static long scalar(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String textScalar(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static UUID uuidScalar(String sql) throws SQLException {
        return UUID.fromString(textScalar(sql));
    }

    private static JsonNode jsonScalar(String sql) throws Exception {
        return MAPPER.readTree(textScalar(sql));
    }

    private static OffsetDateTime time(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private static String json(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static ObjectNode persistedRuntimeConfiguration(
        Publication publication,
        String snapshotFingerprint
    ) {
        ObjectNode runtime = (ObjectNode) MAPPER.valueToTree(
            publication.runtimeConfiguration()
        );
        runtime.put("profileConfigFingerprint", snapshotFingerprint);
        return runtime;
    }

    private static String persistedDigest(Object value) {
        try {
            JsonNode tree = canonicalTree(MAPPER.valueToTree(value));
            return sha256(MAPPER.writeValueAsBytes(tree));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static JsonNode canonicalTree(JsonNode value) {
        if (value.isObject()) {
            ObjectNode result = MAPPER.createObjectNode();
            List<String> fields = new ArrayList<>();
            value.fieldNames().forEachRemaining(fields::add);
            fields.stream().sorted().forEach(name ->
                result.set(name, canonicalTree(value.get(name)))
            );
            return result;
        }
        if (value.isArray()) {
            ArrayNode result = MAPPER.createArrayNode();
            value.forEach(item -> result.add(canonicalTree(item)));
            return result;
        }
        return value.deepCopy();
    }

    private static String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    value
                )
            );
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static String sqlContentCanonicalDifference(
        GlobalEvaluatorContent content,
        String javaCanonical
    ) {
        try (var resource = PushExplicitReferenceMarkersV762PostgresTest.class
            .getResourceAsStream(
                "/db/migration/"
                    + "V762__Publish_explicit_evaluator_reference_markers.sql"
            )) {
            assertThat(resource).isNotNull();
            String migration = new String(
                resource.readAllBytes(),
                StandardCharsets.UTF_8
            );
            String startMarker = "CREATE OR REPLACE FUNCTION pg_temp."
                + "push_v762_canonical_json";
            String endMarker = "$content_canonical_v762$;";
            int start = migration.indexOf(startMarker);
            int end = migration.indexOf(endMarker, start);
            assertThat(start).isGreaterThanOrEqualTo(0);
            assertThat(end).isGreaterThan(start);
            String functions = migration.substring(
                start,
                end + endMarker.length()
            );
            try (Connection connection = connection();
                 Statement statement = connection.createStatement()) {
                statement.execute(functions);
                try (PreparedStatement query = connection.prepareStatement(
                    "SELECT pg_temp.push_v762_content_canonical(?::jsonb)"
                )) {
                    query.setString(1, json(content));
                    try (ResultSet result = query.executeQuery()) {
                        assertThat(result.next()).isTrue();
                        return firstStringDifference(
                            result.getString(1),
                            javaCanonical
                        );
                    }
                }
            }
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not compare Java and SQL content canonical forms",
                error
            );
        }
    }

    private static String firstStringDifference(String sql, String java) {
        int limit = Math.min(sql.length(), java.length());
        for (int index = 0; index < limit; index++) {
            if (sql.charAt(index) != java.charAt(index)) {
                int start = Math.max(0, index - 80);
                int sqlEnd = Math.min(sql.length(), index + 160);
                int javaEnd = Math.min(java.length(), index + 160);
                return "index=" + index + ", SQL="
                    + sql.substring(start, sqlEnd) + ", Java="
                    + java.substring(start, javaEnd);
            }
        }
        return "commonPrefix=" + limit + ", sqlLength=" + sql.length()
            + ", javaLength=" + java.length();
    }

    private static String firstJsonDifference(
        JsonNode actual,
        JsonNode expected,
        String path
    ) {
        if (actual == null || expected == null) {
            return actual == expected ? null
                : path + ": actual=" + actual + ", expected=" + expected;
        }
        if (actual.getNodeType() != expected.getNodeType()) {
            return path + ": actual=" + actual + ", expected=" + expected;
        }
        if (actual.isObject()) {
            Set<String> actualFields = new java.util.TreeSet<>();
            actual.fieldNames().forEachRemaining(actualFields::add);
            Set<String> expectedFields = new java.util.TreeSet<>();
            expected.fieldNames().forEachRemaining(expectedFields::add);
            if (!actualFields.equals(expectedFields)) {
                return path + ": actualFields=" + actualFields
                    + ", expectedFields=" + expectedFields;
            }
            for (String field : actualFields) {
                String difference = firstJsonDifference(
                    actual.get(field),
                    expected.get(field),
                    path + '.' + field
                );
                if (difference != null) {
                    return difference;
                }
            }
            return null;
        }
        if (actual.isArray()) {
            if (actual.size() != expected.size()) {
                return path + ": actualSize=" + actual.size()
                    + ", expectedSize=" + expected.size();
            }
            for (int index = 0; index < actual.size(); index++) {
                String difference = firstJsonDifference(
                    actual.get(index),
                    expected.get(index),
                    path + '[' + index + ']'
                );
                if (difference != null) {
                    return difference;
                }
            }
            return null;
        }
        if (actual.isNumber() && expected.isNumber()) {
            return actual.decimalValue().compareTo(
                expected.decimalValue()
            ) == 0 ? null
                : path + ": actual=" + actual + ", expected=" + expected;
        }
        return actual.equals(expected) ? null
            : path + ": actual=" + actual + ", expected=" + expected;
    }

    private record ProfileArtifacts(
        PublicationSnapshot snapshot,
        Publication publication,
        JsonNode persistedSnapshot
    ) {
    }

}
