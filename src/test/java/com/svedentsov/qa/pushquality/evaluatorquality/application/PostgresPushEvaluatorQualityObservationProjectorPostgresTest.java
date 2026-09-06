package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.ClaimedEvent;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushEvaluatorQualityProjectionRepository;
import com.svedentsov.qa.pushquality.infrastructure
    .PushQualityMigrationTestSupport;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorQualityObservationProjectorPostgresTest {

    private static final UUID PROJECT = uuid(1);
    private static final UUID POLICY = uuid(2);
    private static final UUID DATASET = uuid(3);
    private static final UUID REVISION = uuid(4);
    private static final UUID ITEM = uuid(5);
    private static final UUID PROFILE = uuid(6);
    private static final UUID PUBLICATION = uuid(7);
    private static final UUID COMPARISON = uuid(8);
    private static final UUID SLOT = uuid(9);
    private static final UUID RUN = uuid(10);
    private static final Instant NOW = Instant.parse("2026-08-30T13:00:00Z");
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16")
                .asCompatibleSubstituteFor("postgres")
        ).withDatabaseName("qa_evaluator_quality_projection")
            .withUsername("qa").withPassword("qa");

    private static PostgresPushEvaluatorQualityProjectionRepository repository;
    private static ObjectMapper mapper;
    private static String evaluator;
    private static UUID evaluatorVersion;
    private static int evaluatorVersionNumber;
    private static String artifactDigest;

    @BeforeAll
    static void prepare() throws SQLException {
        POSTGRES.start();
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration").load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        resolveVersion();
        seedEvidenceAndTerminalRun();

        ConnectionFactory factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        mapper = new ObjectMapper().findAndRegisterModules();
        repository = new PostgresPushEvaluatorQualityProjectionRepository(
            DatabaseClient.create(factory), mapper,
            new R2dbcTransactionManager(factory)
        );
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void expiredClaimIsReconciledExactlyOnceWithoutDuplicateFacts()
        throws SQLException {
        ClaimedEvent abandoned = repository.claimNext(
            "crashed-projector", NOW.plusSeconds(10), NOW.plusSeconds(20)
        ).block();
        assertThat(abandoned).isNotNull();

        var projector = new PushEvaluatorQualityObservationProjector(
            repository,
            new PushEvaluatorQualityStatistics(),
            new PushEvaluatorQualityCanonicalizer(mapper),
            Clock.fixed(NOW.plusSeconds(21), ZoneOffset.UTC),
            "recovery-projector"
        );
        assertThat(projector.processOne().block()).isTrue();
        assertThat(projector.processOne().block()).isFalse();

        assertThat(scalar("""
            SELECT count(*) FROM push_evaluator_quality_observations
            """)).isOne();
        assertThat(scalar("""
            SELECT count(*) FROM push_evaluator_quality_metric_facts
            """)).isEqualTo(29);
        assertThat(scalar("""
            SELECT count(*) FROM push_evaluator_quality_usage_facts
            """)).isZero();
        assertThat(scalar("""
            SELECT count(*) FROM push_evaluator_quality_outbox
             WHERE status = 'DELIVERED' AND attempts = 2
            """)).isOne();
        assertThat(text("""
            SELECT technical_status
              FROM push_evaluator_quality_observations
            """)).isEqualTo("HEALTHY");
        assertThat(text("""
            SELECT status
              FROM push_evaluator_quality_metric_facts
             WHERE metric_code = 'COST'
            """)).isEqualTo("UNAVAILABLE");

        assertSharedUsageAllocationsMustSumToOne();
        assertOperationalMetricViewsAreLowCardinality();
    }

    private static void assertOperationalMetricViewsAreLowCardinality()
        throws SQLException {
        assertThat(scalar("""
            SELECT sum(comparison_count)
              FROM push_evaluator_quality_comparison_state_metrics_v1
            """)).isOne();
        assertThat(scalar("""
            SELECT sum(run_count)
              FROM push_evaluator_quality_run_duration_metrics_v1
             WHERE source_type = 'GOLDEN' AND side = 'CANDIDATE'
            """)).isOne();
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_alert_candidates_v1
            """)).isEqualTo(6);
        assertThat(text("""
            SELECT string_agg(column_name, ',' ORDER BY ordinal_position)
              FROM information_schema.columns
             WHERE table_schema = 'public'
               AND table_name =
                   'push_evaluator_quality_alert_candidates_v1'
            """)).isEqualTo("alert_code,candidate_count");
        assertThat(text("""
            SELECT string_agg(table_name, ',' ORDER BY table_name)
              FROM information_schema.views
             WHERE table_schema = 'public'
               AND table_name LIKE 'push_evaluator_quality_%_metrics_v1'
            """)).doesNotContain(
                "oracle", "payload", "prompt", "reviewer", "tenant"
            );
    }

    private static void assertSharedUsageAllocationsMustSumToOne()
        throws SQLException {
        UUID rateCard = uuid(30);
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(("""
                INSERT INTO push_evaluator_quality_rate_card_versions (
                    id, provider, model, currency, input_token_rate,
                    output_token_rate, effective_from, content_hash,
                    created_by, created_at
                ) VALUES (
                    '%s', 'test-provider', 'shared-model', 'USD', 0.001,
                    0.002, '2026-08-30T00:00:00Z', '%s',
                    'cost-test', '2026-08-30T13:00:00Z'
                )
                """).formatted(rateCard, sha('9')));
        }

        insertAllocatedUsagePair(uuid(31), rateCard, "0.4", "0.6", true);
        assertThat(scalar("""
            SELECT count(*) FROM push_evaluator_quality_usage_facts
             WHERE attempt_id = '%s'
            """.formatted(uuid(31)))).isEqualTo(2);

        SQLException invalid = insertAllocatedUsagePair(
            uuid(34), rateCard, "0.4", "0.5", false
        );
        assertThat((Throwable) invalid)
            .isNotNull()
            .hasMessageContaining(
                "Shared evaluator usage allocations must sum to one"
            );
        assertThat(scalar("""
            SELECT count(*) FROM push_evaluator_quality_usage_facts
             WHERE attempt_id = '%s'
            """.formatted(uuid(34)))).isZero();
    }

    private static SQLException insertAllocatedUsagePair(
        UUID attemptId,
        UUID rateCard,
        String firstFraction,
        String secondFraction,
        boolean expectSuccess
    ) throws SQLException {
        try (Connection connection = connection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate(allocatedUsageSql(
                    uuid(attemptId.equals(uuid(31)) ? 32 : 35),
                    attemptId, rateCard, uuid(40), firstFraction
                ));
                statement.executeUpdate(allocatedUsageSql(
                    uuid(attemptId.equals(uuid(31)) ? 33 : 36),
                    attemptId, rateCard, uuid(41), secondFraction
                ));
            }
            try {
                connection.commit();
                assertThat(expectSuccess).isTrue();
                return null;
            } catch (SQLException failure) {
                connection.rollback();
                assertThat(expectSuccess).isFalse();
                return failure;
            }
        }
    }

    private static String allocatedUsageSql(
        UUID id,
        UUID attemptId,
        UUID rateCard,
        UUID attributedVersion,
        String fraction
    ) {
        return ("""
            INSERT INTO push_evaluator_quality_usage_facts (
                id, attempt_id, observation_id, project_id, evaluator_code,
                evaluator_version_id, rate_card_version_id,
                attribution_status, allocation_method, allocation_fraction,
                input_tokens, output_tokens, latency_ms, attributed_cost,
                provider, model, currency, created_at
            ) SELECT
                '%s', '%s', observation.id, observation.project_id,
                observation.evaluator_code, '%s', '%s', 'ALLOCATED',
                'SHARED_SEMANTIC_ATTEMPT_V1', %s, 10, 5, 20, 0.015,
                'test-provider', 'shared-model', 'USD',
                '2026-08-30T13:00:00Z'
              FROM push_evaluator_quality_observations observation
             LIMIT 1
            """).formatted(id, attemptId, attributedVersion, rateCard, fraction);
    }

    private static void resolveVersion() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT evaluator_code, id, version_number, content_digest
                   FROM push_evaluator_template_versions
                  ORDER BY evaluator_code, version_number DESC
                  LIMIT 1
                 """)) {
            assertThat(result.next()).isTrue();
            evaluator = result.getString("evaluator_code");
            evaluatorVersion = result.getObject("id", UUID.class);
            evaluatorVersionNumber = result.getInt("version_number");
            artifactDigest = result.getString("content_digest");
        }
    }

    private static void seedEvidenceAndTerminalRun() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('%s', 'Projection repository test', 'test-owner')
                """).formatted(PROJECT));
            statement.executeUpdate(("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '%s', '%s', 'projection-profile', 1, 'PUBLISHED',
                    'profile-v1', '{}', '{}', '{}', '{}', '{}', '%s',
                    'profile-owner'
                )
                """).formatted(PROFILE, PROJECT, sha('1')));
            statement.executeUpdate(("""
                INSERT INTO push_evaluator_profile_publications (
                    id, project_id, profile_id, profile_version,
                    publication_version, evaluator_bindings_json,
                    execution_plan_digest, published_by, published_at
                ) VALUES (
                    '%s', '%s', '%s', 1,
                    'push-evaluator-profile-v1-publication-v1',
                    '[{"evaluatorCode":"%s","evaluatorVersionId":"%s",
                       "evaluatorVersion":%d,"definitionDigest":"%s",
                       "executionConfiguration":{"mechanism":"DETERMINISTIC"}}]',
                    '%s', 'profile-owner', '2026-08-30T12:00:00Z'
                )
                """).formatted(
                PUBLICATION, PROJECT, PROFILE, evaluator, evaluatorVersion,
                evaluatorVersionNumber, sha('0'), sha('2')
            ));
            statement.executeUpdate(("""
                INSERT INTO push_evaluator_quality_policy_versions (
                    id, project_id, evaluator_code, version_number, status,
                    task_type, risk_mode, primary_metric, policy_json,
                    content_hash, author_id, created_at, published_at
                ) VALUES (
                    '%s', '%s', '%s', 1, 'PUBLISHED', 'BINARY', 'BALANCED',
                    'F1', '{
                      "riskMode":"BALANCED",
                      "outcomeMapping": {
                        "PASS":"NEGATIVE", "WARN":"POSITIVE",
                        "REVIEW":"POSITIVE", "BLOCK":"POSITIVE",
                        "ABSTAIN":"ABSTAINED"
                      },
                      "technicalPolicy": {
                        "coverageFloor":1.0,
                        "decisionCoverageFloor":1.0,
                        "abstainRateCeiling":0.0,
                        "unexpectedMissingCeiling":0,
                        "unexpectedErrorCeiling":0,
                        "hardSlos":{}, "costGateRequired":false
                      },
                      "statisticalPolicy": {
                        "confidenceLevel":0.95,
                        "bootstrapReplications":200,
                        "deterministicSeed":731992
                      }
                    }', '%s', 'policy-owner',
                    '2026-08-30T12:00:00Z', '2026-08-30T12:01:00Z'
                )
                """).formatted(POLICY, PROJECT, evaluator, sha('3')));
            seedDataset(statement);
            seedComparison(statement);
            seedRun(statement);
        }
    }

    private static void seedDataset(Statement statement) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_quality_datasets (
                id, project_id, name, description, purpose, status, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', 'Held-out projection data', '', 'HELD_OUT',
                'ACTIVE', 1, 'dataset-owner', '2026-08-30T12:00:00Z',
                'dataset-owner', '2026-08-30T12:00:00Z'
            )
            """).formatted(DATASET, PROJECT));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_items (
                id, project_id, dataset_id, item_name, push_title, push_body,
                locale, platform, campaign_type, overall_verdict,
                evaluator_expectations, label_status, lifecycle, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', '%s', 'Item', 'Title', 'Body', 'ru', 'PUSH',
                'PROMO', 'PASS',
                '{"%s":{"decision":"PASS","findingCodes":[]}}',
                'ADJUDICATED', 'ACTIVE', 1, 'dataset-owner',
                '2026-08-30T12:00:00Z', 'dataset-owner',
                '2026-08-30T12:00:00Z'
            )
            """).formatted(ITEM, PROJECT, DATASET, evaluator));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_revisions (
                id, project_id, dataset_id, revision_number,
                dataset_revision, purpose, item_count, content_sha256,
                created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', 1, 1, 'HELD_OUT', 1, '%s',
                'dataset-owner', '2026-08-30T12:00:00Z'
            )
            """).formatted(REVISION, PROJECT, DATASET, sha('4')));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_revision_items (
                revision_id, item_id, ordinal, item_revision, item_name,
                input_snapshot, oracle_snapshot, label_status,
                project_id, dataset_id
            ) VALUES (
                '%s', '%s', 1, 1, 'Item',
                '{"title":"Title","body":"Body","locale":"ru",
                  "platform":"PUSH","campaignType":"PROMO"}',
                '{"overallVerdict":"PASS","evaluatorExpectations":{
                  "%s":{"decision":"PASS","findingCodes":[]}}}',
                'ADJUDICATED', '%s', '%s'
            )
            """).formatted(REVISION, ITEM, evaluator, PROJECT, DATASET));
    }

    private static void seedComparison(Statement statement)
        throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_comparisons (
                id, project_id, evaluator_code, purpose, comparison_type,
                candidate_version_id, candidate_version_number,
                candidate_artifact_digest, candidate_author_id,
                policy_version_id, status, request_fingerprint,
                idempotency_key_hash, baseline_head_revision_at_creation,
                aggregate_revision, created_by, created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', 'APPROVAL', 'INITIAL_BASELINE', '%s', %d,
                '%s', 'candidate-owner', '%s', 'RUN_SLOTS_RESERVED',
                '%s', '%s', 0, 1, 'comparison-owner',
                '2026-08-30T12:00:00Z', '2026-08-30T12:00:00Z'
            )
            """).formatted(
            COMPARISON, PROJECT, evaluator, evaluatorVersion,
            evaluatorVersionNumber, artifactDigest, POLICY, sha('5'), sha('6')
        ));
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_comparison_evidence_refs (
                comparison_id, project_id, evaluator_code, source_type,
                dataset_id, dataset_revision_id, oracle_authority_model,
                population_fingerprint,
                manifest_digest, sampling_design_digest, label_status,
                labeled_count, target_count, remaining_count,
                effective_sample_size, created_at
            ) VALUES (
                '%s', '%s', '%s', 'GOLDEN', '%s', '%s', 'UNKNOWN', '%s', '%s', NULL,
                'READY', 1, 1, 0, 1, '2026-08-30T12:00:00Z'
            )
            """).formatted(
            COMPARISON, PROJECT, evaluator, DATASET, REVISION,
            sha('7'), sha('8')
        ));
    }

    private static void seedRun(Statement statement) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_test_runs (
                id, project_id, dataset_id, dataset_revision_id,
                profile_publication_id, profile_id, profile_version,
                execution_plan_digest, run_plan, purpose, status, revision,
                attempt, item_count, completed_item_count, failed_item_count,
                request_fingerprint, idempotency_key_hash, metrics,
                created_by, created_at, started_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', 1, '%s',
                '{"request":{"profilePublicationId":"%s"},
                  "publicationId":"%s"}',
                'HELD_OUT', 'RUNNING', 1, 1, 1, 0, 0, '%s', '%s', NULL,
                'push-evaluator-quality-comparison-worker-v1',
                '2026-08-30T12:00:00Z', '2026-08-30T12:00:01Z',
                '2026-08-30T12:00:01Z'
            )
            """).formatted(
            RUN, PROJECT, DATASET, REVISION, PUBLICATION, PROFILE, sha('9'),
            PUBLICATION, PUBLICATION, sha('a'), sha('b')
        ));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_test_run_bindings (
                run_id, project_id, dataset_id, dataset_revision_id,
                evaluator_code, evaluator_version_id,
                evaluator_version_number, artifact_digest,
                output_schema_digest, binding_fingerprint, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', %d, '%s', '%s', '%s',
                '2026-08-30T12:00:01Z'
            )
            """).formatted(
            RUN, PROJECT, DATASET, REVISION, evaluator, evaluatorVersion,
            evaluatorVersionNumber, sha('0'), sha('c'), sha('d')
        ));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_test_run_items (
                run_id, revision_item_id, ordinal, item_snapshot, status,
                prediction, quality, completed_at, project_id, dataset_id,
                dataset_revision_id
            ) VALUES (
                '%s', '%s', 1, '{"title":"Title","body":"Body"}',
                'COMPLETED',
                '{"%s":{"decision":"PASS","findingCodes":[]}}', '{}',
                '2026-08-30T12:00:02Z', '%s', '%s', '%s'
            )
            """).formatted(RUN, ITEM, evaluator, PROJECT, DATASET, REVISION));
        statement.executeUpdate(("""
            UPDATE push_quality_dataset_test_runs
               SET status = 'COMPLETED', revision = 2,
                   completed_item_count = 1, failed_item_count = 0,
                   metrics = '{}', updated_at = '2026-08-30T12:00:03Z',
                   completed_at = '2026-08-30T12:00:03Z'
             WHERE id = '%s'
            """).formatted(RUN));
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_comparison_run_slots (
                id, comparison_id, project_id, evaluator_code, source_type,
                side, dataset_id, dataset_revision_id, profile_publication_id,
                evaluator_version_id, evaluator_version_number,
                artifact_digest, request_fingerprint, idempotency_key_hash,
                status, fencing_token, aggregate_revision,
                attempt, created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', '%s', 'GOLDEN', 'CANDIDATE', '%s', '%s',
                '%s', '%s', %d, '%s', '%s', '%s', 'RESERVED',
                0, 1, 1, '2026-08-30T12:00:00Z',
                '2026-08-30T12:00:00Z'
            )
            """).formatted(
            SLOT, COMPARISON, PROJECT, evaluator, DATASET, REVISION,
            PUBLICATION, evaluatorVersion, evaluatorVersionNumber,
            artifactDigest, sha('e'), sha('f')
        ));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_comparison_run_slots
               SET status = 'QUEUED', test_run_id = '%s', fencing_token = 1,
                   aggregate_revision = 2,
                   updated_at = '2026-08-30T12:00:04Z'
             WHERE id = '%s'
            """).formatted(RUN, SLOT));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_comparison_run_slots
               SET status = 'RUNNING', aggregate_revision = 3,
                   updated_at = '2026-08-30T12:00:05Z'
             WHERE id = '%s'
            """).formatted(SLOT));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_comparison_run_slots
               SET status = 'COMPLETED', aggregate_revision = 4,
                   updated_at = '2026-08-30T12:00:06Z'
             WHERE id = '%s'
            """).formatted(SLOT));
        for (String status : new String[]{
            "EVIDENCE_RUNS_QUEUED", "EVIDENCE_RUNNING",
            "OBSERVATIONS_PROJECTING"
        }) {
            statement.executeUpdate(("""
                UPDATE push_evaluator_quality_comparisons
                   SET status = '%s', aggregate_revision = aggregate_revision + 1,
                       updated_at = '2026-08-30T12:10:00Z'
                 WHERE id = '%s'
                """).formatted(status, COMPARISON));
        }
    }

    private static long scalar(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String text(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static String sha(char value) {
        return Character.toString(value).repeat(64);
    }

    private static UUID uuid(long value) {
        return UUID.fromString(String.format(
            "74300000-0000-0000-0000-%012d", value
        ));
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }
}
