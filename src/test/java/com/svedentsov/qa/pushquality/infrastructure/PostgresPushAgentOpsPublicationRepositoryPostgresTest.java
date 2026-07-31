package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushAgentOpsPublicationProcessor;
import com.svedentsov.qa.pushquality.application
        .PushAgentOpsPublicationPort.ClaimedPublication;
import com.svedentsov.qa.pushquality.application.PushAgentOpsScorecardAdapter;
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

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushAgentOpsPublicationRepositoryPostgresTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "49100000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "49100000-0000-0000-0000-000000000002"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "49100000-0000-0000-0000-000000000003"
    );
    private static final UUID OUTBOX_ID = UUID.fromString(
            "49100000-0000-0000-0000-000000000004"
    );
    private static final DockerImageName PGVECTOR_IMAGE = DockerImageName
            .parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres");
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(PGVECTOR_IMAGE)
                    .withDatabaseName("qa_push_agentops_publication")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PushAgentOpsPublicationProcessor processor;
    private static PostgresPushAgentOpsPublicationRepository repository;
    private static PostgresPushAgentOpsScorecardQueryRepository scorecardQuery;

    @BeforeAll
    static void prepareDatabase() throws SQLException {
        POSTGRES.start();
        Flyway flyway = Flyway.configure()
                .dataSource(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                )
                .locations("classpath:db/migration")
                .load();
        assertThat(flyway.migrate().success).isTrue();

        seedCompletedRun();
        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                        + ":" + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        DatabaseClient database = DatabaseClient.create(connectionFactory);
        repository = new PostgresPushAgentOpsPublicationRepository(
                database,
                new R2dbcTransactionManager(connectionFactory),
                new ObjectMapper().findAndRegisterModules()
        );
        processor = new PushAgentOpsPublicationProcessor(
                repository,
                new PushAgentOpsScorecardAdapter()
        );
        scorecardQuery =
                new PostgresPushAgentOpsScorecardQueryRepository(database);
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void publishesCanonicalDecisionExactlyOnceWithSafeLineageAndAlert()
            throws SQLException {
        var readySnapshot = repository.queueSnapshot().block();
        assertThat(readySnapshot).isNotNull();
        assertThat(readySnapshot.depth()).isOne();
        assertThat(readySnapshot.oldestReadyAge())
                .isGreaterThanOrEqualTo(Duration.ZERO);

        ClaimedPublication firstClaim = repository.claimNext(
                "agentops-publication-fence-a",
                Duration.ofMinutes(2)
        ).block();
        assertThat(firstClaim).isNotNull();
        assertThat(firstClaim.attemptCount()).isOne();
        assertThat(repository.queueSnapshot().block().depth()).isZero();
        Instant initialLeaseExpiry = publicationLeaseExpiry();
        assertThat(repository.renewLease(
                firstClaim,
                Duration.ofSeconds(1)
        ).block()).isTrue();
        assertThat(publicationLeaseExpiry())
                .isAfterOrEqualTo(initialLeaseExpiry);

        expirePublicationLease();
        assertThat(repository.queueSnapshot().block().depth()).isOne();
        assertThat(repository.renewLease(
                firstClaim,
                Duration.ofMinutes(1)
        ).block()).isFalse();
        assertThat(repository.retryOrFail(
                firstClaim,
                "STALE_OWNER",
                Duration.ofSeconds(1),
                5
        ).block()).isFalse();

        ClaimedPublication reclaimed = repository.claimNext(
                "agentops-publication-fence-b",
                Duration.ofMinutes(1)
        ).block();
        assertThat(reclaimed).isNotNull();
        assertThat(reclaimed.attemptCount()).isEqualTo(2);
        assertThat(reclaimed.leaseToken())
                .isNotEqualTo(firstClaim.leaseToken());
        assertThat(repository.queueSnapshot().block().depth()).isZero();
        expirePublicationLease();

        assertThat(processor.processNext(
                "agentops-publication-test",
                Duration.ofMinutes(1),
                Duration.ofSeconds(1),
                3
        ).block()).isTrue();
        assertThat(processor.processNext(
                "agentops-publication-test",
                Duration.ofMinutes(1),
                Duration.ofSeconds(1),
                3
        ).block()).isFalse();

        var projected = scorecardQuery.find(PROJECT_ID, RUN_ID).block();
        assertThat(projected).isNotNull();
        assertThat(projected.projectId()).isEqualTo(PROJECT_ID);
        assertThat(projected.runId()).isEqualTo(RUN_ID);
        assertThat(projected.totalScore())
                .isEqualByComparingTo(new BigDecimal("91.500"));
        assertThat(projected.verdict()).isEqualTo("BLOCK");
        assertThat(projected.metrics())
                .singleElement()
                .satisfies(metric -> {
                    assertThat(metric.metricCode())
                            .isEqualTo(
                                    "push_content_canonical_score"
                            );
                    assertThat(metric.metricName())
                            .isEqualTo(
                                    "Push content canonical score"
                            );
                    assertThat(metric.groupCode()).isEqualTo("quality");
                    assertThat(metric.weightPercent())
                            .isEqualByComparingTo("100.000");
                });
        assertThat(projected.hardGates())
                .singleElement()
                .satisfies(gate -> {
                    assertThat(gate.metricCode())
                            .isEqualTo("push_batch_block");
                    assertThat(gate.passed()).isFalse();
                });
        assertThat(projected.batchAggregates().totalRows())
                .isEqualTo(4);
        assertThat(projected.batchAggregates().rowVerdictRates())
                .extracting(
                        rate -> rate.code() + ":" + rate.count()
                                + ":" + rate.rate()
                )
                .containsExactly(
                        "BLOCK:1:0.2500",
                        "REVIEW:0:0.0000",
                        "WARN:0:0.0000",
                        "PASS:3:0.7500"
                );
        assertThat(projected.batchAggregates().issueRates())
                .singleElement()
                .satisfies(rate -> {
                    assertThat(rate.code())
                            .isEqualTo("UNRESOLVED_PLACEHOLDER");
                    assertThat(rate.count()).isOne();
                    assertThat(rate.denominator()).isOne();
                    assertThat(rate.rate())
                            .isEqualByComparingTo("1.0000");
                });
        assertThat(projected.lineage().profileVersion()).isOne();
        assertThat(projected.lineage().ruleVersion())
                .isEqualTo("push-deterministic-rules-v1");
        assertThat(projected.lineage().calibrationProfileVersion())
                .isEqualTo("gpt-oss-20b-ru-v15");
        assertThat(projected.lineage().sourceSha256())
                .isEqualTo("c".repeat(64));
        assertThat(projected.relatedAlert()).isNotNull();
        assertThat(projected.relatedAlert().severity())
                .isEqualTo("CRITICAL");
        assertThat(projected.relatedAlert().detailsUrl())
                .contains("projectId=" + PROJECT_ID)
                .contains("pushRunId=" + RUN_ID)
                .contains("alertId=" + projected.relatedAlert().alertId());
        assertThat(scorecardQuery.find(
                UUID.randomUUID(),
                RUN_ID
        ).blockOptional()).isEmpty();
        assertThat(scorecardQuery.find(
                PROJECT_ID,
                UUID.randomUUID()
        ).blockOptional()).isEmpty();

        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            try (ResultSet result = statement.executeQuery("""
                    SELECT
                        scorecard.id,
                        scorecard.project_id,
                        scorecard.run_id,
                        scorecard.total_score,
                        scorecard.verdict,
                        scorecard.metric_scores::text AS metric_scores
                    FROM agentops_scorecards scorecard
                    WHERE scorecard.model_version_id =
                        '48900000-0000-0000-0000-000000000003'
                      AND scorecard.run_id =
                        '49100000-0000-0000-0000-000000000003'
                    """)) {
                assertThat(result.next()).isTrue();
                UUID scorecardId = result.getObject("id", UUID.class);
                assertThat(result.getObject("project_id", UUID.class))
                        .isEqualTo(PROJECT_ID);
                assertThat(result.getObject("run_id", UUID.class))
                        .isEqualTo(RUN_ID);
                assertThat(result.getBigDecimal("total_score"))
                        .isEqualByComparingTo(new BigDecimal("91.500"));
                assertThat(result.getString("verdict")).isEqualTo("BLOCK");
                assertThat(result.getString("metric_scores"))
                        .contains("push_content_canonical_score")
                        .contains("91.500");
                assertThat(result.next()).isFalse();

                assertThat(count(statement, """
                        SELECT COUNT(*)
                        FROM agentops_metric_results
                        WHERE scorecard_id = '%s'
                          AND metric_code =
                            'push_content_canonical_score'
                          AND raw_value = 91.500
                          AND normalized_score = 91.500
                          AND collector_type = 'pushquality_adapter'
                        """.formatted(scorecardId))).isOne();
                assertThat(count(statement, """
                        SELECT COUNT(*)
                        FROM agentops_run_lineage_events
                        WHERE id = '%s'
                          AND run_id = '%s'
                          AND scorecard_id = '%s'
                          AND payload::text LIKE
                            '%%/ai-agent-testing/push-quality/%s%%'
                          AND payload::text LIKE
                            '%%scorecardId=%s%%'
                        """.formatted(
                        OUTBOX_ID,
                        RUN_ID,
                        scorecardId,
                        RUN_ID,
                        scorecardId
                ))).isOne();
                assertThat(count(statement, """
                        SELECT COUNT(*)
                        FROM agent_alerts
                        WHERE project_id = '%s'
                          AND run_id = '%s'
                          AND scorecard_id = '%s'
                          AND severity = 'CRITICAL'
                          AND source_code = 'BLOCK'
                          AND details::text LIKE
                            '%%/ai-agent-testing/push-quality/%s%%'
                        """.formatted(
                        PROJECT_ID,
                        RUN_ID,
                        scorecardId,
                        RUN_ID
                ))).isOne();
                assertThat(count(statement, """
                        SELECT COUNT(*)
                        FROM push_agentops_publication_outbox
                        WHERE id = '%s'
                          AND status = 'PUBLISHED'
                          AND scorecard_id = '%s'
                          AND attempt_count = 3
                          AND lease_owner IS NULL
                          AND failure_code IS NULL
                        """.formatted(OUTBOX_ID, scorecardId))).isOne();
            }

            try (ResultSet result = statement.executeQuery("""
                    SELECT concat_ws(
                        ' ',
                        scorecard.group_scores::text,
                        scorecard.metric_scores::text,
                        scorecard.hard_gate_results::text,
                        scorecard.recommendation_refs::text,
                        lineage.payload::text,
                        alert.details::text,
                        alert.message
                    ) AS published_payload
                    FROM agentops_scorecards scorecard
                    JOIN agentops_run_lineage_events lineage
                      ON lineage.scorecard_id = scorecard.id
                    JOIN agent_alerts alert
                      ON alert.scorecard_id = scorecard.id
                    WHERE scorecard.run_id =
                        '49100000-0000-0000-0000-000000000003'
                    """)) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("published_payload"))
                        .doesNotContain(
                                "recipient",
                                "message content",
                                "secret@example.test"
                        );
                assertThat(result.next()).isFalse();
            }
        }
    }

    private static Instant publicationLeaseExpiry() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT lease_expires_at
                       FROM push_agentops_publication_outbox
                      WHERE id = '49100000-0000-0000-0000-000000000004'
                     """)) {
            assertThat(result.next()).isTrue();
            return result.getTimestamp(1).toInstant();
        }
    }

    private static void expirePublicationLease() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            assertThat(statement.executeUpdate("""
                    UPDATE push_agentops_publication_outbox
                       SET lease_expires_at = clock_timestamp()
                           - interval '1 second'
                     WHERE id = '49100000-0000-0000-0000-000000000004'
                       AND status = 'CLAIMED'
                    """)).isOne();
        }
    }

    private static void seedCompletedRun() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO test_case_projects (
                        id, name, created_by
                    ) VALUES (
                        '49100000-0000-0000-0000-000000000001',
                        'Push AgentOps publication test',
                        'test-owner'
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profiles (
                        id, project_id, name, version, status,
                        profile_schema_version, platform_profile,
                        brand_policy, rules_json, thresholds_json,
                        model_capability_profile, calibration_policy,
                        config_fingerprint, created_by
                    ) VALUES (
                        '49100000-0000-0000-0000-000000000002',
                        '49100000-0000-0000-0000-000000000001',
                        'publication-test', 1, 'PUBLISHED',
                        'push-evaluation-profile-v1',
                        '{}', '{}', '{}', '{}', '{}', '{}',
                        repeat('a', 64), 'test-owner'
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_runs (
                        id, project_id, owner_id, source_state,
                        preflight_status, preflight_summary_json,
                        column_mapping_json, input_snapshot_json,
                        profile_id, profile_version, status, progress,
                        total_rows, processed_rows,
                        partial_failure_count, total_score, verdict,
                        decision_version, created_at, uploaded_at,
                        started_at, updated_at, completed_at,
                        root_run_id, run_type, input_snapshot_hash,
                        config_fingerprint, source_sha256, version,
                        retention_deadline, source_expires_at,
                        metadata_expires_at
                    ) VALUES (
                        '49100000-0000-0000-0000-000000000003',
                        '49100000-0000-0000-0000-000000000001',
                        'test-owner', 'AVAILABLE', 'READY', '{}', '{}',
                        '{}',
                        '49100000-0000-0000-0000-000000000002',
                        1, 'COMPLETED', 1, 4, 4, 0, 91.500,
                        'BLOCK', 1,
                        '2026-07-28T07:59:00Z',
                        '2026-07-28T08:00:00Z',
                        '2026-07-28T08:01:00Z',
                        '2026-07-28T08:02:00Z',
                        '2026-07-28T08:02:00Z',
                        '49100000-0000-0000-0000-000000000003',
                        'INITIAL', repeat('b', 64), repeat('a', 64),
                        repeat('c', 64), 1,
                        '2026-08-04T08:02:00Z',
                        '2026-08-04T08:02:00Z',
                        '2027-07-28T08:02:00Z'
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO push_content_revisions (
                        id, project_id, origin_row_id, content_hash,
                        encrypted_artifact_locator, content_visibility,
                        created_by, created_at, retention_deadline
                    ) VALUES (
                        '49100000-0000-0000-0000-000000000007',
                        '49100000-0000-0000-0000-000000000001',
                        '49100000-0000-0000-0000-000000000005',
                        repeat('f', 64),
                        'pushquality://projects/49100000-0000-0000-0000-000000000001/runs/49100000-0000-0000-0000-000000000003/normalized/49100000-0000-0000-0000-000000000007',
                        'AVAILABLE', 'test-owner',
                        '2026-07-28T08:00:30Z',
                        '2026-08-04T08:02:00Z'
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_rows (
                        id, project_id, run_id, row_number,
                        origin_row_id, user_id_hmac, content_hash,
                        system_verdict, effective_verdict,
                        quality_score, max_severity,
                        requires_human_review, semantic_state,
                        review_state, source_state, content_visibility,
                        display_metrics_json, row_version,
                        created_at, updated_at
                    ) VALUES (
                        '49100000-0000-0000-0000-000000000006',
                        '49100000-0000-0000-0000-000000000001',
                        '49100000-0000-0000-0000-000000000003',
                        1,
                        '49100000-0000-0000-0000-000000000005',
                        repeat('9', 64), repeat('f', 64),
                        'BLOCK', 'BLOCK', 91.500, 'CRITICAL',
                        true, 'COMPLETED', 'PENDING',
                        'AVAILABLE', 'AVAILABLE', '{}', 1,
                        '2026-07-28T08:00:30Z',
                        '2026-07-28T08:02:00Z'
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO push_row_evaluations (
                        id, project_id, source_run_id, root_run_id,
                        source_row_id, origin_row_id,
                        content_revision_id, revision_number, trigger,
                        status, contributes_to_batch_verdict,
                        system_verdict, quality_score, max_severity,
                        semantic_state, profile_version, rule_version,
                        prompt_version, rubric_version,
                        model_capability_profile_version,
                        model_fingerprint,
                        calibration_profile_version,
                        calibration_status,
                        recommendation_policy_version,
                        improvement_plan_json,
                        semantic_cache_policy, cache_status,
                        attempt_count, version, idempotency_key_hash,
                        created_by, created_at, started_at, completed_at
                    ) VALUES (
                        '49100000-0000-0000-0000-000000000008',
                        '49100000-0000-0000-0000-000000000001',
                        '49100000-0000-0000-0000-000000000003',
                        '49100000-0000-0000-0000-000000000003',
                        '49100000-0000-0000-0000-000000000006',
                        '49100000-0000-0000-0000-000000000005',
                        '49100000-0000-0000-0000-000000000007',
                        1, 'BATCH_INITIAL', 'COMPLETED', true,
                        'BLOCK', 91.500, 'CRITICAL', 'COMPLETED', 1,
                        'push-deterministic-rules-v1',
                        'push-semantic-initial-prompts-v1',
                        'push-semantic-rubrics-v1',
                        'gpt-oss-20b-local-v1', repeat('d', 64),
                        'gpt-oss-20b-ru-v15', 'UNCALIBRATED',
                        'push-remediation-v1',
                        '{
                          "status": "NOT_APPLICABLE",
                          "reasonCode": "NO_ACTION_REQUIRED",
                          "summary": null,
                          "orderedFindingIds": [],
                          "generatedRewriteAvailable": false,
                          "definitionVersion": "push-remediation-v1"
                        }',
                        'ALLOW_REUSE', 'MISS', 1, 0, repeat('e', 64),
                        'test-owner',
                        '2026-07-28T08:00:30Z',
                        '2026-07-28T08:01:00Z',
                        '2026-07-28T08:02:00Z'
                    )
                    """);
            statement.executeUpdate("""
                    UPDATE push_evaluation_rows
                       SET initial_row_evaluation_id =
                               '49100000-0000-0000-0000-000000000008',
                           latest_row_evaluation_id =
                               '49100000-0000-0000-0000-000000000008'
                     WHERE id =
                           '49100000-0000-0000-0000-000000000006'
                    """);
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_findings (
                        id, project_id, run_id, row_id,
                        row_evaluation_id, rule_code, severity,
                        verification_status, calibration_status,
                        evidence, details_json, source, rule_version,
                        remediation_status, remediation_reason_code,
                        remediation_action_code,
                        remediation_target_fields,
                        remediation_guidance,
                        remediation_constraints_json,
                        requires_external_fact, remediation_source,
                        remediation_validation_status,
                        remediation_definition_version, created_at
                    ) VALUES (
                        '49100000-0000-0000-0000-000000000009',
                        '49100000-0000-0000-0000-000000000001',
                        '49100000-0000-0000-0000-000000000003',
                        '49100000-0000-0000-0000-000000000006',
                        '49100000-0000-0000-0000-000000000008',
                        'UNRESOLVED_PLACEHOLDER', 'CRITICAL',
                        'NOT_REQUIRED', 'NOT_APPLICABLE',
                        '[]', '{}', 'DETERMINISTIC',
                        'push-deterministic-rules-v1',
                        'NEEDS_CONTEXT', 'REFERENCE_SOURCE_MISSING',
                        'REPLACE_PLACEHOLDER', '["title"]',
                        'Replace the placeholder with confirmed content.',
                        '["PRESERVE_VERIFIED_FACTS","DO_NOT_AUTO_APPLY"]',
                        true, 'RULE_TEMPLATE', 'VALIDATED',
                        'push-remediation-v1',
                        '2026-07-28T08:01:30Z'
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_state_events (
                        id, project_id, run_id, sequence_number,
                        previous_status, new_status, reason_code,
                        actor_id, occurred_at, metadata_json
                    ) VALUES (
                        gen_random_uuid(),
                        '49100000-0000-0000-0000-000000000001',
                        '49100000-0000-0000-0000-000000000003',
                        1, 'AGGREGATING', 'COMPLETED',
                        'EVALUATION_COMPLETED', 'push-worker',
                        '2026-07-28T08:02:00Z',
                        '{
                          "thresholdVersion": "push-thresholds-v1",
                          "hardGatePolicyVersion":
                            "push-hard-gates-v1",
                          "blockedRows": 1,
                          "reviewRows": 0,
                          "warningRows": 0,
                          "passedRows": 3
                        }'
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO push_agentops_publication_outbox (
                        id, project_id, run_id, publication_type,
                        metadata_expires_at
                    ) VALUES (
                        '49100000-0000-0000-0000-000000000004',
                        '49100000-0000-0000-0000-000000000001',
                        '49100000-0000-0000-0000-000000000003',
                        'COMPLETED_BATCH_SCORECARD',
                        '2027-07-28T08:02:00Z'
                    )
                    """);
        }
    }

    private static int count(Statement statement, String sql)
            throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }
}
