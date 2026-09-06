package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushEvaluatorQualityCalculationRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushEvaluatorQualityReadRepository;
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
import static org.assertj.core.api.Assertions.catchThrowable;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorQualityComparisonCalculatorPostgresTest {

    private static final UUID PROJECT = uuid(1);
    private static final UUID POLICY = uuid(2);
    private static final UUID PROFILE = uuid(3);
    private static final UUID PUBLICATION = uuid(4);
    private static final UUID SOURCE_RUN = uuid(5);
    private static final UUID GOLDEN_DATASET = uuid(6);
    private static final UUID PRODUCTION_DATASET = uuid(7);
    private static final UUID GOLDEN_REVISION = uuid(8);
    private static final UUID PRODUCTION_REVISION = uuid(9);
    private static final UUID GOLDEN_ITEM = uuid(10);
    private static final UUID PRODUCTION_ITEM = uuid(11);
    private static final UUID BATCH = uuid(12);
    private static final UUID UNIT = uuid(13);
    private static final UUID GOLDEN_RUN = uuid(14);
    private static final UUID PRODUCTION_RUN = uuid(15);
    private static final UUID GOLDEN_OBSERVATION = uuid(16);
    private static final UUID PRODUCTION_OBSERVATION = uuid(17);
    private static final UUID COMPARISON = uuid(18);
    private static final UUID GOLDEN_SLOT = uuid(19);
    private static final UUID PRODUCTION_SLOT = uuid(20);
    private static final Instant NOW = Instant.parse("2026-08-30T15:00:00Z");

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16")
                .asCompatibleSubstituteFor("postgres")
        ).withDatabaseName("qa_evaluator_quality_calculation")
            .withUsername("qa").withPassword("qa");

    private static PushEvaluatorQualityComparisonCalculator calculator;
    private static PushEvaluatorQualityReadPort reads;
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
        resolveEvaluator();
        seed();

        ConnectionFactory factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        DatabaseClient database = DatabaseClient.create(factory);
        var repository =
            new PostgresPushEvaluatorQualityCalculationRepository(
                database,
                new R2dbcTransactionManager(factory), mapper
            );
        reads = new PostgresPushEvaluatorQualityReadRepository(database, mapper);
        calculator = new PushEvaluatorQualityComparisonCalculator(
            repository,
            new PushEvaluatorQualityStatistics(),
            new PushEvaluatorQualityRecommendationService(),
            new PushEvaluatorQualityCanonicalizer(mapper), mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void assemblesInitialComparisonAtomicallyAndFreezesSnapshot()
        throws SQLException {
        assertThat(calculator.processOne().block()).isTrue();
        assertThat(calculator.processOne().block()).isFalse();

        assertThat(text("""
            SELECT status FROM push_evaluator_quality_comparisons
             WHERE id = '%s'
            """.formatted(COMPARISON))).isEqualTo("READY");
        assertThat(text("""
            SELECT recommendation FROM push_evaluator_quality_comparisons
             WHERE id = '%s'
            """.formatted(COMPARISON)))
            .isEqualTo("INITIAL_BASELINE_READY");
        assertThat(scalar("""
            SELECT count(*) FROM push_evaluator_quality_comparison_slices
             WHERE comparison_id = '%s'
            """.formatted(COMPARISON))).isEqualTo(2);
        assertThat(scalar("""
            SELECT count(*) FROM push_evaluator_quality_comparison_items
             WHERE comparison_id = '%s'
            """.formatted(COMPARISON))).isEqualTo(2);
        assertThat(text("""
            SELECT recommendation_snapshot->>'calculationVersion'
              FROM push_evaluator_quality_comparisons
             WHERE id = '%s'
            """.formatted(COMPARISON)))
            .isEqualTo(
                PushEvaluatorQualityComparisonCalculator.CALCULATION_VERSION
            );
        assertThat(text("""
            SELECT content_hash FROM push_evaluator_quality_comparisons
             WHERE id = '%s'
            """.formatted(COMPARISON))).matches("[0-9a-f]{64}");
        var outcomes = reads.comparisonOutcome(
            PROJECT, evaluator, COMPARISON
        ).block();
        assertThat(outcomes).isNotNull();
        assertThat(outcomes.totalCount()).isEqualTo(2);
        assertThat(outcomes.matchedCount()).isEqualTo(2);
        assertThat(outcomes.excludedCount()).isZero();
        assertThat(outcomes.regressedCount()).isZero();
        assertThat(outcomes.improvedCount()).isZero();
        assertThat(outcomes.unchangedCount()).isZero();
        assertThat(text("""
            SELECT pg_get_constraintdef(oid)
              FROM pg_constraint
             WHERE conname = 'ck_push_evaluator_quality_comparison_item_values'
            """))
            .contains("MISSING")
            .contains("ERROR");

        Throwable mutation = catchThrowable(() -> execute("""
            UPDATE push_evaluator_quality_comparisons
               SET recommendation_snapshot = '{"tampered":true}'
             WHERE id = '%s'
            """.formatted(COMPARISON)));
        assertThat(mutation).isInstanceOf(SQLException.class);
    }

    private static void resolveEvaluator() throws SQLException {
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

    private static void seed() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            seedProjectProfileAndSourceRun(statement);
            seedPolicy(statement);
            seedDataset(
                statement, GOLDEN_DATASET, GOLDEN_REVISION, GOLDEN_ITEM,
                "HELD_OUT", sha('a')
            );
            seedDataset(
                statement, PRODUCTION_DATASET, PRODUCTION_REVISION,
                UNIT, "PRODUCTION_MONITORING", sha('b')
            );
            seedAnnotation(statement);
            seedTestRun(
                statement, GOLDEN_RUN, GOLDEN_DATASET, GOLDEN_REVISION,
                GOLDEN_ITEM, "HELD_OUT", sha('c')
            );
            seedTestRun(
                statement, PRODUCTION_RUN, PRODUCTION_DATASET,
                PRODUCTION_REVISION, UNIT,
                "PRODUCTION_MONITORING", sha('d')
            );
            seedComparison(statement);
            seedObservation(
                statement, GOLDEN_OBSERVATION, GOLDEN_RUN, GOLDEN_DATASET,
                GOLDEN_REVISION, null, "GOLDEN", sha('e'), sha('a')
            );
            seedObservation(
                statement, PRODUCTION_OBSERVATION, PRODUCTION_RUN,
                PRODUCTION_DATASET, PRODUCTION_REVISION, BATCH,
                "PRODUCTION", sha('f'), sha('b')
            );
            seedMetrics(statement, GOLDEN_OBSERVATION, false);
            seedMetrics(statement, PRODUCTION_OBSERVATION, true);
        }
    }

    private static void seedProjectProfileAndSourceRun(Statement statement)
        throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO test_case_projects(id, name, created_by)
            VALUES ('%s', 'Comparison calculation test', 'test-owner')
            """).formatted(PROJECT));
        statement.executeUpdate(("""
            INSERT INTO push_evaluation_profiles (
                id, project_id, name, version, status,
                profile_schema_version, platform_profile, brand_policy,
                rules_json, thresholds_json, model_capability_profile,
                config_fingerprint, created_by
            ) VALUES (
                '%s', '%s', 'calculation-profile', 1, 'PUBLISHED',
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
            INSERT INTO push_evaluation_runs (
                id, project_id, owner_id, source_state, preflight_status,
                preflight_summary_json, column_mapping_json,
                input_snapshot_json, profile_id, profile_version,
                status, progress, total_rows, processed_rows,
                partial_failure_count, total_score, verdict,
                decision_version, created_at, uploaded_at, started_at,
                updated_at, completed_at, root_run_id, run_type,
                input_snapshot_hash, config_fingerprint, source_sha256,
                version, retention_deadline, source_expires_at,
                metadata_expires_at
            ) VALUES (
                '%s', '%s', 'test-owner', 'AVAILABLE', 'READY', '{}', '{}',
                '{}', '%s', 1, 'COMPLETED', 1, 1, 1, 0, 100, 'PASS', 1,
                '2026-08-30T12:00:00Z', '2026-08-30T12:00:00Z',
                '2026-08-30T12:00:01Z', '2026-08-30T12:00:02Z',
                '2026-08-30T12:00:02Z', '%s', 'INITIAL', '%s', '%s', '%s',
                1, '2026-09-30T12:00:00Z', '2026-09-30T12:00:00Z',
                '2027-08-30T12:00:00Z'
            )
            """).formatted(
            SOURCE_RUN, PROJECT, PROFILE, SOURCE_RUN,
            sha('3'), sha('4'), sha('5')
        ));
    }

    private static void seedPolicy(Statement statement) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_policy_versions (
                id, project_id, evaluator_code, version_number, status,
                task_type, risk_mode, primary_metric, policy_json,
                content_hash, author_id, created_at, published_at
            ) VALUES (
                '%s', '%s', '%s', 1, 'PUBLISHED', 'BINARY', 'BALANCED',
                'ACCURACY', '{
                  "taskType":"BINARY", "riskMode":"BALANCED",
                  "primaryMetric":"ACCURACY", "guardMetrics":[],
                  "requiredSources":["GOLDEN","PRODUCTION"],
                  "outcomeMapping":{
                    "PASS":"POSITIVE", "WARN":"NEGATIVE",
                    "REVIEW":"NEGATIVE", "BLOCK":"NEGATIVE",
                    "ABSTAIN":"ABSTAINED"
                  },
                  "thresholds":{"ACCURACY":{
                    "metric":"ACCURACY", "absoluteFloor":0.60,
                    "regressionMargin":0.05, "improvementMargin":0.05,
                    "equivalenceHalfWidth":0.10,
                    "maximumCiHalfWidth":1.0,
                    "minimumPositiveDenominator":0,
                    "minimumNegativeDenominator":0
                  }},
                  "technicalPolicy":{
                    "coverageFloor":1.0, "decisionCoverageFloor":1.0,
                    "abstainRateCeiling":0.0, "allowedCoverageDrop":0.0,
                    "allowedDecisionCoverageDrop":0.0,
                    "allowedAbstainRateIncrease":0.0,
                    "unexpectedMissingCeiling":0,
                    "unexpectedErrorCeiling":0, "hardSlos":{},
                    "costGateRequired":false
                  },
                  "statisticalPolicy":{
                    "alpha":0.05, "confidenceLevel":0.95, "power":0.8,
                    "bootstrapReplications":200,
                    "deterministicSeed":731992,
                    "agreementAlphaLowerBound":0.8,
                    "agreementMaximumCiHalfWidth":0.2,
                    "minimumDetectableDeltas":{"ACCURACY":0.05}
                  }
                }', '%s', 'policy-owner', '2026-08-30T12:00:00Z',
                '2026-08-30T12:01:00Z'
            )
            """).formatted(POLICY, PROJECT, evaluator, sha('6')));
    }

    private static void seedDataset(
        Statement statement,
        UUID dataset,
        UUID revision,
        UUID item,
        String purpose,
        String contentHash
    ) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_quality_datasets (
                id, project_id, name, description, purpose, status, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', 'Dataset %s', '', '%s', 'ACTIVE', 1,
                'dataset-owner', '2026-08-30T12:00:00Z',
                'dataset-owner', '2026-08-30T12:00:00Z'
            )
            """).formatted(dataset, PROJECT, purpose, purpose));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_items (
                id, project_id, dataset_id, item_name, push_title, push_body,
                locale, platform, campaign_type, overall_verdict,
                evaluator_expectations, label_status, lifecycle, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', '%s', 'Item', 'Title', 'Body', 'ru', 'PUSH',
                'PROMO', 'PASS', '{"%s":{"decision":"PASS",
                "findingCodes":[]}}', 'ADJUDICATED', 'ACTIVE', 1,
                'dataset-owner', '2026-08-30T12:00:00Z',
                'dataset-owner', '2026-08-30T12:00:00Z'
            )
            """).formatted(item, PROJECT, dataset, evaluator));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_revisions (
                id, project_id, dataset_id, revision_number,
                dataset_revision, purpose, item_count, content_sha256,
                created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', 1, 1, '%s', 1, '%s',
                'dataset-owner', '2026-08-30T12:00:00Z'
            )
            """).formatted(revision, PROJECT, dataset, purpose, contentHash));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_revision_items (
                revision_id, item_id, ordinal, item_revision, item_name,
                input_snapshot, oracle_snapshot, label_status,
                project_id, dataset_id
            ) VALUES (
                '%s', '%s', 1, 1, 'Item',
                '{"title":"Title","body":"Body"}',
                '{"overallVerdict":"PASS","evaluatorExpectations":{
                  "%s":{"decision":"PASS","findingCodes":[]}}}',
                'ADJUDICATED', '%s', '%s'
            )
            """).formatted(revision, item, evaluator, PROJECT, dataset));
    }

    private static void seedAnnotation(Statement statement)
        throws SQLException {
        // This calculator fixture deliberately models a batch that existed
        // before V752. New batches must pass the READY-pilot trigger; disable
        // that exact trigger only while materialising the historical row.
        statement.execute("""
            ALTER TABLE push_quality_annotation_batches
            DISABLE TRIGGER trg_push_quality_annotation_batch_pilot_binding
            """);
        try {
            statement.executeUpdate(("""
            INSERT INTO push_quality_annotation_batches (
                id, project_id, evaluator_code, policy_version_id,
                source_type, status, sampling_frame_snapshot,
                sampling_frame_hash, selected_sample_manifest,
                selected_sample_hash, sampling_design_digest,
                target_size, selected_size, adjudicated_size,
                remaining_labels, retention_policy_version,
                published_dataset_id, published_revision_id,
                aggregate_revision, created_by, created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', '%s', 'PRODUCTION_MONITORING',
                'PUBLISHED', '{}', '%s', '{}', '%s', '%s', 1, 1, 1, 0,
                'retention-v1', '%s', '%s', 8, 'annotation-owner',
                '2026-08-30T12:00:00Z', '2026-08-30T12:10:00Z'
            )
            """).formatted(
            BATCH, PROJECT, evaluator, POLICY, sha('7'), sha('8'), sha('9'),
            PRODUCTION_DATASET, PRODUCTION_REVISION
            ));
        } finally {
            statement.execute("""
                ALTER TABLE push_quality_annotation_batches
                ENABLE TRIGGER trg_push_quality_annotation_batch_pilot_binding
                """);
        }
        statement.executeUpdate(("""
            INSERT INTO push_quality_annotation_units (
                id, batch_id, project_id, evaluator_code, source_run_id,
                source_row_id, source_row_number, ordinal,
                frozen_input_hash, stratum, inclusion_probability,
                sampling_unit_id, cluster_id, sampling_stage,
                assignment_state, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', 1, 1, '%s',
                'ALL', 1, 'unit-1', 'cluster-1', 1, 'ADJUDICATED',
                '2026-08-30T12:00:00Z'
            )
            """).formatted(
            UNIT, BATCH, PROJECT, evaluator, SOURCE_RUN, PRODUCTION_ITEM,
            sha('a')
        ));
    }

    private static void seedTestRun(
        Statement statement,
        UUID run,
        UUID dataset,
        UUID revision,
        UUID item,
        String purpose,
        String seed
    ) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_test_runs (
                id, project_id, dataset_id, dataset_revision_id,
                profile_publication_id, profile_id, profile_version,
                execution_plan_digest, run_plan, purpose, status, revision,
                attempt, item_count, completed_item_count, failed_item_count,
                request_fingerprint, idempotency_key_hash, metrics,
                created_by, created_at, started_at, updated_at, completed_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', 1, '%s',
                '{"request":{"profilePublicationId":"%s"},
                  "publicationId":"%s"}', '%s',
                'COMPLETED', 2, 1, 1, 1, 0, '%s', '%s', '{}',
                'push-evaluator-quality-comparison-worker-v1',
                '2026-08-30T12:00:00Z', '2026-08-30T12:00:01Z',
                '2026-08-30T12:00:03Z', '2026-08-30T12:00:03Z'
            )
            """).formatted(
            run, PROJECT, dataset, revision, PUBLICATION, PROFILE, sha('b'),
            PUBLICATION, PUBLICATION, purpose, seed,
            PushEvaluatorQualityPolicyService.sha256Text("run:" + run)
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
            run, PROJECT, dataset, revision, evaluator, evaluatorVersion,
            evaluatorVersionNumber, sha('0'), sha('d'), seed
        ));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_test_run_items (
                run_id, revision_item_id, ordinal, item_snapshot, status,
                prediction, quality, completed_at, project_id, dataset_id,
                dataset_revision_id
            ) VALUES (
                '%s', '%s', 1, '{"title":"Title","body":"Body"}',
                'COMPLETED', '{"%s":{"decision":"PASS",
                "findingCodes":[]}}', '{}', '2026-08-30T12:00:02Z',
                '%s', '%s', '%s'
            )
            """).formatted(run, item, evaluator, PROJECT, dataset, revision));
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
            evaluatorVersionNumber, artifactDigest, POLICY, sha('d'), sha('e')
        ));
        seedEvidenceRef(
            statement, "GOLDEN", GOLDEN_DATASET, GOLDEN_REVISION,
            sha('e'), sha('a'), null
        );
        seedEvidenceRef(
            statement, "PRODUCTION", PRODUCTION_DATASET, PRODUCTION_REVISION,
            sha('f'), sha('b'), sha('9')
        );
        seedSlot(
            statement, GOLDEN_SLOT, "GOLDEN", GOLDEN_DATASET,
            GOLDEN_REVISION, GOLDEN_RUN, sha('1')
        );
        seedSlot(
            statement, PRODUCTION_SLOT, "PRODUCTION", PRODUCTION_DATASET,
            PRODUCTION_REVISION, PRODUCTION_RUN, sha('2')
        );
        advanceComparisonToProjection(statement);
    }

    private static void seedEvidenceRef(
        Statement statement,
        String source,
        UUID dataset,
        UUID revision,
        String population,
        String manifest,
        String design
    ) throws SQLException {
        String designValue = design == null ? "NULL" : "'" + design + "'";
        // This historical calculation fixture has no captured authority attestation.
        // Match V802's historical UNKNOWN semantics, not an invented AI/human approval.
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_comparison_evidence_refs (
                comparison_id, project_id, evaluator_code, source_type,
                dataset_id, dataset_revision_id, population_fingerprint,
                manifest_digest, sampling_design_digest, label_status,
                labeled_count, target_count, remaining_count,
                effective_sample_size, created_at, oracle_authority_model
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', '%s', '%s', %s,
                'READY', 1, 1, 0, 1, '2026-08-30T12:00:00Z', 'UNKNOWN'
            )
            """).formatted(
            COMPARISON, PROJECT, evaluator, source, dataset, revision,
            population, manifest, designValue
        ));
    }

    private static void seedSlot(
        Statement statement,
        UUID slot,
        String source,
        UUID dataset,
        UUID revision,
        UUID run,
        String hash
    ) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_comparison_run_slots (
                id, comparison_id, project_id, evaluator_code, source_type,
                side, dataset_id, dataset_revision_id, profile_publication_id,
                evaluator_version_id, evaluator_version_number,
                artifact_digest, request_fingerprint, idempotency_key_hash,
                status, fencing_token, aggregate_revision,
                attempt, created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', 'CANDIDATE', '%s', '%s',
                '%s', '%s', %d, '%s', '%s', '%s', 'RESERVED',
                0, 1, 1, '2026-08-30T12:00:00Z',
                '2026-08-30T12:00:00Z'
            )
            """).formatted(
            slot, COMPARISON, PROJECT, evaluator, source, dataset, revision,
            PUBLICATION, evaluatorVersion, evaluatorVersionNumber,
            artifactDigest, hash, hash
        ));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_comparison_run_slots
               SET status = 'QUEUED', test_run_id = '%s', fencing_token = 1,
                   aggregate_revision = 2,
                   updated_at = '2026-08-30T12:10:01Z'
             WHERE id = '%s'
            """).formatted(run, slot));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_comparison_run_slots
               SET status = 'RUNNING', aggregate_revision = 3,
                   updated_at = '2026-08-30T12:10:02Z'
             WHERE id = '%s'
            """).formatted(slot));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_comparison_run_slots
               SET status = 'COMPLETED', aggregate_revision = 4,
                   updated_at = '2026-08-30T12:10:03Z'
             WHERE id = '%s'
            """).formatted(slot));
    }

    private static void advanceComparisonToProjection(Statement statement)
        throws SQLException {
        for (String status : new String[]{
            "EVIDENCE_RUNS_QUEUED", "EVIDENCE_RUNNING",
            "OBSERVATIONS_PROJECTING"
        }) {
            statement.executeUpdate(("""
                UPDATE push_evaluator_quality_comparisons
                   SET status = '%s', aggregate_revision = aggregate_revision + 1,
                       updated_at = '2026-08-30T12:20:00Z'
                 WHERE id = '%s'
                """).formatted(status, COMPARISON));
        }
    }

    private static void seedObservation(
        Statement statement,
        UUID observation,
        UUID run,
        UUID dataset,
        UUID revision,
        UUID annotationBatch,
        String source,
        String population,
        String manifest
    ) throws SQLException {
        String batchValue = annotationBatch == null
            ? "NULL" : "'" + annotationBatch + "'";
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_observations (
                id, project_id, evaluator_code, evaluator_version_id,
                evaluator_version_number, artifact_digest, source_type,
                dataset_id, dataset_revision_id, test_run_id,
                annotation_batch_id, derived_revision, status,
                manifest_digest, population_fingerprint, slice_fingerprint,
                config_fingerprint, evidence_digest, technical_status,
                eligible_rows, evaluated_rows, decided_rows, missing_rows,
                error_rows, abstained_rows, projector_version,
                calculator_version, statistical_method_version,
                rng_algorithm_version, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', %d, '%s', '%s', '%s', '%s', '%s',
                %s, 1, 'READY', '%s', '%s', '%s', '%s', '%s', 'HEALTHY',
                1, 1, 1, 0, 0, 0, '%s', '%s', '%s', '%s',
                '2026-08-30T12:10:00Z'
            )
            """).formatted(
            observation, PROJECT, evaluator, evaluatorVersion,
            evaluatorVersionNumber, artifactDigest, source, dataset, revision,
            run, batchValue, manifest, population, sha('3'), sha('4'),
            sha('5'),
            PushEvaluatorQualityObservationProjector.PROJECTOR_VERSION,
            PushEvaluatorQualityObservationProjector.CALCULATOR_VERSION,
            PushEvaluatorQualityObservationProjector
                .STATISTICAL_METHOD_VERSION,
            PushEvaluatorQualityObservationProjector.RNG_ALGORITHM_VERSION
        ));
    }

    private static void seedMetrics(
        Statement statement,
        UUID observation,
        boolean production
    ) throws SQLException {
        insertMetric(statement, observation, "ACCURACY", "HIGHER_IS_BETTER",
            1, 1, 1, 0.80, 1.0);
        insertMetric(statement, observation, "RECALL", "HIGHER_IS_BETTER",
            1, 1, 1, 0.80, 1.0);
        insertMetric(statement, observation, "SPECIFICITY",
            "HIGHER_IS_BETTER", 1, 1, 1, 0.80, 1.0);
        insertMetric(statement, observation, "COVERAGE", "HIGHER_IS_BETTER",
            1, 1, 1, 0.80, 1.0);
        insertMetric(statement, observation, "DECISION_COVERAGE",
            "HIGHER_IS_BETTER", 1, 1, 1, 0.80, 1.0);
        insertMetric(statement, observation, "ABSTAIN_RATE",
            "LOWER_IS_BETTER", 0, 0, 1, 0, 0.20);
        insertMetric(statement, observation, "ERROR_RATE",
            "LOWER_IS_BETTER", 0, 0, 1, 0, 0.20);
        insertMetric(statement, observation, "MISSING_RATE",
            "LOWER_IS_BETTER", 0, 0, 1, 0, 0.20);
        if (production) {
            insertMetric(statement, observation, "KRIPPENDORFF_ALPHA",
                "HIGHER_IS_BETTER", 0.95, 0.95, 1, 0.85, 1.0);
        }
    }

    private static void insertMetric(
        Statement statement,
        UUID observation,
        String metric,
        String direction,
        double value,
        double numerator,
        double denominator,
        double lower,
        double upper
    ) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_metric_facts (
                id, observation_id, project_id, evaluator_code, slice_key,
                metric_code, direction, status, metric_value, numerator,
                denominator, sample_size, confidence_level, ci_lower,
                ci_upper, ci_method, weighted, variance_method, unit,
                created_at
            ) VALUES (
                gen_random_uuid(), '%s', '%s', '%s', 'ALL', '%s', '%s',
                'DEFINED', %s, %s, %s, 1, 0.95, %s, %s, 'TEST_INTERVAL',
                FALSE, 'TEST_INTERVAL', 'RATIO',
                '2026-08-30T12:10:00Z'
            )
            """).formatted(
            observation, PROJECT, evaluator, metric, direction,
            value, numerator, denominator, lower, upper
        ));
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

    private static void execute(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private static String sha(char value) {
        return Character.toString(value).repeat(64);
    }

    private static UUID uuid(long value) {
        return UUID.fromString(String.format(
            "74400000-0000-0000-0000-%012d", value
        ));
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }
}
