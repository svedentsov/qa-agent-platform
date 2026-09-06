package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionPort.BaselineHead;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionPort.DecideCommand;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionPort.DecisionCommitted;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionPort.DecisionContext;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionPort.GoldenCommand;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.DecisionSubtype;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.HumanVerdict;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushEvaluatorQualityDecisionRepository;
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
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorQualityDecisionRepositoryPostgresTest {

    private static final UUID PROJECT = uuid(1);
    private static final UUID POLICY = uuid(2);
    private static final UUID GOLDEN_DATASET = uuid(3);
    private static final UUID PRODUCTION_DATASET = uuid(4);
    private static final UUID GOLDEN_REVISION = uuid(5);
    private static final UUID PRODUCTION_REVISION = uuid(6);
    private static final UUID ANNOTATION_BATCH = uuid(7);
    private static final UUID PROFILE = uuid(8);
    private static final UUID PUBLICATION = uuid(9);
    private static final UUID VERSION_TWO_PUBLICATION = uuid(900);
    private static final UUID CALIBRATION_DATASET = uuid(12);
    private static final UUID CALIBRATION_REVISION = uuid(13);
    private static final UUID CALIBRATION_ITEM = uuid(14);
    private static final UUID ANNOTATION_PILOT = uuid(15);
    private static final UUID ANNOTATION_PILOT_SLOT = uuid(16);
    private static final UUID CALIBRATION_RUN = uuid(17);
    private static final UUID RUN_V1_GOLDEN = uuid(30);
    private static final UUID RUN_V1_PRODUCTION = uuid(31);
    private static final UUID RUN_V2_GOLDEN = uuid(32);
    private static final UUID RUN_V2_PRODUCTION = uuid(33);
    private static final UUID OBS_V1_GOLDEN = uuid(40);
    private static final UUID OBS_V1_PRODUCTION = uuid(41);
    private static final UUID OBS_V2_GOLDEN = uuid(42);
    private static final UUID OBS_V2_PRODUCTION = uuid(43);
    private static final UUID INITIAL_COMPARISON = uuid(50);
    private static final UUID PAIR_COMPARISON = uuid(51);
    private static final UUID STALE_COMPARISON = uuid(52);
    private static final UUID BLOCKED_COMPARISON = uuid(53);
    private static final UUID AUTHOR_CONFLICT_COMPARISON = uuid(54);
    private static final UUID CONCURRENT_COMPARISON = uuid(55);
    private static final Instant NOW = Instant.parse("2026-08-30T12:00:00Z");

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16")
                .asCompatibleSubstituteFor("postgres")
        ).withDatabaseName("qa_evaluator_quality_decisions")
            .withUsername("qa").withPassword("qa");

    private static PostgresPushEvaluatorQualityDecisionRepository repository;
    private static String evaluator;
    private static EvaluatorVersionRef versionOne;
    private static EvaluatorVersionRef versionTwo;
    private static ProfileRef profile;

    private record ProfileRef(UUID publicationId, UUID profileId, long version) {
    }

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
        resolveCatalogReferences();
        seedCoreEvidence();

        ConnectionFactory factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushEvaluatorQualityDecisionRepository(
            DatabaseClient.create(factory), new R2dbcTransactionManager(factory),
            new ObjectMapper().findAndRegisterModules()
        );
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void promotesRevokesPinsAndRejectsUnsafeOrStaleDecisionsAtomically()
        throws SQLException {
        seedComparison(
            INITIAL_COMPARISON, true, "INITIAL_BASELINE_READY", 0, 100
        );
        assertReadyPilotBinding();
        DecisionContext initial = requiredContext(INITIAL_COMPARISON);
        DecisionCommitted first = repository.decide(command(
            uuid(60), initial, HumanVerdict.APPROVED,
            DecisionSubtype.INITIAL_BASELINE, null, "qa-lead", 1, 1
        )).block();

        assertThat(first).isNotNull();
        assertThat(first.verdict()).isEqualTo(HumanVerdict.APPROVED);
        assertHead(versionOne, null, 1, 1);
        Throwable retentionRelease = catchThrowable(() -> {
            try (Connection connection = connection();
                 Statement statement = connection.createStatement()) {
                statement.executeUpdate(("""
                    UPDATE push_quality_annotation_batches
                       SET retention_hold_active = FALSE
                     WHERE id = '%s'
                    """).formatted(ANNOTATION_BATCH));
            }
        });
        assertThat(rootMessage(retentionRelease))
            .contains("Active approval evidence must retain raw content");

        DecisionCommitted replay = repository.decide(command(
            UUID.randomUUID(), initial, HumanVerdict.APPROVED,
            DecisionSubtype.INITIAL_BASELINE, null, "qa-lead", 1, 1
        )).block();
        DecisionCommitted mismatch = repository.decide(command(
            UUID.randomUUID(), initial, HumanVerdict.APPROVED,
            DecisionSubtype.INITIAL_BASELINE, null, "qa-lead", 1, 99
        )).block();
        assertThat(replay).isNotNull();
        assertThat(replay.eventId()).isEqualTo(first.eventId());
        assertThat(mismatch).isNull();

        seedComparison(PAIR_COMPARISON, false, "IMPROVEMENT_LIKELY", 1, 200);
        seedComparison(
            CONCURRENT_COMPARISON, false, "IMPROVEMENT_LIKELY", 1, 250
        );
        DecisionContext pair = requiredContext(PAIR_COMPARISON);
        DecisionContext concurrent = requiredContext(CONCURRENT_COMPARISON);
        List<RaceOutcome> outcomes = Flux.just(
                command(
                    uuid(61), pair, HumanVerdict.APPROVED,
                    DecisionSubtype.STANDARD, null, "qa-lead-a", 2, 2
                ),
                command(
                    uuid(68), concurrent, HumanVerdict.APPROVED,
                    DecisionSubtype.STANDARD, null, "qa-lead-b", 2, 9
                )
            )
            .flatMap(value -> repository.decide(value)
                .map(committed -> new RaceOutcome(committed, null))
                .onErrorResume(failure -> Mono.just(
                    new RaceOutcome(null, failure)
                )), 2)
            .collectList()
            .block();
        assertThat(outcomes).isNotNull().hasSize(2);
        List<DecisionCommitted> committed = outcomes.stream()
            .map(RaceOutcome::committed)
            .filter(Objects::nonNull)
            .toList();
        List<Throwable> rejected = outcomes.stream()
            .map(RaceOutcome::failure)
            .filter(Objects::nonNull)
            .toList();
        assertThat(committed).hasSize(1);
        assertThat(rejected).hasSize(1);
        assertThat(rootMessage(rejected.getFirst()))
            .contains("Active evaluator baseline changed");
        assertThat(count("push_evaluator_quality_decisions")).isEqualTo(2);
        assertThat(count("push_evaluator_quality_baseline_events")).isEqualTo(2);

        DecisionCommitted second = committed.getFirst();
        assertThat(second).isNotNull();
        assertHead(versionTwo, null, 2, 2);

        DecisionContext pairForRevoke = requiredContext(second.comparisonId());
        List<RaceOutcome> revokeOutcomes = Flux.just(
                command(
                    uuid(62), pairForRevoke, HumanVerdict.REVOKED,
                    DecisionSubtype.REVOKE, "Rollback after QA review",
                    "qa-lead", 3, 3
                ),
                command(
                    uuid(69), pairForRevoke, HumanVerdict.REVOKED,
                    DecisionSubtype.REVOKE, "Concurrent rollback attempt",
                    "qa-lead-b", 9, 9
                )
            )
            .flatMap(value -> repository.decide(value)
                .map(committedDecision -> new RaceOutcome(
                    committedDecision, null
                ))
                .onErrorResume(failure -> Mono.just(
                    new RaceOutcome(null, failure)
                )), 2)
            .collectList()
            .block();
        assertThat(revokeOutcomes).isNotNull().hasSize(2);
        List<DecisionCommitted> committedRevokes = revokeOutcomes.stream()
            .map(RaceOutcome::committed)
            .filter(Objects::nonNull)
            .toList();
        List<Throwable> rejectedRevokes = revokeOutcomes.stream()
            .map(RaceOutcome::failure)
            .filter(Objects::nonNull)
            .toList();
        assertThat(committedRevokes).hasSize(1);
        assertThat(rejectedRevokes).hasSize(1);
        assertThat(rootMessage(rejectedRevokes.getFirst()))
            .contains("active approved evaluator baseline");

        DecisionCommitted revoked = committedRevokes.getFirst();
        assertThat(revoked).isNotNull();
        assertThat(revoked.verdict()).isEqualTo(HumanVerdict.REVOKED);
        assertHead(versionOne, null, 3, 3);
        long decisionsAfterRevoke = count("push_evaluator_quality_decisions");
        long eventsAfterRevoke = count("push_evaluator_quality_baseline_events");
        Throwable repeatedRevoke = catchThrowable(() -> repository.decide(command(
            uuid(70), requiredContext(second.comparisonId()), HumanVerdict.REVOKED,
            DecisionSubtype.REVOKE, "Repeated inactive rollback", "qa-lead-c",
            10, 10
        )).block());
        assertThat(rootMessage(repeatedRevoke))
            .contains("active approved evaluator baseline");
        assertThat(count("push_evaluator_quality_decisions"))
            .isEqualTo(decisionsAfterRevoke);
        assertThat(count("push_evaluator_quality_baseline_events"))
            .isEqualTo(eventsAfterRevoke);

        seedComparison(STALE_COMPARISON, false, "IMPROVEMENT_LIKELY", 3, 300);
        BaselineHead pinned = repository.golden(golden(
            uuid(63), versionTwo, true, 3, "Pin validated golden version",
            "qa-lead", 4, 4
        )).block();
        assertThat(pinned).isNotNull();
        assertHead(versionOne, versionTwo, 4, 4);

        BaselineHead pinReplay = repository.golden(golden(
            UUID.randomUUID(), versionTwo, true, 3,
            "Pin validated golden version", "qa-lead", 4, 4
        )).block();
        BaselineHead pinMismatch = repository.golden(golden(
            UUID.randomUUID(), versionOne, true, 3,
            "Pin a different golden version", "qa-lead", 4, 98
        )).block();
        assertThat(pinReplay).isNotNull();
        assertThat(pinReplay.aggregateRevision()).isEqualTo(4);
        assertThat(pinMismatch).isNull();

        Throwable stale = catchThrowable(() -> repository.decide(command(
            uuid(64), requiredContext(STALE_COMPARISON), HumanVerdict.APPROVED,
            DecisionSubtype.STANDARD, null, "qa-lead", 5, 5
        )).block());
        assertThat(rootMessage(stale))
            .contains("Active evaluator baseline changed");

        BaselineHead unpinned = repository.golden(golden(
            uuid(65), null, false, 4, "Remove temporary golden pin",
            "qa-lead", 6, 6
        )).block();
        assertThat(unpinned).isNotNull();
        assertHead(versionOne, null, 5, 5);

        seedComparison(
            BLOCKED_COMPARISON, false, "TECHNICAL_BLOCKED", 5, 400
        );
        Throwable hardBlocked = catchThrowable(() -> repository.decide(command(
            uuid(66), requiredContext(BLOCKED_COMPARISON),
            HumanVerdict.APPROVED, DecisionSubtype.STANDARD, null,
            "qa-lead", 7, 7
        )).block());
        assertThat(rootMessage(hardBlocked))
            .contains("Hard evaluator quality block cannot be overridden");

        seedComparison(
            AUTHOR_CONFLICT_COMPARISON, false, "NO_MATERIAL_CHANGE", 5, 500
        );
        Throwable authorConflict = catchThrowable(() -> repository.decide(command(
            uuid(67), requiredContext(AUTHOR_CONFLICT_COMPARISON),
            HumanVerdict.APPROVED, DecisionSubtype.STANDARD, null,
            versionTwo.authorId(), 8, 8
        )).block());
        assertThat(rootMessage(authorConflict))
            .contains("separation-of-duties violation");

        assertThat(count("push_evaluator_quality_baseline_heads")).isOne();
        assertThat(count("push_evaluator_quality_decisions")).isEqualTo(3);
        assertThat(count("push_evaluator_quality_baseline_events")).isEqualTo(5);
        assertThat(baselineSequences()).containsExactly(1L, 2L, 3L, 4L, 5L);
        assertThat(decisionVerdicts()).containsExactly(
            "APPROVED", "APPROVED", "REVOKED"
        );
    }

    @Test
    void rejectsMismatchedPilotSnapshotOnNewAnnotationBatch() {
        Throwable mismatch = catchThrowable(() -> {
            try (Connection connection = connection();
                 Statement statement = connection.createStatement()) {
                statement.executeUpdate(("""
                    INSERT INTO push_quality_annotation_batches (
                        id, project_id, evaluator_code, policy_version_id,
                        source_type, status, target_size, selected_size,
                        adjudicated_size, remaining_labels,
                        retention_policy_version, aggregate_revision,
                        created_by, created_at, updated_at,
                        pilot_snapshot_id, pilot_snapshot, pilot_hash,
                        sample_size_method, sample_size_calculated_at,
                        raw_content_retention_until, retention_hold_active
                    ) VALUES (
                        '%s', '%s', '%s', '%s', 'PRODUCTION_MONITORING',
                        'DRAFT', 1, 0, 0, 1, 'production-content-retention-v1',
                        1, 'annotation-owner', CURRENT_TIMESTAMP,
                        CURRENT_TIMESTAMP, '%s', '%s'::jsonb, '%s',
                        'sample-size-v3', '2026-08-30T11:16:07Z',
                        CURRENT_TIMESTAMP + INTERVAL '365 days', TRUE
                    )
                    """).formatted(
                    uuid(18), PROJECT, evaluator, POLICY, ANNOTATION_PILOT,
                    pilotSnapshot(), hash(99999)
                ));
            }
        });

        assertThat(rootMessage(mismatch))
            .contains("Annotation batch pilot snapshot is not READY or lineage-bound");
    }

    private record RaceOutcome(
        DecisionCommitted committed,
        Throwable failure
    ) {
    }

    @Test
    void representativeFleetLatestMarkerPlanUsesBoundedReadIndexes()
        throws SQLException {
        UUID performanceProject = UUID.fromString(
            "74700000-0000-0000-0000-000000000001"
        );
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('%s', 'Evaluator quality plan fixture', 'perf-test')
                ON CONFLICT (id) DO NOTHING
                """).formatted(performanceProject));
            statement.executeUpdate(("""
                INSERT INTO push_evaluator_quality_policy_versions (
                    id, project_id, evaluator_code, version_number, status,
                    task_type, risk_mode, primary_metric, policy_json,
                    content_hash, author_id, created_at, published_at
                )
                SELECT
                    ('74710000-0000-0000-0000-'
                        || lpad(evaluator_no::text, 12, '0'))::uuid,
                    '%s',
                    'PERF_CHECK_' || lpad(evaluator_no::text, 3, '0'),
                    1, 'PUBLISHED', 'BINARY', 'BALANCED', 'F1', '{}'::jsonb,
                    repeat(md5('policy-' || evaluator_no::text), 2),
                    'perf-test', '2026-08-01T00:00:00Z',
                    '2026-08-01T00:00:01Z'
                  FROM generate_series(1, 125) evaluator_no
                """).formatted(performanceProject));
            statement.executeUpdate(("""
                INSERT INTO push_evaluator_quality_comparisons (
                    id, project_id, evaluator_code, purpose, comparison_type,
                    candidate_version_id, candidate_version_number,
                    candidate_artifact_digest, candidate_author_id,
                    policy_version_id, status, request_fingerprint,
                    idempotency_key_hash, baseline_head_revision_at_creation,
                    aggregate_revision, failure_code, created_by,
                    created_at, updated_at
                )
                SELECT
                    ('74720000-' || lpad(evaluator_no::text, 4, '0')
                        || '-' || lpad(run_no::text, 4, '0') || '-0000-'
                        || lpad((evaluator_no * 1000 + run_no)::text, 12, '0'))
                        ::uuid,
                    '%s',
                    'PERF_CHECK_' || lpad(evaluator_no::text, 3, '0'),
                    'EXPLORATORY', 'INITIAL_BASELINE',
                    '74730000-0000-0000-0000-000000000001', 1,
                    repeat(md5('artifact'), 2), 'perf-author',
                    ('74710000-0000-0000-0000-'
                        || lpad(evaluator_no::text, 12, '0'))::uuid,
                    'FAILED',
                    repeat(md5('request-' || evaluator_no || '-' || run_no), 2),
                    repeat(md5('idem-' || evaluator_no || '-' || run_no), 2),
                    0, 1, 'PERF_FIXTURE', 'perf-test',
                    '2026-08-01T00:00:00Z'::timestamptz
                        + make_interval(mins => run_no, secs => evaluator_no),
                    '2026-08-01T00:00:00Z'::timestamptz
                        + make_interval(mins => run_no, secs => evaluator_no)
                  FROM generate_series(1, 125) evaluator_no
                 CROSS JOIN generate_series(1, 110) run_no
                """).formatted(performanceProject));
            statement.execute("ANALYZE push_evaluator_quality_comparisons");
            statement.execute("ANALYZE push_evaluator_quality_decisions");
        }

        String plan = explain(("""
            SELECT DISTINCT ON (comparison.evaluator_code)
                   comparison.evaluator_code, comparison.id,
                   comparison.recommendation, decision.verdict,
                   comparison.status, comparison.aggregate_revision,
                   comparison.updated_at
              FROM push_evaluator_quality_comparisons comparison
         LEFT JOIN LATERAL (
                   SELECT value.verdict
                     FROM push_evaluator_quality_decisions value
                    WHERE value.comparison_id = comparison.id
                      AND value.project_id = comparison.project_id
                      AND value.decided_at <= '2026-09-01T00:00:00Z'
                    ORDER BY value.aggregate_revision DESC, value.id DESC
                    LIMIT 1
              ) decision ON TRUE
             WHERE comparison.project_id = '%s'
               AND comparison.created_at <= '2026-09-01T00:00:00Z'
             ORDER BY comparison.evaluator_code,
                      comparison.created_at DESC, comparison.id DESC
            """).formatted(performanceProject));

        assertThat(plan)
            .contains("ix_push_evaluator_quality_comparisons_latest")
            .contains("ix_push_evaluator_quality_decisions_latest");
        assertThat(scalar(("""
            SELECT count(*) FROM push_evaluator_quality_comparisons
             WHERE project_id = '%s'
            """).formatted(performanceProject))).isEqualTo(13_750);
    }

    private static DecisionContext requiredContext(UUID comparisonId) {
        DecisionContext context = repository.context(
            PROJECT, evaluator, comparisonId
        ).block();
        assertThat(context).isNotNull();
        return context;
    }

    private static DecideCommand command(
        UUID eventId,
        DecisionContext context,
        HumanVerdict verdict,
        DecisionSubtype subtype,
        String rationale,
        String actor,
        int keySeed,
        int requestSeed
    ) {
        return new DecideCommand(
            eventId, context, verdict, subtype, rationale, actor,
            hash(keySeed), hash(1000 + requestSeed), uuid(700 + keySeed),
            NOW.plusSeconds(keySeed)
        );
    }

    private static GoldenCommand golden(
        UUID eventId,
        EvaluatorVersionRef version,
        boolean pin,
        long expectedRevision,
        String rationale,
        String actor,
        int keySeed,
        int requestSeed
    ) {
        return new GoldenCommand(
            eventId, PROJECT, evaluator, version, pin, expectedRevision,
            actor, rationale, hash(2000 + keySeed), hash(3000 + requestSeed),
            uuid(800 + keySeed), NOW.plusSeconds(20 + keySeed)
        );
    }

    private static void assertHead(
        EvaluatorVersionRef approved,
        EvaluatorVersionRef golden,
        long revision,
        long sequence
    ) {
        BaselineHead head = repository.head(PROJECT, evaluator).block();
        assertThat(head).isNotNull();
        assertThat(head.approved()).isEqualTo(approved);
        assertThat(head.golden()).isEqualTo(golden);
        assertThat(head.aggregateRevision()).isEqualTo(revision);
        assertThat(head.monotonicSequence()).isEqualTo(sequence);
    }

    private static void assertReadyPilotBinding() throws SQLException {
        assertThat(scalar(("""
            SELECT count(*)
              FROM push_evaluator_quality_comparisons comparison
              JOIN push_evaluator_quality_comparison_slices production
                ON production.comparison_id = comparison.id
               AND production.project_id = comparison.project_id
               AND production.evaluator_code = comparison.evaluator_code
               AND production.source_type = 'PRODUCTION'
              JOIN push_quality_annotation_batches batch
                ON batch.project_id = production.project_id
               AND batch.evaluator_code = production.evaluator_code
               AND batch.published_dataset_id = production.dataset_id
               AND batch.published_revision_id = production.dataset_revision_id
               AND batch.source_type = 'PRODUCTION_MONITORING'
               AND batch.status = 'PUBLISHED'
               AND batch.policy_version_id = comparison.policy_version_id
              JOIN push_evaluator_quality_annotation_pilots pilot
                ON pilot.id = batch.pilot_snapshot_id
               AND pilot.project_id = batch.project_id
               AND pilot.evaluator_code = batch.evaluator_code
               AND pilot.policy_version_id = batch.policy_version_id
               AND pilot.status = 'READY'
               AND pilot.ready_snapshot IS NOT DISTINCT FROM batch.pilot_snapshot
               AND pilot.snapshot_hash = batch.pilot_hash
               AND pilot.sample_size_method = batch.sample_size_method
               AND pilot.ready_at = batch.sample_size_calculated_at
               AND pilot.target_size = batch.target_size
              JOIN push_evaluator_quality_annotation_pilot_slots slot
                ON slot.pilot_id = pilot.id
               AND slot.project_id = pilot.project_id
               AND slot.evaluator_code = pilot.evaluator_code
               AND slot.policy_version_id = pilot.policy_version_id
               AND slot.side = 'CANDIDATE'
               AND slot.status = 'COMPLETED'
               AND slot.dataset_id = pilot.dataset_id
               AND slot.dataset_revision_id = pilot.dataset_revision_id
               AND slot.profile_publication_id = pilot.profile_publication_id
               AND slot.evaluator_version_id = pilot.candidate_version_id
               AND slot.evaluator_version_number = pilot.candidate_version_number
               AND slot.artifact_digest = pilot.candidate_artifact_digest
              JOIN push_evaluator_profile_publications base_publication
                ON base_publication.id = slot.profile_publication_id
               AND base_publication.project_id = slot.project_id
              JOIN push_evaluator_profile_publications run_publication
                ON run_publication.id = slot.run_profile_publication_id
               AND run_publication.project_id = slot.project_id
               AND run_publication.profile_id = base_publication.profile_id
              JOIN push_evaluator_template_versions evaluator_version
                ON evaluator_version.id = slot.evaluator_version_id
               AND evaluator_version.evaluator_code = slot.evaluator_code
               AND evaluator_version.version_number
                   = slot.evaluator_version_number
               AND evaluator_version.content_digest = slot.artifact_digest
             CROSS JOIN LATERAL jsonb_array_elements(
                   run_publication.evaluator_bindings_json
             ) publication_binding
              JOIN push_quality_dataset_test_runs replay
                ON replay.id = slot.test_run_id
               AND replay.project_id = slot.project_id
               AND replay.dataset_id = slot.dataset_id
               AND replay.dataset_revision_id = slot.dataset_revision_id
               AND replay.profile_publication_id
                   = slot.run_profile_publication_id
               AND replay.status = 'COMPLETED'
               AND replay.run_plan #>> '{request,profilePublicationId}'
                   = slot.profile_publication_id::TEXT
               AND replay.run_plan ->> 'publicationId'
                   = slot.run_profile_publication_id::TEXT
              JOIN push_quality_dataset_test_run_bindings run_binding
                ON run_binding.run_id = replay.id
               AND run_binding.project_id = replay.project_id
               AND run_binding.dataset_id = replay.dataset_id
               AND run_binding.dataset_revision_id = replay.dataset_revision_id
               AND run_binding.evaluator_code = slot.evaluator_code
               AND run_binding.evaluator_version_id = slot.evaluator_version_id
               AND run_binding.evaluator_version_number
                   = slot.evaluator_version_number
               AND run_binding.artifact_digest
                   = publication_binding ->> 'definitionDigest'
             WHERE comparison.id = '%s'
               AND batch.id = '%s'
               AND pilot.id = '%s'
               AND replay.id = '%s'
               AND jsonb_array_length(
                       run_publication.evaluator_bindings_json
                   ) = 1
               AND publication_binding ->> 'evaluatorCode'
                   = slot.evaluator_code
               AND (publication_binding ->> 'evaluatorVersionId')::UUID
                   = slot.evaluator_version_id
               AND (publication_binding ->> 'evaluatorVersion')::INTEGER
                   = slot.evaluator_version_number
               AND EXISTS (
                   SELECT 1
                     FROM jsonb_array_elements(
                          base_publication.evaluator_bindings_json
                     ) base_binding
                    WHERE base_binding ->> 'evaluatorCode'
                        = slot.evaluator_code
               )
            """).formatted(
            INITIAL_COMPARISON, ANNOTATION_BATCH, ANNOTATION_PILOT,
            CALIBRATION_RUN
        ))).isOne();
    }

    private static String pilotSnapshot() {
        return ("""
            {
              "mode": "INITIAL_BASELINE",
              "policyVersionId": "%s",
              "datasetRevisionId": "%s",
              "profilePublicationId": "%s",
              "candidateRunId": "%s",
              "targetSize": 1
            }
            """).formatted(
            POLICY, CALIBRATION_REVISION, PUBLICATION, CALIBRATION_RUN
        ).trim();
    }

    private static void resolveCatalogReferences() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT version.evaluator_code, version.id,
                        version.version_number, version.content_digest,
                        version.created_by
                   FROM push_evaluator_template_versions version
                  WHERE version.evaluator_code = (
                      SELECT evaluator_code
                        FROM push_evaluator_template_versions
                       GROUP BY evaluator_code
                      HAVING count(*) >= 2
                       ORDER BY evaluator_code
                       LIMIT 1
                  )
                  ORDER BY version.version_number
                  LIMIT 2
                 """)) {
            assertThat(result.next()).isTrue();
            evaluator = result.getString("evaluator_code");
            versionOne = version(result);
            assertThat(result.next()).isTrue();
            versionTwo = version(result);
        }
        profile = new ProfileRef(PUBLICATION, PROFILE, 1);
    }

    private static EvaluatorVersionRef version(ResultSet result)
        throws SQLException {
        return new EvaluatorVersionRef(
            result.getObject("id", UUID.class),
            result.getInt("version_number"),
            result.getString("content_digest"),
            result.getString("created_by")
        );
    }

    private static void seedCoreEvidence() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('%s', 'Decision repository test', 'test-owner')
                """).formatted(PROJECT));
            statement.executeUpdate(("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '%s', '%s', 'quality-decision-profile', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}',
                    '{}', '%s', 'profile-owner'
                )
                """).formatted(PROFILE, PROJECT, hash(9050)));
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
                    '%s', 'profile-owner', '2026-08-30T11:00:00Z'
                )
                """).formatted(
                PUBLICATION, PROJECT, PROFILE, evaluator,
                versionOne.versionId(), versionOne.versionNumber(),
                runtimeDefinitionDigest(versionOne), hash(9051)
            ));
            statement.executeUpdate(("""
                INSERT INTO push_evaluator_profile_publications (
                    id, project_id, profile_id, profile_version,
                    publication_version, evaluator_bindings_json,
                    execution_plan_digest, published_by, published_at
                ) VALUES (
                    '%s', '%s', '%s', 2,
                    'push-evaluator-profile-v1-publication-v1',
                    '[{"evaluatorCode":"%s","evaluatorVersionId":"%s",
                       "evaluatorVersion":%d,"definitionDigest":"%s",
                       "executionConfiguration":{"mechanism":"DETERMINISTIC"}}]',
                    '%s', 'profile-owner', '2026-08-30T11:00:01Z'
                )
                """).formatted(
                VERSION_TWO_PUBLICATION, PROJECT, PROFILE, evaluator,
                versionTwo.versionId(), versionTwo.versionNumber(),
                runtimeDefinitionDigest(versionTwo), hash(9052)
            ));
            statement.executeUpdate(("""
                INSERT INTO push_evaluator_quality_policy_versions (
                    id, project_id, evaluator_code, version_number, status,
                    task_type, risk_mode, primary_metric, policy_json,
                    content_hash, author_id, created_at, published_at
                ) VALUES (
                    '%s', '%s', '%s', 1, 'PUBLISHED', 'BINARY', 'BALANCED',
                    'F1', '{}', '%s', 'policy-owner',
                    '2026-08-30T11:00:00Z', '2026-08-30T11:01:00Z'
                )
                """).formatted(POLICY, PROJECT, evaluator, hash(9000)));
            seedDataset(
                statement, GOLDEN_DATASET, GOLDEN_REVISION, uuid(10),
                "HELD_OUT", 9100
            );
            seedDataset(
                statement, PRODUCTION_DATASET, PRODUCTION_REVISION, uuid(11),
                "PRODUCTION_MONITORING", 9200
            );
            seedDataset(
                statement, CALIBRATION_DATASET, CALIBRATION_REVISION,
                CALIBRATION_ITEM, "CALIBRATION", 9250
            );
            statement.executeUpdate(("""
                INSERT INTO push_evaluator_quality_revision_contamination_events (
                    id, project_id, revision_id, event_sequence, target_status,
                    reason_code, rationale, actor_id, request_hash,
                    idempotency_key_hash, occurred_at
                ) VALUES (
                    '%s', '%s', '%s', 1, 'CLEAN', NULL,
                    'Held-out revision verified isolated from evaluator outputs.',
                    'qa-data-steward', '%s', '%s', '2026-08-30T11:02:00Z'
                )
                """).formatted(
                uuid(19), PROJECT, GOLDEN_REVISION, hash(9251), hash(9252)
            ));
            seedRun(
                statement, CALIBRATION_RUN, CALIBRATION_DATASET,
                CALIBRATION_REVISION, "CALIBRATION", versionOne, 9255
            );
            seedReadyAnnotationPilot(statement);
            statement.executeUpdate(("""
                INSERT INTO push_quality_annotation_batches (
                    id, project_id, evaluator_code, policy_version_id,
                    source_type, status, sampling_frame_snapshot,
                    sampling_frame_hash, selected_sample_manifest,
                    selected_sample_hash, sampling_design_digest,
                    target_size, selected_size, adjudicated_size,
                    remaining_labels, retention_policy_version,
                    raw_content_retention_until, retention_hold_active,
                    published_dataset_id, published_revision_id,
                    pilot_snapshot_id, pilot_snapshot, pilot_hash,
                    sample_size_method, sample_size_calculated_at,
                    aggregate_revision, created_by, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', 'PRODUCTION_MONITORING',
                    'PUBLISHED', '{}', '%s', '{}', '%s', '%s',
                    1, 1, 1, 0, 'production-content-retention-v1',
                    CURRENT_TIMESTAMP - INTERVAL '1 day', TRUE,
                    '%s', '%s', '%s', '%s'::jsonb, '%s',
                    'sample-size-v3', '2026-08-30T11:16:07Z',
                    7, 'annotation-owner',
                    CURRENT_TIMESTAMP - INTERVAL '2 days',
                    CURRENT_TIMESTAMP - INTERVAL '2 days'
                )
                """).formatted(
                ANNOTATION_BATCH, PROJECT, evaluator, POLICY, hash(9300),
                hash(9301), hash(9302), PRODUCTION_DATASET,
                PRODUCTION_REVISION, ANNOTATION_PILOT, pilotSnapshot(),
                hash(9269)
            ));

            seedRun(statement, RUN_V1_GOLDEN, GOLDEN_DATASET, GOLDEN_REVISION,
                "HELD_OUT", versionOne, 10000);
            seedRun(statement, RUN_V1_PRODUCTION, PRODUCTION_DATASET,
                PRODUCTION_REVISION, "PRODUCTION_MONITORING", versionOne, 10100);
            seedRun(statement, RUN_V2_GOLDEN, GOLDEN_DATASET, GOLDEN_REVISION,
                "HELD_OUT", versionTwo, 10200);
            seedRun(statement, RUN_V2_PRODUCTION, PRODUCTION_DATASET,
                PRODUCTION_REVISION, "PRODUCTION_MONITORING", versionTwo, 10300);

            seedObservation(statement, OBS_V1_GOLDEN, RUN_V1_GOLDEN,
                GOLDEN_DATASET, GOLDEN_REVISION, "GOLDEN", versionOne, 11000);
            seedObservation(statement, OBS_V1_PRODUCTION, RUN_V1_PRODUCTION,
                PRODUCTION_DATASET, PRODUCTION_REVISION, "PRODUCTION",
                versionOne, 11100);
            seedObservation(statement, OBS_V2_GOLDEN, RUN_V2_GOLDEN,
                GOLDEN_DATASET, GOLDEN_REVISION, "GOLDEN", versionTwo, 11200);
            seedObservation(statement, OBS_V2_PRODUCTION, RUN_V2_PRODUCTION,
                PRODUCTION_DATASET, PRODUCTION_REVISION, "PRODUCTION",
                versionTwo, 11300);
        }
    }

    private static void seedDataset(
        Statement statement,
        UUID dataset,
        UUID revision,
        UUID item,
        String purpose,
        int seed
    ) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_quality_datasets (
                id, project_id, name, description, purpose, status, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', 'Dataset %s', '', '%s', 'ACTIVE', 1,
                'dataset-owner', '2026-08-30T11:00:00Z',
                'dataset-owner', '2026-08-30T11:00:00Z'
            )
            """).formatted(dataset, PROJECT, dataset, purpose));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_items (
                id, project_id, dataset_id, item_name, push_title, push_body,
                locale, platform, campaign_type, overall_verdict,
                evaluator_expectations, label_status, lifecycle, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', '%s', 'Item', 'Title', 'Body', 'ru', 'PUSH',
                'PROMO', 'PASS', '{}', 'ADJUDICATED', 'ACTIVE', 1,
                'dataset-owner', '2026-08-30T11:00:00Z',
                'dataset-owner', '2026-08-30T11:00:00Z'
            )
            """).formatted(item, PROJECT, dataset));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_revisions (
                id, project_id, dataset_id, revision_number, dataset_revision,
                purpose, item_count, content_sha256, created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', 1, 1, '%s', 1, '%s',
                'dataset-owner', '2026-08-30T11:00:00Z'
            )
            """).formatted(revision, PROJECT, dataset, purpose, hash(seed)));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_revision_items (
                revision_id, item_id, ordinal, item_revision, item_name,
                input_snapshot, oracle_snapshot, label_status,
                project_id, dataset_id
            ) VALUES (
                '%s', '%s', 1, 1, 'Item',
                '{"title":"Title","description":"Body"}',
                '{"label":"PASS"}', 'ADJUDICATED', '%s', '%s'
            )
            """).formatted(revision, item, PROJECT, dataset));
    }

    private static void seedReadyAnnotationPilot(Statement statement)
        throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_annotation_pilots (
                id, project_id, evaluator_code, mode, policy_version_id,
                policy_content_hash, dataset_id, dataset_revision_id,
                dataset_content_hash, item_lineage_digest,
                profile_publication_id, candidate_version_id,
                candidate_version_number, candidate_artifact_digest,
                design_effect, expected_usable_fraction,
                simulation_replications, deterministic_seed, status,
                request_fingerprint, idempotency_key_hash,
                aggregate_revision, created_by, correlation_id,
                created_at, updated_at
            )
            SELECT '%s', '%s', '%s', 'INITIAL_BASELINE', '%s', '%s',
                   '%s', '%s', '%s',
                   encode(digest(string_agg(
                       item.item_id::TEXT || ':' || item.ordinal::TEXT || ':'
                       || item.label_status || ':' || encode(digest(
                           item.oracle_snapshot::TEXT, 'sha256'
                       ), 'hex'), '|' ORDER BY item.ordinal, item.item_id
                   ), 'sha256'), 'hex'),
                   '%s', '%s', %d, '%s', 1, 0.9, 1000, 75301,
                   'REQUESTED', '%s', '%s', 1, 'annotation-owner', '%s',
                   '2026-08-30T11:16:00Z', '2026-08-30T11:16:00Z'
              FROM push_quality_dataset_revision_items item
             WHERE item.revision_id = '%s'
             GROUP BY item.revision_id
            """).formatted(
            ANNOTATION_PILOT, PROJECT, evaluator, POLICY, hash(9000),
            CALIBRATION_DATASET, CALIBRATION_REVISION, hash(9250),
            PUBLICATION, versionOne.versionId(), versionOne.versionNumber(),
            versionOne.artifactDigest(), hash(9260), hash(9261), uuid(9262),
            CALIBRATION_REVISION
        ));
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_annotation_pilot_slots (
                id, pilot_id, project_id, evaluator_code,
                policy_version_id, side, dataset_id, dataset_revision_id,
                profile_publication_id, evaluator_version_id,
                evaluator_version_number, artifact_digest,
                request_fingerprint, idempotency_key_hash, status,
                fencing_token, aggregate_revision, attempt,
                created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', 'CANDIDATE', '%s', '%s',
                '%s', '%s', %d, '%s', '%s', '%s', 'RESERVED', 0, 1, 1,
                '2026-08-30T11:16:00Z', '2026-08-30T11:16:00Z'
            )
            """).formatted(
            ANNOTATION_PILOT_SLOT, ANNOTATION_PILOT, PROJECT, evaluator,
            POLICY, CALIBRATION_DATASET, CALIBRATION_REVISION, PUBLICATION,
            versionOne.versionId(), versionOne.versionNumber(),
            versionOne.artifactDigest(), hash(9263), hash(9264)
        ));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilots
               SET status = 'RUN_SLOTS_RESERVED', aggregate_revision = 2,
                   updated_at = '2026-08-30T11:16:01Z'
             WHERE id = '%s'
            """).formatted(ANNOTATION_PILOT));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilot_slots
               SET status = 'QUEUED', test_run_id = '%s',
                   run_profile_publication_id = '%s', aggregate_revision = 2,
                   updated_at = '2026-08-30T11:16:02Z'
             WHERE id = '%s'
            """).formatted(
            CALIBRATION_RUN, PUBLICATION, ANNOTATION_PILOT_SLOT
        ));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilots
               SET status = 'RUNNING', aggregate_revision = 3,
                   updated_at = '2026-08-30T11:16:03Z'
             WHERE id = '%s'
            """).formatted(ANNOTATION_PILOT));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilot_slots
               SET status = 'RUNNING', aggregate_revision = 3,
                   updated_at = '2026-08-30T11:16:04Z'
             WHERE id = '%s'
            """).formatted(ANNOTATION_PILOT_SLOT));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilot_slots
               SET status = 'COMPLETED', aggregate_revision = 4,
                   updated_at = '2026-08-30T11:16:05Z'
             WHERE id = '%s'
            """).formatted(ANNOTATION_PILOT_SLOT));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilots
               SET status = 'AGGREGATING', aggregate_revision = 4,
                   updated_at = '2026-08-30T11:16:06Z'
             WHERE id = '%s'
            """).formatted(ANNOTATION_PILOT));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilots
               SET status = 'READY', ready_snapshot = '%s'::jsonb,
                   snapshot_hash = '%s', sample_size_method = 'sample-size-v3',
                   target_size = 1, observed_size = 1, remaining_size = 0,
                   aggregate_revision = 5,
                   updated_at = '2026-08-30T11:16:07Z',
                   ready_at = '2026-08-30T11:16:07Z'
             WHERE id = '%s'
            """).formatted(pilotSnapshot(), hash(9269), ANNOTATION_PILOT));
    }

    private static void seedRun(
        Statement statement,
        UUID run,
        UUID dataset,
        UUID revision,
        String purpose,
        EvaluatorVersionRef version,
        int seed
    ) throws SQLException {
        UUID runPublication = version.versionId().equals(versionOne.versionId())
            ? PUBLICATION : VERSION_TWO_PUBLICATION;
        long runProfileVersion = version.versionId().equals(versionOne.versionId())
            ? profile.version() : 2;
        String runtimeDigest = runtimeDefinitionDigest(version);
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_test_runs (
                id, project_id, dataset_id, dataset_revision_id,
                profile_publication_id, profile_id, profile_version,
                execution_plan_digest, run_plan, purpose, status, revision,
                attempt, item_count, completed_item_count, failed_item_count,
                request_fingerprint, idempotency_key_hash, metrics,
                created_by, created_at, started_at, updated_at, completed_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', %d, '%s',
                '{"request":{"profilePublicationId":"%s"},'
                    '"publicationId":"%s"}',
                '%s', 'COMPLETED', 1, 1, 1, 1, 0, '%s', '%s', '{}',
                'comparison-worker', '2026-08-30T11:15:00Z',
                '2026-08-30T11:15:01Z', '2026-08-30T11:15:02Z',
                '2026-08-30T11:15:02Z'
            )
            """).formatted(
            run, PROJECT, dataset, revision, runPublication,
            profile.profileId(), runProfileVersion, hash(seed),
            profile.publicationId(), runPublication, purpose,
            hash(seed + 1), hash(seed + 2)
        ));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_test_run_bindings (
                run_id, project_id, dataset_id, dataset_revision_id,
                evaluator_code, evaluator_version_id,
                evaluator_version_number, artifact_digest,
                output_schema_digest, binding_fingerprint, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', %d, '%s', '%s', '%s',
                '2026-08-30T11:15:00Z'
            )
            """).formatted(
            run, PROJECT, dataset, revision, evaluator, version.versionId(),
            version.versionNumber(), runtimeDigest, hash(seed + 3),
            hash(seed + 4)
        ));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_test_run_items (
                run_id, revision_item_id, ordinal, item_snapshot, status,
                prediction, quality, completed_at, project_id, dataset_id,
                dataset_revision_id
            )
            SELECT '%s', item.item_id, item.ordinal, item.input_snapshot,
                   'COMPLETED', '{"%s":{"decision":"PASS"}}', '{}',
                   '2026-08-30T11:15:02Z', '%s', '%s', '%s'
              FROM push_quality_dataset_revision_items item
             WHERE item.revision_id = '%s'
               AND item.project_id = '%s'
               AND item.dataset_id = '%s'
            """).formatted(
            run, evaluator, PROJECT, dataset, revision, revision, PROJECT,
            dataset
        ));
    }

    private static void seedObservation(
        Statement statement,
        UUID observation,
        UUID run,
        UUID dataset,
        UUID revision,
        String source,
        EvaluatorVersionRef version,
        int seed
    ) throws SQLException {
        String annotation = "PRODUCTION".equals(source)
            ? "'" + ANNOTATION_BATCH + "'" : "NULL";
        int populationSeed = "GOLDEN".equals(source) ? 12000 : 12001;
        int manifestSeed = "GOLDEN".equals(source) ? 12010 : 12011;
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
                1, 1, 1, 0, 0, 0, 'projector-v1', 'calculator-v1',
                'statistics-v1', 'rng-v1', '2026-08-30T11:20:00Z'
            )
            """).formatted(
            observation, PROJECT, evaluator, version.versionId(),
            version.versionNumber(), version.artifactDigest(), source,
            dataset, revision, run, annotation, hash(manifestSeed),
            hash(populationSeed), hash(seed), hash(seed + 1), hash(seed + 2)
        ));
    }

    private static void seedComparison(
        UUID comparison,
        boolean initial,
        String recommendation,
        long baselineHeadRevision,
        int seed
    ) throws SQLException {
        EvaluatorVersionRef candidate = initial ? versionOne : versionTwo;
        String baselineId = initial ? "NULL" : "'" + versionOne.versionId() + "'";
        String baselineNumber = initial
            ? "NULL" : Integer.toString(versionOne.versionNumber());
        String baselineDigest = initial
            ? "NULL" : "'" + versionOne.artifactDigest() + "'";
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(("""
                INSERT INTO push_evaluator_quality_comparisons (
                    id, project_id, evaluator_code, purpose, comparison_type,
                    baseline_version_id, baseline_version_number,
                    baseline_artifact_digest, candidate_version_id,
                    candidate_version_number, candidate_artifact_digest,
                    candidate_author_id, policy_version_id, status,
                    request_fingerprint, idempotency_key_hash,
                    baseline_head_revision_at_creation, aggregate_revision,
                    created_by, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 'APPROVAL', '%s', %s, %s, %s,
                    '%s', %d, '%s', '%s', '%s', 'RUN_SLOTS_RESERVED', '%s', '%s',
                    %d, 1, 'comparison-owner', '2026-08-30T11:30:00Z',
                    '2026-08-30T11:30:00Z'
                )
                """).formatted(
                comparison, PROJECT, evaluator,
                initial ? "INITIAL_BASELINE" : "PAIR", baselineId,
                baselineNumber, baselineDigest, candidate.versionId(),
                candidate.versionNumber(), candidate.artifactDigest(),
                candidate.authorId(), POLICY, hash(seed), hash(seed + 1),
                baselineHeadRevision
            ));
            seedComparisonEvidenceRef(
                statement, comparison, "GOLDEN", GOLDEN_DATASET,
                GOLDEN_REVISION, hash(12000), hash(12010), null
            );
            seedComparisonEvidenceRef(
                statement, comparison, "PRODUCTION", PRODUCTION_DATASET,
                PRODUCTION_REVISION, hash(12001), hash(12011), hash(12020)
            );

            UUID baselineGoldenRun = uuid(30000 + seed);
            UUID baselineProductionRun = uuid(30001 + seed);
            UUID candidateGoldenRun = uuid(30002 + seed);
            UUID candidateProductionRun = uuid(30003 + seed);
            UUID baselineGoldenObservation = uuid(40000 + seed);
            UUID baselineProductionObservation = uuid(40001 + seed);
            UUID candidateGoldenObservation = uuid(40002 + seed);
            UUID candidateProductionObservation = uuid(40003 + seed);
            int runSeed = 50000 + seed * 10;

            if (!initial) {
                seedRun(statement, baselineGoldenRun, GOLDEN_DATASET,
                    GOLDEN_REVISION, "HELD_OUT", versionOne, runSeed);
                seedRun(statement, baselineProductionRun, PRODUCTION_DATASET,
                    PRODUCTION_REVISION, "PRODUCTION_MONITORING", versionOne,
                    runSeed + 10);
                seedObservation(statement, baselineGoldenObservation,
                    baselineGoldenRun, GOLDEN_DATASET, GOLDEN_REVISION,
                    "GOLDEN", versionOne, runSeed + 20);
                seedObservation(statement, baselineProductionObservation,
                    baselineProductionRun, PRODUCTION_DATASET,
                    PRODUCTION_REVISION, "PRODUCTION", versionOne,
                    runSeed + 30);
            }
            seedRun(statement, candidateGoldenRun, GOLDEN_DATASET,
                GOLDEN_REVISION, "HELD_OUT", candidate, runSeed + 40);
            seedRun(statement, candidateProductionRun, PRODUCTION_DATASET,
                PRODUCTION_REVISION, "PRODUCTION_MONITORING", candidate,
                runSeed + 50);
            seedObservation(statement, candidateGoldenObservation,
                candidateGoldenRun, GOLDEN_DATASET, GOLDEN_REVISION,
                "GOLDEN", candidate, runSeed + 60);
            seedObservation(statement, candidateProductionObservation,
                candidateProductionRun, PRODUCTION_DATASET,
                PRODUCTION_REVISION, "PRODUCTION", candidate, runSeed + 70);

            if (!initial) {
                seedSlot(statement, comparison, "GOLDEN", "BASELINE",
                    GOLDEN_DATASET, GOLDEN_REVISION, versionOne,
                    baselineGoldenRun, seed + 10);
                seedSlot(statement, comparison, "PRODUCTION", "BASELINE",
                    PRODUCTION_DATASET, PRODUCTION_REVISION, versionOne,
                    baselineProductionRun, seed + 20);
            }
            seedSlot(statement, comparison, "GOLDEN", "CANDIDATE",
                GOLDEN_DATASET, GOLDEN_REVISION, candidate,
                candidateGoldenRun, seed + 30);
            seedSlot(statement, comparison, "PRODUCTION", "CANDIDATE",
                PRODUCTION_DATASET, PRODUCTION_REVISION, candidate,
                candidateProductionRun, seed + 40);

            seedSlice(statement, comparison, "GOLDEN", GOLDEN_DATASET,
                GOLDEN_REVISION, initial, baselineGoldenObservation,
                candidateGoldenObservation, baselineGoldenRun,
                candidateGoldenRun,
                seed + 50);
            seedSlice(statement, comparison, "PRODUCTION", PRODUCTION_DATASET,
                PRODUCTION_REVISION, initial, baselineProductionObservation,
                candidateProductionObservation, baselineProductionRun,
                candidateProductionRun,
                seed + 60);

            for (String status : new String[]{
                "EVIDENCE_RUNS_QUEUED", "EVIDENCE_RUNNING",
                "OBSERVATIONS_PROJECTING", "CALCULATING"
            }) {
                statement.executeUpdate(("""
                    UPDATE push_evaluator_quality_comparisons
                       SET status = '%s',
                           aggregate_revision = aggregate_revision + 1,
                           updated_at = '2026-08-30T11:30:40Z'
                     WHERE id = '%s'
                    """).formatted(status, comparison));
            }

            statement.executeUpdate(("""
                UPDATE push_evaluator_quality_comparisons
                   SET status = 'READY', content_hash = '%s',
                       metric_snapshot_hash = '%s', recommendation = '%s',
                       recommendation_reasons = '[]',
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = '2026-08-30T11:31:00Z',
                       ready_at = '2026-08-30T11:31:00Z'
                 WHERE id = '%s'
                """).formatted(
                hash(seed + 70), hash(seed + 71), recommendation, comparison
            ));
        }
    }

    private static void seedSlot(
        Statement statement,
        UUID comparison,
        String source,
        String side,
        UUID dataset,
        UUID revision,
        EvaluatorVersionRef version,
        UUID run,
        int seed
    ) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_comparison_run_slots (
                id, comparison_id, project_id, evaluator_code, source_type,
                side, dataset_id, dataset_revision_id, profile_publication_id,
                evaluator_version_id,
                evaluator_version_number, artifact_digest,
                request_fingerprint, idempotency_key_hash, status,
                fencing_token, aggregate_revision, attempt,
                created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', '%s', '%s', '%s', '%s', %d,
                '%s', '%s', '%s', 'RESERVED', 0, 1, 1,
                '2026-08-30T11:30:10Z', '2026-08-30T11:30:10Z'
            )
            """).formatted(
            uuid(10000 + seed), comparison, PROJECT, evaluator, source, side,
            dataset, revision, PUBLICATION, version.versionId(),
            version.versionNumber(),
            version.artifactDigest(), hash(13000 + seed),
            hash(14000 + seed)
        ));
        UUID slot = uuid(10000 + seed);
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_comparison_run_slots
               SET status = 'QUEUED', test_run_id = '%s', fencing_token = 1,
                   aggregate_revision = 2,
                   updated_at = '2026-08-30T11:30:20Z'
             WHERE id = '%s'
            """).formatted(run, slot));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_comparison_run_slots
               SET status = 'RUNNING', aggregate_revision = 3,
                   updated_at = '2026-08-30T11:30:21Z'
             WHERE id = '%s'
            """).formatted(slot));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_comparison_run_slots
               SET status = 'COMPLETED', aggregate_revision = 4,
                   updated_at = '2026-08-30T11:30:22Z'
             WHERE id = '%s'
            """).formatted(slot));
    }

    private static void seedComparisonEvidenceRef(
        Statement statement,
        UUID comparison,
        String source,
        UUID dataset,
        UUID revision,
        String population,
        String manifest,
        String sampling
    ) throws SQLException {
        String samplingSql = sampling == null ? "NULL" : "'" + sampling + "'";
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_comparison_evidence_refs (
                comparison_id, project_id, evaluator_code, source_type,
                dataset_id, dataset_revision_id, oracle_authority_model,
                population_fingerprint,
                manifest_digest, sampling_design_digest, label_status,
                labeled_count, target_count, remaining_count,
                effective_sample_size, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', 'UNKNOWN', '%s', '%s', %s,
                'READY', 1, 1, 0, 1, '2026-08-30T11:30:00Z'
            )
            """).formatted(
            comparison, PROJECT, evaluator, source, dataset, revision,
            population, manifest, samplingSql
        ));
    }

    private static void seedSlice(
        Statement statement,
        UUID comparison,
        String source,
        UUID dataset,
        UUID revision,
        boolean initial,
        UUID baselineObservation,
        UUID candidateObservation,
        UUID baselineRun,
        UUID candidateRun,
        int seed
    ) throws SQLException {
        String baselineObservationSql = initial
            ? "NULL" : "'" + baselineObservation + "'";
        String baselineRunSql = initial ? "NULL" : "'" + baselineRun + "'";
        String sampling = "PRODUCTION".equals(source)
            ? "'" + hash(12020) + "'" : "NULL";
        int populationSeed = "GOLDEN".equals(source) ? 12000 : 12001;
        int manifestSeed = "GOLDEN".equals(source) ? 12010 : 12011;
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_comparison_slices (
                id, comparison_id, project_id, evaluator_code, source_type,
                dataset_id, dataset_revision_id, baseline_observation_id,
                candidate_observation_id, baseline_test_run_id,
                candidate_test_run_id, population_fingerprint,
                manifest_digest, sampling_design_digest,
                slice_definition_digest, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', '%s', %s, '%s', %s,
                '%s', '%s', '%s', %s, '%s', '2026-08-30T11:30:30Z'
            )
            """).formatted(
            uuid(20000 + seed), comparison, PROJECT, evaluator, source,
            dataset, revision, baselineObservationSql, candidateObservation,
            baselineRunSql, candidateRun, hash(populationSeed),
            hash(manifestSeed), sampling, hash(15000 + seed)
        ));
    }

    private static String explain(String query) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            // Verify that the production query has a usable ordered index
            // path even when a small single-tenant fixture would make a
            // sequential scan marginally cheaper to the optimizer.
            statement.execute("SET enable_seqscan = off");
            statement.execute("SET enable_bitmapscan = off");
            try (ResultSet result = statement.executeQuery(
                "EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) " + query
            )) {
            StringBuilder plan = new StringBuilder();
            while (result.next()) {
                plan.append(result.getString(1)).append('\n');
            }
            return plan.toString();
            }
        }
    }

    private static long scalar(String query) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(query)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static long count(String table) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                 "SELECT count(*) FROM " + table
             )) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static List<Long> baselineSequences() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT monotonic_sequence
                   FROM push_evaluator_quality_baseline_events
                  ORDER BY monotonic_sequence
                 """)) {
            List<Long> values = new ArrayList<>();
            while (result.next()) values.add(result.getLong(1));
            return values;
        }
    }

    private static List<String> decisionVerdicts() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT verdict
                   FROM push_evaluator_quality_decisions
                  ORDER BY decided_at, id
                 """)) {
            List<String> values = new ArrayList<>();
            while (result.next()) values.add(result.getString(1));
            return values;
        }
    }

    private static String rootMessage(Throwable failure) {
        assertThat(failure).isNotNull();
        Throwable current = failure;
        while (current.getCause() != null) current = current.getCause();
        return current.getMessage();
    }

    private static String hash(int seed) {
        return String.format("%064x", seed);
    }

    private static String runtimeDefinitionDigest(EvaluatorVersionRef version) {
        return version.versionId().equals(versionOne.versionId())
            ? hash(9053) : hash(9054);
    }

    private static UUID uuid(int suffix) {
        return UUID.fromString(String.format(
            "73900000-0000-0000-0000-%012d", suffix
        ));
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }
}
