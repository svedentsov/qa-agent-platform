package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushProfileDraftValidator;
import com.svedentsov.qa.pushquality.application.PushProfilePublicationCompiler;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreDecisionPolicy;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreQualityZone;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreZoneAction;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreZoneRule;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreZoneScope;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.migratedCurrentBehaviorDecisionPolicy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/** Verifies the PostgreSQL guard accepts the native zone-rule BLOCK action. */
@Tag("push-quality-postgres")
class PushScoreDecisionPolicyZoneRulesPostgresTest {

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_push_score_zone_rules")
            .withUsername("qa")
            .withPassword("qa");
    private static final ObjectMapper MAPPER = new ObjectMapper()
        .findAndRegisterModules()
        .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
        .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    private static final PushProfilePublicationCompiler COMPILER =
        new PushProfilePublicationCompiler(
            MAPPER,
            new PushProfileDraftValidator(MAPPER)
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
    void acceptsBlockOnlyInsideTypedZoneRulesAndKeepsLegacyBlockGuard()
        throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA zone_rules_v897");
            statement.execute(
                "SET search_path TO zone_rules_v897, public"
            );
            statement.execute(minimalSchemaWithLegacyConstraint());
            statement.execute(migration());

            insertSnapshot(connection, compiledZoneSnapshot());
            assertThat(longScalar(
                connection,
                "SELECT count(*) FROM push_profile_publication_snapshots"
            )).isEqualTo(1);
        }

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute(
                "SET search_path TO zone_rules_v897, public"
            );
            ObjectNode invalid = compiledZoneSnapshot();
            ObjectNode formPolicy = (ObjectNode) invalid
                .with("form")
                .get("decisionPolicy");
            formPolicy.with("batchPolicy").put(
                "partialFailureAction",
                "BLOCK"
            );
            ObjectNode snapshotPolicy = (ObjectNode) invalid
                .with("score")
                .with("decisionPolicy");
            snapshotPolicy.set("definition", formPolicy.deepCopy());

            try {
                insertSnapshot(connection, invalid);
                fail("BLOCK outside zoneRules must violate the PostgreSQL guard");
            } catch (SQLException error) {
                assertThat(error.getMessage())
                    .contains("chk_push_profile_score_decision_policy");
            }
        }
    }

    @Test
    void allowsConfiguredBatchActionsAndStillRejectsUnsafePolicyValues()
        throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA batch_actions_v901");
            statement.execute(
                "SET search_path TO batch_actions_v901, public"
            );
            statement.execute(minimalSchemaWithLegacyConstraint());
            statement.execute(migration());
            statement.execute(batchActionsMigration());

            ObjectNode allowed = compiledZoneSnapshot();
            ObjectNode allowedPolicy = (ObjectNode) allowed
                .with("form")
                .get("decisionPolicy");
            allowedPolicy.with("batchPolicy").put(
                "partialFailureAction",
                "WARN"
            );
            allowedPolicy.with("batchPolicy").put(
                "incompleteAuditAction",
                "REVIEW"
            );
            allowedPolicy.with("batchPolicy").put(
                "belowMinimumAction",
                "BLOCK"
            );
            ((ObjectNode) allowed.with("score").with("decisionPolicy"))
                .set("definition", allowedPolicy.deepCopy());
            insertSnapshot(connection, allowed);
            assertThat(longScalar(
                connection,
                "SELECT count(*) FROM push_profile_publication_snapshots"
            )).isEqualTo(1);

            ObjectNode unsafePass = allowed.deepCopy();
            ObjectNode unsafePassPolicy = (ObjectNode) unsafePass
                .with("form")
                .get("decisionPolicy");
            unsafePassPolicy.with("batchPolicy").put(
                "partialFailureAction",
                "PASS"
            );
            ((ObjectNode) unsafePass.with("score").with("decisionPolicy"))
                .set("definition", unsafePassPolicy.deepCopy());
            assertConstraintRejects(connection, unsafePass);

            ObjectNode unsafeFloor = allowed.deepCopy();
            ObjectNode unsafeFloorPolicy = (ObjectNode) unsafeFloor
                .with("form")
                .get("decisionPolicy");
            ((ObjectNode) unsafeFloorPolicy.withArray("floorRules").get(0))
                .put("onBreach", "BLOCK");
            ((ObjectNode) unsafeFloor.with("score").with("decisionPolicy"))
                .set("definition", unsafeFloorPolicy.deepCopy());
            assertConstraintRejects(connection, unsafeFloor);
        }
    }

    private static ObjectNode compiledZoneSnapshot() {
        ScoreDecisionPolicy baseline =
            migratedCurrentBehaviorDecisionPolicy();
        ScoreDecisionPolicy policy = new ScoreDecisionPolicy(
            baseline.schemaVersion(),
            baseline.rowVerdictBands(),
            baseline.floorRules(),
            baseline.incompleteResultAction(),
            baseline.batchPolicy(),
            baseline.platformHardGatePolicyVersion(),
            List.of(
                new ScoreZoneRule(
                    ScoreZoneScope.ROW,
                    ScoreQualityZone.LOW,
                    ScoreZoneAction.BLOCK
                ),
                new ScoreZoneRule(
                    ScoreZoneScope.GROUP,
                    ScoreQualityZone.LOW,
                    ScoreZoneAction.BLOCK
                ),
                new ScoreZoneRule(
                    ScoreZoneScope.EVALUATOR,
                    ScoreQualityZone.LOW,
                    ScoreZoneAction.BLOCK
                )
            )
        );
        ScoreDecisionPolicySnapshot policySnapshot =
            COMPILER.compileDecisionPolicy(policy);
        ObjectNode root = MAPPER.createObjectNode();
        root.with("form").set(
            "decisionPolicy",
            MAPPER.valueToTree(policy)
        );
        ObjectNode score = root.with("score");
        score.set("decisionPolicy", MAPPER.valueToTree(policySnapshot));
        score.put(
            "scorePolicyVersion",
            policySnapshot.definition().schemaVersion()
        );
        score.put("scorePolicyDigest", policySnapshot.policyDigest());
        return root;
    }

    private static void insertSnapshot(
        Connection connection,
        ObjectNode snapshot
    ) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("""
            INSERT INTO push_profile_publication_snapshots (
                project_id, profile_id, profile_family_id,
                snapshot_version, form_schema_version, profile_schema_version,
                form_fingerprint, snapshot_fingerprint, policy_version,
                policy_digest, rule_catalog_digest, score_definition_version,
                score_definition_digest, publication_snapshot_json,
                created_by, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)
            """)) {
            insert.setObject(1, UUID.randomUUID());
            insert.setObject(2, UUID.randomUUID());
            insert.setObject(3, UUID.randomUUID());
            insert.setString(4, "snapshot-v1");
            insert.setString(5, "form-v1");
            insert.setString(6, "profile-v1");
            insert.setString(7, "b".repeat(64));
            insert.setString(8, "c".repeat(64));
            insert.setString(9, "policy-v1");
            insert.setString(10, "d".repeat(64));
            insert.setString(11, "e".repeat(64));
            insert.setString(12, "formula-v1");
            insert.setString(13, "f".repeat(64));
            insert.setString(14, MAPPER.writeValueAsString(snapshot));
            insert.setString(15, "zone-rules-regression");
            insert.setObject(16, OffsetDateTime.parse(
                "2026-09-22T00:00:00Z"
            ));
            insert.executeUpdate();
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException(error);
        }
    }

    private static long longScalar(
        Connection connection,
        String sql
    ) throws SQLException {
        try (Statement statement = connection.createStatement();
             var result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static void assertConstraintRejects(
        Connection connection,
        ObjectNode snapshot
    ) throws Exception {
        try {
            insertSnapshot(connection, snapshot);
            fail("unsafe decision-policy snapshot must violate PostgreSQL guard");
        } catch (SQLException error) {
            assertThat(error.getMessage())
                .contains("chk_push_profile_score_decision_policy");
        }
    }

    private static String minimalSchemaWithLegacyConstraint() {
        return """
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
                created_by TEXT NOT NULL, created_at TIMESTAMPTZ NOT NULL,
                score_decision_policy_schema_version VARCHAR(80)
                    GENERATED ALWAYS AS (
                        publication_snapshot_json #>>
                            '{score,decisionPolicy,definition,schemaVersion}'
                    ) STORED,
                score_decision_policy_digest VARCHAR(64)
                    GENERATED ALWAYS AS (
                        publication_snapshot_json #>>
                            '{score,decisionPolicy,policyDigest}'
                    ) STORED
            );
            ALTER TABLE push_profile_publication_snapshots
                ADD CONSTRAINT chk_push_profile_score_decision_policy
                CHECK (
                    (
                        score_decision_policy_schema_version IS NULL
                        AND score_decision_policy_digest IS NULL
                    )
                    OR (
                        score_decision_policy_schema_version IS NOT DISTINCT FROM
                            'push-score-decision-policy-v1'
                        AND score_decision_policy_digest ~ '^[0-9a-f]{64}$'
                        AND publication_snapshot_json #>>
                            '{score,decisionPolicy,snapshotVersion}'
                            IS NOT DISTINCT FROM
                            'push-score-decision-policy-snapshot-v1'
                        AND publication_snapshot_json #>>
                            '{score,scorePolicyVersion}' IS NOT DISTINCT FROM
                            'push-score-decision-policy-v1'
                        AND publication_snapshot_json #>>
                            '{score,scorePolicyDigest}' IS NOT DISTINCT FROM
                            score_decision_policy_digest
                        AND publication_snapshot_json #>
                            '{score,decisionPolicy,definition}' IS NOT DISTINCT FROM
                            publication_snapshot_json #> '{form,decisionPolicy}'
                        AND publication_snapshot_json #>>
                            '{score,decisionPolicy,definition,platformHardGatePolicyVersion}'
                            IS NOT DISTINCT FROM 'push-hard-gates-v1'
                        AND NOT jsonb_path_exists(
                            publication_snapshot_json #>
                                '{score,decisionPolicy,definition}',
                            '$.** ? (@ == "BLOCK")'
                        )
                    )
                );
            """;
    }

    private static String migration() throws Exception {
        try (InputStream input =
                 PushScoreDecisionPolicyZoneRulesPostgresTest.class
                     .getResourceAsStream(
                         "/db/migration/"
                             + "V897__Allow_profile_zone_rule_block_action.sql"
                     )) {
            assertThat(input).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String batchActionsMigration() throws Exception {
        try (InputStream input =
                 PushScoreDecisionPolicyZoneRulesPostgresTest.class
                     .getResourceAsStream(
                         "/db/migration/"
                             + "V901__Allow_configurable_batch_decision_actions.sql"
                     )) {
            assertThat(input).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
