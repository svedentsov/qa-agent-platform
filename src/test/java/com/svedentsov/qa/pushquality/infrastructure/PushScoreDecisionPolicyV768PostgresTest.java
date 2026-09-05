package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushProfileDraftValidator;
import com.svedentsov.qa.pushquality.application.PushProfilePublicationCompiler;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayBand;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayRoundingMode;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorAggregation;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorWeight;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.GroupAggregation;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.MissingResultPolicy;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.Reducer;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.RoundingPolicy;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreFormulaDefinition;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreGroup;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurablePresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.migratedCurrentBehaviorDecisionPolicy;

import static com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog.HISTORICAL;
import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PushScoreDecisionPolicyV768PostgresTest {

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_push_score_policy_v768")
            .withUsername("qa")
            .withPassword("qa");
    private static final ObjectMapper MAPPER = new ObjectMapper()
        .findAndRegisterModules()
        .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
        .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    private static final PushProfileDraftValidator VALIDATOR =
        new PushProfileDraftValidator(MAPPER);
    private static final PushProfilePublicationCompiler COMPILER =
        new PushProfilePublicationCompiler(MAPPER, VALIDATOR);
    private static final UUID PROJECT = uuid(1);
    private static final UUID FAMILY = uuid(2);
    private static final UUID PROFILE = uuid(3);
    private static final UUID PUBLICATION = uuid(4);
    private static final String V46_FORMULA_DIGEST =
        "16b33de3b94c6139441c008a235946d01e3d6782942cf676529e4e5530f58198";
    private static final String V46_POLICY_DIGEST =
        "6d029e62d6e1fbed8b25f10a177528dbcff049bffd41f051966e197ede651f57";
    private static final String V46_RULE_CATALOG_DIGEST =
        "1aedeff72ec033c92cc92ae1484dc136f3ee7484784494d3ac982d7e7053e31b";
    private static final String MIGRATED_POLICY_DIGEST =
        "5341f543520758cb034c788e370a0251a28004eaf101fad114cbbc1c0db46479";
    private static final List<String> CORE_EVALUATORS = List.of(
        "TOV_MESSAGE_SPECIFICITY",
        "TOV_PART_COHERENCE",
        "TOV_PART_INDEPENDENCE",
        "TOV_METAPHOR_NATURALNESS",
        "TOV_SEMANTIC_REDUNDANCY",
        "TOV_PRAGMATIC_APPROPRIATENESS",
        "TOV_RUSSIAN_ORTHOGRAPHY",
        "TOV_RUSSIAN_SYNTAX",
        "TOV_RUSSIAN_GOVERNMENT",
        "TOV_RUSSIAN_AGREEMENT",
        "TOV_RUSSIAN_COLLOCATION"
    );

    @BeforeAll
    static void start() {
        POSTGRES.start();
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void migratesPreV768NumericFixtureAndLeavesCleanSchemaEmpty()
        throws Exception {
        ProfileFixture fixture = fixture();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto");
            statement.execute("CREATE SCHEMA existing_v768");
            statement.execute("SET search_path TO existing_v768, public");
            statement.execute(minimalSchema());
            seed(connection, fixture);

            String historicalBefore = scalar(
                connection,
                "SELECT publication_snapshot_json::text "
                    + "FROM push_profile_publication_snapshots "
                    + "WHERE profile_id = '" + PROFILE + "'"
            );
            assertCanonicalSnapshot(connection, statement, fixture);
            executeMigration(connection, statement);

            assertThat(longScalar(connection, """
                SELECT count(*)
                  FROM push_evaluation_profiles
                 WHERE project_id = '%s'
                   AND version IN (46, 47)
                """.formatted(PROJECT))).isEqualTo(2);
            assertThat(longScalar(connection, """
                SELECT profile.version
                  FROM push_evaluation_profile_defaults defaults
                  JOIN push_evaluation_profiles profile
                    ON profile.project_id = defaults.project_id
                   AND profile.id = defaults.profile_id
                 WHERE defaults.project_id = '%s'
                """.formatted(PROJECT))).isEqualTo(47);
            assertThat(scalar(connection, """
                SELECT publication_snapshot_json::text
                  FROM push_profile_publication_snapshots
                 WHERE profile_id = '%s'
                """.formatted(PROFILE))).isEqualTo(historicalBefore);
            assertThat(scalar(connection, """
                SELECT score_decision_policy_digest
                  FROM push_profile_publication_snapshots
                 WHERE profile_id = '%s'
                """.formatted(PROFILE))).isNull();

            String policyJson = scalar(connection, """
                SELECT snapshot.publication_snapshot_json #>>
                           '{score,decisionPolicy}'
                  FROM push_evaluation_profile_defaults defaults
                  JOIN push_profile_publication_snapshots snapshot
                    ON snapshot.project_id = defaults.project_id
                   AND snapshot.profile_id = defaults.profile_id
                 WHERE defaults.project_id = '%s'
                """.formatted(PROJECT));
            ScoreDecisionPolicySnapshot migrated = MAPPER.readValue(
                policyJson,
                ScoreDecisionPolicySnapshot.class
            );
            ScoreDecisionPolicySnapshot expected =
                historicalV768PolicySnapshot();
            String postgresPolicyCanonical = scalar(connection, """
                SELECT pg_temp.push_v768_canonical_json(
                           publication_snapshot_json #>
                               '{score,decisionPolicy,definition}'
                       )
                  FROM push_evaluation_profile_defaults defaults
                  JOIN push_profile_publication_snapshots snapshot
                    ON snapshot.project_id = defaults.project_id
                   AND snapshot.profile_id = defaults.profile_id
                 WHERE defaults.project_id = '%s'
                """.formatted(PROJECT));
            ObjectNode historicalPolicy = MAPPER.valueToTree(
                expected.definition()
            );
            historicalPolicy.withArray("floorRules").forEach(rule -> {
                ObjectNode floorRule = (ObjectNode) rule;
                floorRule.remove("operator");
                floorRule.remove("hardGate");
            });
            String javaPolicyCanonical = new String(
                MAPPER.writeValueAsBytes(canonicalTree(historicalPolicy)),
                StandardCharsets.UTF_8
            );
            assertThat(postgresPolicyCanonical)
                .as(canonicalDifference(
                    postgresPolicyCanonical,
                    javaPolicyCanonical
                ))
                .isEqualTo(javaPolicyCanonical);
            assertThat(migrated).isEqualTo(expected);
            assertThat(expected.policyDigest())
                .isEqualTo(MIGRATED_POLICY_DIGEST);
            assertThat(scalar(connection, """
                SELECT snapshot.score_decision_policy_schema_version
                  FROM push_evaluation_profile_defaults defaults
                  JOIN push_profile_publication_snapshots snapshot
                    ON snapshot.project_id = defaults.project_id
                   AND snapshot.profile_id = defaults.profile_id
                 WHERE defaults.project_id = '%s'
                """.formatted(PROJECT)))
                .isEqualTo("push-score-decision-policy-v1");
            assertThat(scalar(connection, """
                SELECT snapshot.score_decision_policy_digest
                  FROM push_evaluation_profile_defaults defaults
                  JOIN push_profile_publication_snapshots snapshot
                    ON snapshot.project_id = defaults.project_id
                   AND snapshot.profile_id = defaults.profile_id
                 WHERE defaults.project_id = '%s'
                """.formatted(PROJECT)))
                .isEqualTo(expected.policyDigest());
            assertThat(longScalar(connection, """
                SELECT count(*)
                  FROM push_evaluation_profile_events
                 WHERE project_id = '%s'
                   AND reason_code = 'PROFILE_SCORE_DECISION_POLICY_V768'
                """.formatted(PROJECT))).isEqualTo(2);
            assertThat(longScalar(connection, """
                SELECT count(*)
                  FROM push_evaluator_profile_default_events event
                  JOIN push_evaluator_profile_publications publication
                    ON publication.id = event.publication_id
                 WHERE event.project_id = '%s'
                   AND publication.profile_version = 47
                """.formatted(PROJECT))).isEqualTo(1);
            assertThat(scalar(connection, """
                SELECT profile.thresholds_json #>>
                           '{decisionPolicy,policyDigest}'
                  FROM push_evaluation_profile_defaults defaults
                  JOIN push_evaluation_profiles profile
                    ON profile.project_id = defaults.project_id
                   AND profile.id = defaults.profile_id
                 WHERE defaults.project_id = '%s'
                """.formatted(PROJECT)))
                .isEqualTo(expected.policyDigest());
            assertThat(scalar(connection, """
                SELECT publication.runtime_configuration_json #>>
                           '{scorePolicy,decisionPolicy,policyDigest}'
                  FROM push_evaluator_profile_default_events event
                  JOIN push_evaluator_profile_publications publication
                    ON publication.id = event.publication_id
                 WHERE event.project_id = '%s'
                 ORDER BY event.selected_at DESC, event.id DESC
                 LIMIT 1
                """.formatted(PROJECT)))
                .isEqualTo(expected.policyDigest());
            assertThat(scalar(connection, """
                SELECT successor.evaluator_bindings_json::text
                  FROM push_evaluator_profile_publications successor
                 WHERE successor.project_id = '%s'
                   AND successor.profile_version = 47
                """.formatted(PROJECT)))
                .isEqualTo(scalar(connection, """
                    SELECT base.evaluator_bindings_json::text
                      FROM push_evaluator_profile_publications base
                     WHERE base.project_id = '%s'
                       AND base.profile_version = 46
                    """.formatted(PROJECT)));

            String successorForm = scalar(connection, """
                SELECT snapshot.publication_snapshot_json ->> 'form'
                  FROM push_evaluation_profile_defaults defaults
                  JOIN push_profile_publication_snapshots snapshot
                    ON snapshot.project_id = defaults.project_id
                   AND snapshot.profile_id = defaults.profile_id
                 WHERE defaults.project_id = '%s'
                """.formatted(PROJECT));
            ObjectNode successorFormNode = (ObjectNode) MAPPER.readTree(
                successorForm
            );
            assertThat(successorFormNode.get("allowances"))
                .isEqualTo(legacyAllowancesJson());
            String successorFormFingerprint = persistedDigest(
                successorFormNode
            );
            successorFormNode.remove("allowances");
            MAPPER.treeToValue(
                successorFormNode,
                ConfigurableProfileForm.class
            );
            assertThat(scalar(connection, """
                SELECT snapshot.form_fingerprint
                  FROM push_evaluation_profile_defaults defaults
                  JOIN push_profile_publication_snapshots snapshot
                    ON snapshot.project_id = defaults.project_id
                   AND snapshot.profile_id = defaults.profile_id
                 WHERE defaults.project_id = '%s'
                """.formatted(PROJECT)))
                .isEqualTo(successorFormFingerprint);

            statement.execute("CREATE SCHEMA clean_v768");
            statement.execute("SET search_path TO clean_v768, public");
            statement.execute(minimalSchema());
            executeMigration(connection, statement);
            assertThat(longScalar(connection,
                "SELECT count(*) FROM push_evaluation_profiles"
            )).isZero();
            assertThat(longScalar(connection, """
                SELECT count(*)
                  FROM information_schema.columns
                 WHERE table_schema = 'clean_v768'
                   AND table_name = 'push_profile_publication_snapshots'
                   AND column_name IN (
                       'score_decision_policy_schema_version',
                       'score_decision_policy_digest'
                   )
                """)).isEqualTo(2);

            statement.execute("CREATE SCHEMA nonzero_batch_v768");
            statement.execute(
                "SET search_path TO nonzero_batch_v768, public"
            );
            statement.execute(minimalSchema());
            seed(connection, fixture(25));
            executeMigration(connection, statement);
            assertThat(longScalar(connection, """
                SELECT count(*)
                  FROM push_evaluation_profiles
                 WHERE project_id = '%s'
                """.formatted(PROJECT))).isEqualTo(1);
            assertThat(longScalar(connection, """
                SELECT profile.version
                  FROM push_evaluation_profile_defaults defaults
                  JOIN push_evaluation_profiles profile
                    ON profile.project_id = defaults.project_id
                   AND profile.id = defaults.profile_id
                 WHERE defaults.project_id = '%s'
                """.formatted(PROJECT))).isEqualTo(46);
            assertThat(scalar(connection, """
                SELECT score_decision_policy_digest
                  FROM push_profile_publication_snapshots
                 WHERE profile_id = '%s'
                """.formatted(PROFILE))).isNull();
        }
    }

    @Test
    void migratesExactV46ScoringShapeAndSupportsAppendOnlyRollback()
        throws Exception {
        ProfileFixture fixture = exactV46Fixture();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto");
            statement.execute("CREATE SCHEMA exact_v46");
            statement.execute("SET search_path TO exact_v46, public");
            statement.execute(minimalSchema());
            seed(connection, fixture);

            String sourceSnapshot = scalar(connection, """
                SELECT publication_snapshot_json::text
                  FROM push_profile_publication_snapshots
                 WHERE profile_id = '%s'
                """.formatted(PROFILE));
            String sourceBindings = scalar(connection, """
                SELECT evaluator_bindings_json::text
                  FROM push_evaluator_profile_publications
                 WHERE profile_id = '%s'
                """.formatted(PROFILE));
            assertExactV46Shape(connection, PROFILE, false);
            assertCanonicalSnapshot(connection, statement, fixture);

            executeMigration(connection, statement);

            String successorProfileId = scalar(connection, """
                SELECT id::text
                  FROM push_evaluation_profiles
                 WHERE project_id = '%s' AND version = 47
                """.formatted(PROJECT));
            String successorPublicationId = scalar(connection, """
                SELECT id::text
                  FROM push_evaluator_profile_publications
                 WHERE project_id = '%s' AND profile_version = 47
                """.formatted(PROJECT));
            assertThat(scalar(connection, """
                SELECT publication_snapshot_json::text
                  FROM push_profile_publication_snapshots
                 WHERE profile_id = '%s'
                """.formatted(PROFILE))).isEqualTo(sourceSnapshot);
            assertThat(scalar(connection, """
                SELECT evaluator_bindings_json::text
                  FROM push_evaluator_profile_publications
                 WHERE project_id = '%s' AND profile_version = 47
                """.formatted(PROJECT))).isEqualTo(sourceBindings);
            assertExactV46Shape(
                connection,
                UUID.fromString(successorProfileId),
                true
            );

            ScoreDecisionPolicySnapshot policy = MAPPER.readValue(
                scalar(connection, """
                    SELECT publication_snapshot_json #>>
                               '{score,decisionPolicy}'
                      FROM push_profile_publication_snapshots
                     WHERE profile_id = '%s'
                    """.formatted(successorProfileId)),
                ScoreDecisionPolicySnapshot.class
            );
            assertThat(policy).isEqualTo(historicalV768PolicySnapshot());
            assertThat(policy.definition().floorRules()).singleElement()
                .satisfies(floor -> {
                    assertThat(floor.targets()).containsExactlyElementsOf(
                        CORE_EVALUATORS
                    );
                    assertThat(floor.minimumScore())
                        .isEqualByComparingTo("0.75");
                    assertThat(floor.onBreach().name()).isEqualTo("REVIEW");
                    assertThat(floor.allowAdvisory()).isFalse();
                });

            setDefault(connection, PROFILE, PUBLICATION, "rollback-v46");
            assertThat(longScalar(connection, """
                SELECT profile.version
                  FROM push_evaluation_profile_defaults defaults
                  JOIN push_evaluation_profiles profile
                    ON profile.id = defaults.profile_id
                 WHERE defaults.project_id = '%s'
                """.formatted(PROJECT))).isEqualTo(46);
            assertExactV46Shape(connection, PROFILE, false);
            assertThat(scalar(connection, """
                SELECT publication_snapshot_json::text
                  FROM push_profile_publication_snapshots
                 WHERE profile_id = '%s'
                """.formatted(PROFILE))).isEqualTo(sourceSnapshot);

            setDefault(
                connection,
                UUID.fromString(successorProfileId),
                UUID.fromString(successorPublicationId),
                "restore-v47"
            );
            assertThat(longScalar(connection, """
                SELECT profile.version
                  FROM push_evaluation_profile_defaults defaults
                  JOIN push_evaluation_profiles profile
                    ON profile.id = defaults.profile_id
                 WHERE defaults.project_id = '%s'
                """.formatted(PROJECT))).isEqualTo(47);
            assertThat(scalar(connection, """
                SELECT score_decision_policy_digest
                  FROM push_profile_publication_snapshots
                 WHERE profile_id = '%s'
                """.formatted(successorProfileId)))
                .isEqualTo(policy.policyDigest());
        }
    }

    private static ProfileFixture fixture() throws Exception {
        return fixture(0);
    }

    private static ProfileFixture fixture(int batchThreshold)
        throws Exception {
        List<EvaluatorSelection> selections = new ArrayList<>();
        List<EvaluatorWeight> evaluatorWeights = new ArrayList<>();
        for (int index = 0; index < CORE_EVALUATORS.size(); index++) {
            String code = CORE_EVALUATORS.get(index);
            UUID versionId = uuid(100 + index);
            int weight = index == CORE_EVALUATORS.size() - 1 ? 10 : 9;
            selections.add(new EvaluatorSelection(
                code, versionId, Map.of(), Map.of(), null
            ));
            evaluatorWeights.add(new EvaluatorWeight(
                code,
                versionId,
                "CONTENT_QUALITY",
                weight,
                EvaluatorAggregation.AVERAGE,
                true,
                null
            ));
        }
        ScoreFormulaDefinition formula = new ScoreFormulaDefinition(
            "push-profile-score-formula-v2",
            Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup(
                "CONTENT_QUALITY",
                "Content quality",
                100,
                0,
                GroupAggregation.AVERAGE,
                true,
                null
            )),
            evaluatorWeights,
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            new BigDecimal("0.9"),
            List.of(
                new DisplayBand(
                    "REVIEW",
                    "Review",
                    BigDecimal.ZERO,
                    new BigDecimal("0.65"),
                    "quality-review"
                ),
                new DisplayBand(
                    "WARN",
                    "Warn",
                    new BigDecimal("0.65"),
                    new BigDecimal("0.8"),
                    "quality-warn"
                ),
                new DisplayBand(
                    "PASS",
                    "Pass",
                    new BigDecimal("0.8"),
                    BigDecimal.ONE,
                    "quality-pass"
                )
            ),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 2),
            List.of()
        );
        ConfigurableProfileForm form = new ConfigurableProfileForm(
            HISTORICAL,
            "Recommended push profile 🚀",
            "Pre-V768 numeric default 🧪",
            ConfigurablePresetCode.RECOMMENDED,
            selections,
            formula
        );
        return profileFixture(
            form,
            "a".repeat(64),
            "b".repeat(64),
            false,
            batchThreshold
        );
    }

    private static ProfileFixture exactV46Fixture() throws Exception {
        List<ExactBinding> bindings = exactV46Bindings();
        List<EvaluatorSelection> selections = new ArrayList<>();
        for (int index = 0; index < bindings.size(); index++) {
            ExactBinding binding = bindings.get(index);
            Map<ReferenceType, UUID> references = index < 64
                ? Map.of(ReferenceType.COUNTRY_POLICY, uuid(1_000 + index))
                : Map.of();
            Map<ReferenceType, List<UUID>> referenceEntries = index < 17
                ? Map.of(
                    ReferenceType.COUNTRY_POLICY,
                    List.of(uuid(2_000 + index))
                )
                : Map.of();
            selections.add(new EvaluatorSelection(
                binding.evaluatorCode(),
                binding.evaluatorVersionId(),
                references,
                referenceEntries,
                null
            ));
        }
        List<EvaluatorWeight> evaluatorWeights = bindings.stream()
            .filter(binding -> binding.weight() > 0)
            .sorted(Comparator
                .comparingInt((ExactBinding binding) ->
                    "QUALITY".equals(binding.groupId()) ? 0 : 1)
                .thenComparing(binding -> exactV46FormulaOrder(
                    binding.evaluatorCode()
                )))
            .map(binding -> new EvaluatorWeight(
                binding.evaluatorCode(),
                binding.evaluatorVersionId(),
                binding.groupId(),
                binding.weight(),
                EvaluatorAggregation.AVERAGE,
                true,
                null
            ))
            .toList();
        ScoreFormulaDefinition formula = new ScoreFormulaDefinition(
            "push-profile-score-formula-v2",
            Reducer.WEIGHTED_MEAN,
            List.of(
                new ScoreGroup("QUALITY", "Общее качество", 50, 0, GroupAggregation.AVERAGE, true, null),
                new ScoreGroup(
                    "RUSSIAN_LANGUAGE",
                    "Русский язык",
                    50,
                    1,
                    GroupAggregation.AVERAGE,
                    true,
                    null
                )
            ),
            evaluatorWeights,
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            new BigDecimal("0.9"),
            List.of(
                new DisplayBand(
                    "LOW",
                    "Низкое качество",
                    BigDecimal.ZERO,
                    new BigDecimal("0.5"),
                    "danger"
                ),
                new DisplayBand(
                    "MEDIUM",
                    "Требует внимания",
                    new BigDecimal("0.5"),
                    new BigDecimal("0.8"),
                    "warning"
                ),
                new DisplayBand(
                    "HIGH",
                    "Высокое качество",
                    new BigDecimal("0.8"),
                    BigDecimal.ONE,
                    "success"
                )
            ),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1),
            List.of()
        );
        ConfigurableProfileForm form = new ConfigurableProfileForm(
            HISTORICAL,
            "Push quality v46 🚀",
            "Exact current numeric profile fixture 🧪",
            ConfigurablePresetCode.RECOMMENDED,
            selections,
            formula
        );
        assertThat(COMPILER.compileScoreFormula(formula).formulaDigest())
            .isEqualTo(V46_FORMULA_DIGEST);
        return profileFixture(
            form,
            V46_POLICY_DIGEST,
            V46_RULE_CATALOG_DIGEST,
            true,
            0
        );
    }

    private static ProfileFixture profileFixture(
        ConfigurableProfileForm form,
        String legacyPolicyDigest,
        String ruleCatalogDigest,
        boolean exactPolicyLineage,
        int batchThreshold
    ) throws Exception {
        ScoreFormulaDefinition formula = form.scoreFormula();
        List<EvaluatorSelection> selections = form.evaluatorBindings();
        ScoreFormulaSnapshot formulaSnapshot =
            COMPILER.compileScoreFormula(formula);
        ObjectNode persistedForm = legacyFormJson(form);
        String formFingerprint = persistedDigest(persistedForm);
        Map<String, Integer> weights = new LinkedHashMap<>();
        formula.evaluatorWeights().forEach(weight ->
            weights.put(weight.evaluatorCode(), weight.weight())
        );
        Map<String, Object> score = orderedMap(
            "definitionVersion", formula.schemaVersion(),
            "definitionDigest", formulaSnapshot.formulaDigest(),
            "reducerVersion", formulaSnapshot.engineVersion(),
            "formulaCode", formulaSnapshot.engineVersion(),
            "scorePolicyVersion", "push-score-policy-v1",
            "scorePolicyDigest", formulaSnapshot.formulaDigest(),
            "weights", weights,
            "rowThreshold", 0,
            "batchThreshold", batchThreshold,
            "reaction", "SHOW",
            "scoreFormula", formulaSnapshot
        );
        List<Map<String, Object>> resolved = selections.stream()
            .map(selection -> orderedMap(
                "evaluatorCode", selection.evaluatorCode(),
                "versionBinding", orderedMap(
                    "evaluatorVersionId",
                    selection.evaluatorVersionId().toString(),
                    "evaluatorVersion", 1
                )
            ))
            .toList();
        Map<String, Object> policy = orderedMap(
            "policyVersion", "stored-evaluator-profile-v1",
            "policyDigest", legacyPolicyDigest,
            "ruleCatalogDigest", ruleCatalogDigest
        );
        if (exactPolicyLineage) {
            policy.put("policyId", "stored-evaluator-profile");
            policy.put("policyStatus", "PUBLISHED");
            policy.put("sourceDigest", ruleCatalogDigest);
            policy.put("sourceCoverageDigest", ruleCatalogDigest);
            policy.put("referenceVersions", orderedMap(
                "emojiPolicyVersion", "NOT_APPLICABLE",
                "painWordListVersion", "NOT_APPLICABLE",
                "countryPolicyVersion", "NOT_APPLICABLE",
                "holidayPolicyVersion", "NOT_APPLICABLE",
                "legalReferenceVersion", "NOT_APPLICABLE",
                "brandDictionaryVersion", "NOT_APPLICABLE",
                "editorialLexiconVersion", "NOT_APPLICABLE",
                "productCatalogSnapshotId", "NOT_APPLICABLE"
            ));
        }
        Map<String, Object> unsigned = orderedMap(
            "snapshotVersion", "push-profile-publication-snapshot-v1",
            "formSchemaVersion", "push-profile-builder-form-v1",
            "profileSchemaVersion", HISTORICAL,
            "form", persistedForm,
            "formFingerprint", formFingerprint,
            "policy", policy,
            "score", score,
            "resolvedEvaluators", resolved
        );
        String snapshotFingerprint = persistedDigest(unsigned);
        Map<String, Object> snapshot = new LinkedHashMap<>(unsigned);
        snapshot.put("snapshotFingerprint", snapshotFingerprint);
        Map<String, Object> runtime = orderedMap(
            "snapshotVersion", "push-profile-runtime-v1",
            "profileConfigFingerprint", snapshotFingerprint,
            "scorePolicy", orderedMap(
                "weights", weights,
                "rowThreshold", 0,
                "batchThreshold", batchThreshold,
                "reaction", "SHOW",
                "scoreFormula", formulaSnapshot
            ),
            "evaluatorPromptLineage", orderedMap(
                "promptDigest", "c".repeat(64),
                "evaluatorBindingDigest", "d".repeat(64)
            )
        );
        List<Map<String, Object>> publicationBindings = selections.stream()
            .map(selection -> orderedMap(
                "evaluatorCode", selection.evaluatorCode(),
                "evaluatorVersionId", selection.evaluatorVersionId(),
                "evaluatorVersion", 1
            ))
            .toList();
        Map<String, Object> thresholds = orderedMap(
            "batchThreshold", batchThreshold,
            "reaction", "SHOW",
            "rowThreshold", 0,
            "weights", weights,
            "scoreDefinitionVersion", formula.schemaVersion(),
            "scoreDefinitionDigest", formulaSnapshot.formulaDigest(),
            "scoreFormula", formulaSnapshot
        );
        return new ProfileFixture(
            MAPPER.writeValueAsString(snapshot),
            MAPPER.writeValueAsString(runtime),
            MAPPER.writeValueAsString(publicationBindings),
            MAPPER.writeValueAsString(thresholds),
            formFingerprint,
            snapshotFingerprint,
            formulaSnapshot.formulaDigest(),
            legacyPolicyDigest,
            ruleCatalogDigest
        );
    }

    private static ObjectNode legacyFormJson(ConfigurableProfileForm form) {
        ObjectNode persistedForm = MAPPER.valueToTree(form);
        persistedForm.set("allowances", legacyAllowancesJson());
        return persistedForm;
    }

    private static ObjectNode legacyAllowancesJson() {
        ObjectNode allowances = MAPPER.createObjectNode();
        allowances.put("emojiAllowed", true);
        allowances.put("discountsAllowed", true);
        allowances.put("freeDeliveryAllowed", true);
        allowances.put("limitedUrgencyAllowed", true);
        return allowances;
    }

    private static ScoreDecisionPolicySnapshot historicalV768PolicySnapshot() {
        ScoreDecisionPolicySnapshot current =
            COMPILER.compileDecisionPolicy(
                migratedCurrentBehaviorDecisionPolicy()
            );
        return new ScoreDecisionPolicySnapshot(
            "push-score-decision-policy-snapshot-v1",
            current.definition(),
            MIGRATED_POLICY_DIGEST
        );
    }

    private static void seed(
        Connection connection,
        ProfileFixture fixture
    ) throws Exception {
        try (PreparedStatement insert = connection.prepareStatement("""
            INSERT INTO push_evaluation_profiles (
                id, project_id, name, version, status,
                profile_schema_version, platform_profile, brand_policy,
                rules_json, thresholds_json, model_capability_profile,
                config_fingerprint, created_by, created_at, updated_at
            ) VALUES (
                ?, ?, 'Recommended push profile', 46, 'PUBLISHED',
                'push-evaluation-profile-v1', '{}'::jsonb, '{}'::jsonb,
                '{}'::jsonb, ?::jsonb, '{}'::jsonb,
                ?, 'v46-fixture', ?, ?
            )
            """)) {
            insert.setObject(1, PROFILE);
            insert.setObject(2, PROJECT);
            insert.setString(3, fixture.thresholdsJson());
            insert.setString(4, fixture.snapshotFingerprint());
            insert.setObject(5, OffsetDateTime.parse("2026-09-01T00:00:00Z"));
            insert.setObject(6, OffsetDateTime.parse("2026-09-01T00:00:00Z"));
            insert.executeUpdate();
        }
        try (PreparedStatement insert = connection.prepareStatement("""
            INSERT INTO push_evaluation_profile_version_bindings (
                profile_id, project_id, profile_family_id,
                availability_status, profile_schema_version, published_at
            ) VALUES (?, ?, ?, 'PUBLISHED',
                      'push-evaluation-profile-v1', ?)
            """)) {
            insert.setObject(1, PROFILE);
            insert.setObject(2, PROJECT);
            insert.setObject(3, FAMILY);
            insert.setObject(4, OffsetDateTime.parse("2026-09-01T00:00:00Z"));
            insert.executeUpdate();
        }
        try (PreparedStatement insert = connection.prepareStatement("""
            INSERT INTO push_profile_publication_snapshots (
                project_id, profile_id, profile_family_id,
                snapshot_version, form_schema_version,
                profile_schema_version, form_fingerprint,
                snapshot_fingerprint, policy_version, policy_digest,
                rule_catalog_digest, score_definition_version,
                score_definition_digest, publication_snapshot_json,
                created_by, created_at
            ) VALUES (
                ?, ?, ?, 'push-profile-publication-snapshot-v1',
                'push-profile-builder-form-v1',
                'push-evaluation-profile-v1', ?, ?,
                'stored-evaluator-profile-v1', ?, ?,
                'push-profile-score-formula-v2', ?, ?::jsonb,
                'v46-fixture', ?
            )
            """)) {
            insert.setObject(1, PROJECT);
            insert.setObject(2, PROFILE);
            insert.setObject(3, FAMILY);
            insert.setString(4, fixture.formFingerprint());
            insert.setString(5, fixture.snapshotFingerprint());
            insert.setString(6, fixture.legacyPolicyDigest());
            insert.setString(7, fixture.ruleCatalogDigest());
            insert.setString(8, fixture.formulaDigest());
            insert.setString(9, fixture.snapshotJson());
            insert.setObject(10, OffsetDateTime.parse("2026-09-01T00:00:00Z"));
            insert.executeUpdate();
        }
        try (PreparedStatement insert = connection.prepareStatement("""
            INSERT INTO push_evaluator_profile_publications (
                id, project_id, profile_id, profile_version,
                publication_version, evaluator_bindings_json,
                execution_plan_digest, runtime_configuration_json,
                published_by, published_at
            ) VALUES (
                ?, ?, ?, 46, 'push-evaluator-profile-v1-publication-v1',
                ?::jsonb, ?, ?::jsonb, 'v46-fixture', ?
            )
            """)) {
            insert.setObject(1, PUBLICATION);
            insert.setObject(2, PROJECT);
            insert.setObject(3, PROFILE);
            insert.setString(4, fixture.publicationBindingsJson());
            insert.setString(5, "e".repeat(64));
            insert.setString(6, fixture.runtimeJson());
            insert.setObject(7, OffsetDateTime.parse("2026-09-01T00:00:00Z"));
            insert.executeUpdate();
        }
        try (PreparedStatement insert = connection.prepareStatement("""
            INSERT INTO push_evaluation_profile_defaults (
                project_id, profile_family_id, profile_id, set_by, set_at
            ) VALUES (?, ?, ?, 'v46-fixture', ?)
            """)) {
            insert.setObject(1, PROJECT);
            insert.setObject(2, FAMILY);
            insert.setObject(3, PROFILE);
            insert.setObject(4, OffsetDateTime.parse("2026-09-01T00:00:00Z"));
            insert.executeUpdate();
        }
        try (PreparedStatement insert = connection.prepareStatement("""
            INSERT INTO push_evaluator_profile_default_events (
                id, project_id, publication_id, selected_by, selected_at
            ) VALUES (?, ?, ?, 'v46-fixture', ?)
            """)) {
            insert.setObject(1, uuid(5));
            insert.setObject(2, PROJECT);
            insert.setObject(3, PUBLICATION);
            insert.setObject(4, OffsetDateTime.parse("2026-09-01T00:00:00Z"));
            insert.executeUpdate();
        }
    }

    private static void executeMigration(
        Connection connection,
        Statement statement
    ) throws Exception {
        connection.setAutoCommit(false);
        try {
            String script = migration();
            String guardMarker = "DO $base_guard_v768$";
            int guard = script.indexOf(guardMarker);
            assertThat(guard).isGreaterThanOrEqualTo(0);
            statement.execute(script.substring(0, guard));
            if (longScalar(connection, """
                SELECT count(*)
                  FROM push_score_decision_policy_base_v768
                """) > 0) {
                String baseFingerprint = scalar(connection, """
                    SELECT base_snapshot_fingerprint
                      FROM push_score_decision_policy_base_v768
                    """);
                String canonicalFingerprint = scalar(connection, """
                    SELECT pg_temp.push_v768_json_digest(
                               base_snapshot_json - 'snapshotFingerprint'
                           )
                      FROM push_score_decision_policy_base_v768
                    """);
                assertThat(baseFingerprint).isEqualTo(canonicalFingerprint);
            }
            statement.execute(script.substring(guard));
            connection.commit();
        } catch (Exception error) {
            connection.rollback();
            throw error;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    private static void assertCanonicalSnapshot(
        Connection connection,
        Statement statement,
        ProfileFixture fixture
    ) throws Exception {
        statement.execute(canonicalDigestFunctions());
        String postgresCanonical = scalar(connection, """
            SELECT pg_temp.push_v768_canonical_json(
                       publication_snapshot_json - 'snapshotFingerprint'
                   )
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(PROFILE));
        ObjectNode unsigned = (ObjectNode) MAPPER.readTree(
            fixture.snapshotJson()
        );
        unsigned.remove("snapshotFingerprint");
        String javaCanonical = new String(
            MAPPER.writeValueAsBytes(canonicalTree(unsigned)),
            StandardCharsets.UTF_8
        );
        assertThat(postgresCanonical)
            .as(canonicalDifference(postgresCanonical, javaCanonical))
            .isEqualTo(javaCanonical);
        String postgresDigest = digest(MAPPER.readTree(postgresCanonical));
        assertThat(scalar(connection, """
            SELECT snapshot_fingerprint
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(PROFILE))).isEqualTo(postgresDigest);
        assertThat(fixture.snapshotFingerprint()).isEqualTo(postgresDigest);
    }

    private static String canonicalDigestFunctions() throws Exception {
        String script = migration();
        String startMarker = "CREATE OR REPLACE FUNCTION pg_temp."
            + "push_v768_json_string";
        String endMarker = "$profile_form_digest_v768$;";
        int start = script.indexOf(startMarker);
        int end = script.indexOf(endMarker, start);
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return script.substring(start, end + endMarker.length());
    }

    private static String canonicalDifference(
        String postgresCanonical,
        String javaCanonical
    ) {
        int limit = Math.min(postgresCanonical.length(), javaCanonical.length());
        int index = 0;
        while (index < limit
            && postgresCanonical.charAt(index) == javaCanonical.charAt(index)) {
            index++;
        }
        int from = Math.max(0, index - 40);
        int postgresTo = Math.min(postgresCanonical.length(), index + 80);
        int javaTo = Math.min(javaCanonical.length(), index + 80);
        return "canonical mismatch at " + index
            + "; postgres=" + postgresCanonical.substring(from, postgresTo)
            + "; java=" + javaCanonical.substring(from, javaTo);
    }

    private static List<ExactBinding> exactV46Bindings() throws Exception {
        try (InputStream input = PushScoreDecisionPolicyV768PostgresTest.class
            .getResourceAsStream(
                "/push-quality/v46-exact-formula-bindings.txt"
            )) {
            assertThat(input).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8)
                .lines()
                .filter(line -> !line.isBlank())
                .map(line -> {
                    String[] parts = line.split("\\|", -1);
                    if (parts.length != 4) {
                        throw new IllegalArgumentException(
                            "Invalid exact V46 binding: " + line
                        );
                    }
                    return new ExactBinding(
                        parts[0],
                        UUID.fromString(parts[1]),
                        parts[2],
                        Integer.parseInt(parts[3])
                    );
                })
                .toList();
        }
    }

    private static void assertExactV46Shape(
        Connection connection,
        UUID profileId,
        boolean decisionPolicyExpected
    ) throws Exception {
        assertThat(longScalar(connection, """
            SELECT jsonb_array_length(
                       publication_snapshot_json #>
                           '{form,evaluatorBindings}'
                   )
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(profileId))).isEqualTo(95);
        assertThat(longScalar(connection, """
            SELECT jsonb_array_length(
                       publication_snapshot_json #>
                           '{form,scoreFormula,evaluatorWeights}'
                   )
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(profileId))).isEqualTo(93);
        assertThat(longScalar(connection, """
            SELECT count(*)
              FROM push_profile_publication_snapshots snapshot
              CROSS JOIN LATERAL jsonb_array_elements(
                  snapshot.publication_snapshot_json #>
                      '{form,evaluatorBindings}'
              ) binding
             WHERE snapshot.profile_id = '%s'
               AND binding ->> 'evaluatorCode' IN (
                   'TOV_INSIGHT_UTILIZATION',
                   'TOV_PRODUCT_SCENARIO_FIT'
               )
               AND NOT EXISTS (
                   SELECT 1
                     FROM jsonb_array_elements(
                         snapshot.publication_snapshot_json #>
                             '{form,scoreFormula,evaluatorWeights}'
                     ) score_binding
                    WHERE score_binding ->> 'evaluatorCode' =
                          binding ->> 'evaluatorCode'
               )
            """.formatted(profileId))).isEqualTo(2);
        assertThat(longScalar(connection, """
            SELECT count(*)
              FROM push_profile_publication_snapshots snapshot
              CROSS JOIN LATERAL jsonb_array_elements(
                  snapshot.publication_snapshot_json #>
                      '{form,evaluatorBindings}'
              ) binding
              CROSS JOIN LATERAL jsonb_each(
                  binding -> 'referenceBindings'
              ) reference_binding
             WHERE snapshot.profile_id = '%s'
            """.formatted(profileId))).isEqualTo(64);
        assertThat(longScalar(connection, """
            SELECT count(*)
              FROM push_profile_publication_snapshots snapshot
              CROSS JOIN LATERAL jsonb_array_elements(
                  snapshot.publication_snapshot_json #>
                      '{form,evaluatorBindings}'
              ) binding
              CROSS JOIN LATERAL jsonb_each(
                  binding -> 'referenceEntryBindings'
              ) reference_binding
             WHERE snapshot.profile_id = '%s'
            """.formatted(profileId))).isEqualTo(17);
        assertThat(scalar(connection, """
            SELECT publication_snapshot_json #>>
                       '{score,scoreFormula,formulaDigest}'
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(profileId))).isEqualTo(V46_FORMULA_DIGEST);
        assertThat(scalar(connection, """
            SELECT publication_snapshot_json #>>
                       '{policy,policyDigest}'
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(profileId))).isEqualTo(V46_POLICY_DIGEST);
        assertThat(scalar(connection, """
            SELECT publication_snapshot_json #>>
                       '{policy,ruleCatalogDigest}'
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(profileId)))
            .isEqualTo(V46_RULE_CATALOG_DIGEST);
        assertThat(scalar(connection, """
            SELECT publication_snapshot_json #>>
                       '{policy,sourceCoverageDigest}'
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(profileId)))
            .isEqualTo(V46_RULE_CATALOG_DIGEST);
        assertThat(scalar(connection, """
            SELECT publication_snapshot_json #>>
                       '{form,scoreFormula,groups,0,groupId}'
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(profileId))).isEqualTo("QUALITY");
        assertThat(longScalar(connection, """
            SELECT (publication_snapshot_json #>>
                       '{form,scoreFormula,groups,0,weight}')::integer
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(profileId))).isEqualTo(50);
        assertThat(scalar(connection, """
            SELECT publication_snapshot_json #>>
                       '{form,scoreFormula,groups,1,groupId}'
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(profileId))).isEqualTo("RUSSIAN_LANGUAGE");
        assertThat(longScalar(connection, """
            SELECT (publication_snapshot_json #>>
                       '{form,scoreFormula,groups,1,weight}')::integer
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(profileId))).isEqualTo(50);
        assertThat(new BigDecimal(scalar(connection, """
            SELECT publication_snapshot_json #>>
                       '{form,scoreFormula,minimumCoverage}'
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(profileId))).compareTo(new BigDecimal("0.90")))
            .isZero();
        assertThat(scalar(connection, """
            SELECT string_agg(
                       (band ->> 'bandCode') || ':' ||
                       (band ->> 'lowerInclusive') || ':' ||
                       coalesce((band ->> 'upperExclusive'), '1'),
                       ',' ORDER BY ordinal
                   )
              FROM push_profile_publication_snapshots snapshot
              CROSS JOIN LATERAL jsonb_array_elements(
                  snapshot.publication_snapshot_json #>
                      '{form,scoreFormula,displayBands}'
              ) WITH ORDINALITY item(band, ordinal)
             WHERE snapshot.profile_id = '%s'
            """.formatted(profileId)))
            .isEqualTo("LOW:0:0.5,MEDIUM:0.5:0.8,HIGH:0.8:1");
        assertThat(longScalar(connection, """
            SELECT (publication_snapshot_json #>>
                       '{form,scoreFormula,roundingPolicy,displayScale}')
                       ::integer
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(profileId))).isEqualTo(1);
        assertThat(scalar(connection, """
            SELECT CASE WHEN publication_snapshot_json #>
                       '{form,decisionPolicy}' IS NOT NULL
                        THEN 'true' ELSE 'false' END
              FROM push_profile_publication_snapshots
             WHERE profile_id = '%s'
            """.formatted(profileId)))
            .isEqualTo(Boolean.toString(decisionPolicyExpected));
    }

    private static void setDefault(
        Connection connection,
        UUID profileId,
        UUID publicationId,
        String actor
    ) throws Exception {
        try (PreparedStatement update = connection.prepareStatement("""
            UPDATE push_evaluation_profile_defaults
               SET profile_id = ?, set_by = ?, set_at = statement_timestamp()
             WHERE project_id = ?
            """)) {
            update.setObject(1, profileId);
            update.setString(2, actor);
            update.setObject(3, PROJECT);
            assertThat(update.executeUpdate()).isEqualTo(1);
        }
        try (PreparedStatement insert = connection.prepareStatement("""
            INSERT INTO push_evaluator_profile_default_events (
                id, project_id, publication_id, selected_by, selected_at
            ) VALUES (
                gen_random_uuid(), ?, ?, ?, statement_timestamp()
            )
            """)) {
            insert.setObject(1, PROJECT);
            insert.setObject(2, publicationId);
            insert.setString(3, actor);
            assertThat(insert.executeUpdate()).isEqualTo(1);
        }
    }

    private static String minimalSchema() {
        return """
            CREATE TABLE push_evaluation_profiles (
                id UUID PRIMARY KEY, project_id UUID NOT NULL,
                name TEXT NOT NULL, version INTEGER NOT NULL,
                status TEXT NOT NULL, profile_schema_version TEXT NOT NULL,
                platform_profile JSONB NOT NULL, brand_policy JSONB NOT NULL,
                rules_json JSONB NOT NULL, thresholds_json JSONB NOT NULL,
                model_capability_profile JSONB NOT NULL,
                config_fingerprint TEXT NOT NULL, created_by TEXT NOT NULL,
                created_at TIMESTAMPTZ NOT NULL,
                updated_at TIMESTAMPTZ NOT NULL,
                UNIQUE (project_id, name, version)
            );
            CREATE TABLE push_evaluation_profile_version_bindings (
                profile_id UUID PRIMARY KEY, project_id UUID NOT NULL,
                profile_family_id UUID NOT NULL,
                availability_status TEXT NOT NULL,
                profile_schema_version TEXT NOT NULL,
                published_at TIMESTAMPTZ NOT NULL, retired_by TEXT,
                retired_at TIMESTAMPTZ, retirement_reason_code TEXT
            );
            CREATE TABLE push_profile_publication_snapshots (
                project_id UUID NOT NULL, profile_id UUID PRIMARY KEY,
                profile_family_id UUID NOT NULL, snapshot_version TEXT NOT NULL,
                form_schema_version TEXT NOT NULL,
                profile_schema_version TEXT NOT NULL,
                form_fingerprint TEXT NOT NULL,
                snapshot_fingerprint TEXT NOT NULL,
                policy_version TEXT NOT NULL, policy_digest TEXT NOT NULL,
                rule_catalog_digest TEXT NOT NULL,
                score_definition_version TEXT NOT NULL,
                score_definition_digest TEXT NOT NULL,
                publication_snapshot_json JSONB NOT NULL,
                created_by TEXT NOT NULL, created_at TIMESTAMPTZ NOT NULL
            );
            CREATE TABLE push_evaluator_profile_publications (
                id UUID PRIMARY KEY, project_id UUID NOT NULL,
                profile_id UUID NOT NULL, profile_version BIGINT NOT NULL,
                publication_version TEXT NOT NULL,
                evaluator_bindings_json JSONB NOT NULL,
                execution_plan_digest TEXT NOT NULL,
                runtime_configuration_json JSONB,
                published_by TEXT NOT NULL, published_at TIMESTAMPTZ NOT NULL,
                UNIQUE (project_id, profile_id, profile_version)
            );
            CREATE TABLE push_evaluation_profile_defaults (
                project_id UUID PRIMARY KEY, profile_family_id UUID NOT NULL,
                profile_id UUID NOT NULL, set_by TEXT NOT NULL,
                set_at TIMESTAMPTZ NOT NULL
            );
            CREATE TABLE push_evaluator_profile_default_events (
                id UUID PRIMARY KEY, project_id UUID NOT NULL,
                publication_id UUID NOT NULL, selected_by TEXT NOT NULL,
                selected_at TIMESTAMPTZ NOT NULL
            );
            CREATE TABLE push_evaluation_profile_events (
                id UUID PRIMARY KEY, project_id UUID NOT NULL,
                profile_family_id UUID, draft_id UUID, profile_id UUID,
                event_type TEXT NOT NULL, reason_code TEXT NOT NULL,
                actor_id TEXT NOT NULL, old_config_fingerprint TEXT,
                new_config_fingerprint TEXT, old_prompt_digest TEXT,
                new_prompt_digest TEXT, request_fingerprint TEXT,
                metadata_json JSONB NOT NULL, occurred_at TIMESTAMPTZ NOT NULL
            );
            """;
    }

    private static String migration() throws Exception {
        try (InputStream input = PushScoreDecisionPolicyV768PostgresTest.class
            .getResourceAsStream(
                "/db/migration/"
                    + "V768__Publish_profile_owned_score_decision_policy.sql"
            )) {
            assertThat(input).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String scalar(Connection connection, String sql)
        throws Exception {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static long longScalar(Connection connection, String sql)
        throws Exception {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String digest(Object value) throws Exception {
        return HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256")
                .digest(MAPPER.writeValueAsBytes(value))
        );
    }

    private static String persistedDigest(Object value) throws Exception {
        return digest(canonicalTree(MAPPER.valueToTree(value)));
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

    private static String exactV46FormulaOrder(String evaluatorCode) {
        // V46 inserted this evaluator between FRIENDLY_TONE and HEALTH_*;
        // preserving that immutable array order is part of its formula digest.
        return "TOV_PRODUCT_PROPERTY_GROUNDING".equals(evaluatorCode)
            ? "TOV_GZ_PRODUCT_PROPERTY_GROUNDING"
            : evaluatorCode;
    }

    @SuppressWarnings("unchecked")
    private static <T> Map<String, T> orderedMap(Object... values) {
        Map<String, T> result = new LinkedHashMap<>();
        for (int index = 0; index < values.length; index += 2) {
            result.put((String) values[index], (T) values[index + 1]);
        }
        return result;
    }

    private static UUID uuid(int value) {
        return UUID.fromString(
            "76800000-0000-4000-8000-" + String.format("%012d", value)
        );
    }

    private record ProfileFixture(
        String snapshotJson,
        String runtimeJson,
        String publicationBindingsJson,
        String thresholdsJson,
        String formFingerprint,
        String snapshotFingerprint,
        String formulaDigest,
        String legacyPolicyDigest,
        String ruleCatalogDigest
    ) {
    }

    private record ExactBinding(
        String evaluatorCode,
        UUID evaluatorVersionId,
        String groupId,
        int weight
    ) {
    }
}
