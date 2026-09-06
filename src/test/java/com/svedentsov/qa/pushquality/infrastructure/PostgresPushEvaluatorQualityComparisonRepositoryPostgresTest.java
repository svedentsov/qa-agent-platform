package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.CreateComparison;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.CostEstimateStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ManualRunIdentity;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ManualRunKind;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.PolicyResolution;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.PreflightRequest;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ResolvedEvidence;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ResolvedPreflight;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityOrchestrationPort.RunSlot;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityLifecyclePort.CommandType;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityLifecyclePort.LifecycleCommand;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.BaselineMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonPurpose;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceRevisionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.OracleAuthorityModel;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TaskType;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushEvaluatorQualityComparisonRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushEvaluatorQualityOrchestrationRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushEvaluatorQualityLifecycleRepository;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Flux;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PostgresPushEvaluatorQualityComparisonRepositoryPostgresTest {

    private static final UUID PROJECT = UUID.fromString(
        "73800000-0000-0000-0000-000000000001"
    );
    private static final UUID POLICY = UUID.fromString(
        "73800000-0000-0000-0000-000000000002"
    );
    private static final UUID GOLDEN_DATASET = UUID.fromString(
        "73800000-0000-0000-0000-000000000003"
    );
    private static final UUID PRODUCTION_DATASET = UUID.fromString(
        "73800000-0000-0000-0000-000000000004"
    );
    private static final UUID GOLDEN_REVISION = UUID.fromString(
        "73800000-0000-0000-0000-000000000005"
    );
    private static final UUID PRODUCTION_REVISION = UUID.fromString(
        "73800000-0000-0000-0000-000000000006"
    );
    private static final UUID PROFILE = UUID.fromString(
        "73800000-0000-0000-0000-000000000010"
    );
    private static final UUID PROFILE_PUBLICATION = UUID.fromString(
        "73800000-0000-0000-0000-000000000011"
    );
    private static final UUID MANUAL_OPERATIONAL_RUN = UUID.fromString(
        "73800000-0000-0000-0000-000000000013"
    );
    private static final UUID MANUAL_DATASET_RUN = UUID.fromString(
        "73800000-0000-0000-0000-000000000014"
    );
    private static final Instant NOW = Instant.parse("2026-08-30T09:00:00Z");
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    ).withDatabaseName("qa_evaluator_quality_comparison")
        .withUsername("qa").withPassword("qa");

    private static PostgresPushEvaluatorQualityComparisonRepository repository;
    private static PostgresPushEvaluatorQualityOrchestrationRepository orchestration;
    private static PostgresPushEvaluatorQualityLifecycleRepository lifecycle;
    private static ObjectMapper mapper;
    private static String evaluator;
    private static EvaluatorVersionRef baseline;
    private static EvaluatorVersionRef candidate;

    @BeforeAll
    static void prepare() throws SQLException {
        POSTGRES.start();
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
            .locations("classpath:db/migration").load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        resolveVersionsAndSeedEvidence();
        ConnectionFactory factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName()
        );
        mapper = new ObjectMapper().findAndRegisterModules();
        repository = new PostgresPushEvaluatorQualityComparisonRepository(
            DatabaseClient.create(factory), new R2dbcTransactionManager(factory), mapper
        );
        orchestration = new PostgresPushEvaluatorQualityOrchestrationRepository(
            DatabaseClient.create(factory), new R2dbcTransactionManager(factory)
        );
        lifecycle = new PostgresPushEvaluatorQualityLifecycleRepository(
            DatabaseClient.create(factory), mapper,
            new R2dbcTransactionManager(factory)
        );
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    @Order(0)
    void resolvesTypedManualRunAndUsesFrozenStratifiedPsuEss() {
        assertThat(repository.findBaseline(
            PROJECT, evaluator, BaselineMode.MANUAL_RUN,
            new ManualRunIdentity(
                ManualRunKind.OPERATIONAL_RUN, MANUAL_OPERATIONAL_RUN
            )
        ).block()).isEqualTo(baseline);
        assertThat(repository.findBaseline(
            PROJECT, evaluator, BaselineMode.MANUAL_RUN,
            new ManualRunIdentity(
                ManualRunKind.DATASET_TEST_RUN, MANUAL_DATASET_RUN
            )
        ).block()).isEqualTo(baseline);

        var production = repository.findEvidence(
            PROJECT, PRODUCTION_REVISION
        ).block();
        assertThat(production).isNotNull();
        assertThat(production.effectiveSampleSize())
            .as("one PSU in stratum A plus two equally weighted PSUs in B")
            .isCloseTo(3.0, org.assertj.core.data.Offset.offset(1e-12));
        assertThat(production.effectiveSampleSize())
            .as("must not expose the item-weight Kish ESS")
            .isNotEqualTo(3.6);
        assertThat(production.contaminationStatus()).isEqualTo("UNKNOWN");
        assertThat(production.pilotSnapshotId()).isNull();
        assertThat(production.pilotStatus()).isNull();
        assertThat(production.pilotSnapshotHash()).isNull();
        assertThat(production.oracleAuthorityModel())
            .isEqualTo(OracleAuthorityModel.HUMAN_INDEPENDENT);

        var deterministic = repository.findRateCard(
            PROJECT, PROFILE_PUBLICATION, evaluator,
            candidate.versionId(), NOW
        ).block();
        assertThat(deterministic).isNotNull();
        assertThat(deterministic.modelCallRequired()).isFalse();
        assertThat(deterministic.inputTokenRate()).isZero();
    }

    @Test
    @Order(1)
    void persistsPreflightAndAtomicallyReservesExactlyFourPairSlots()
        throws SQLException {
        assertThat(repository.findVersion(evaluator, candidate.versionId()).block())
            .isEqualTo(candidate);
        assertThat(repository.findPolicy(PROJECT, evaluator, POLICY).block())
            .extracting(PolicyResolution::published).isEqualTo(true);
        assertThat(repository.findProfilePublication(PROJECT).block())
            .isEqualTo(PROFILE_PUBLICATION);
        assertThat(repository.findEvidence(PROJECT, GOLDEN_REVISION).block())
            .satisfies(value -> {
                assertThat(value.purpose()).isEqualTo("HELD_OUT");
                assertThat(value.contaminationStatus()).isEqualTo("CLEAN");
                assertThat(value.oracleAuthorityModel())
                    .isEqualTo(OracleAuthorityModel.UNKNOWN);
            });
        assertThat(repository.isGoldenEvidenceCompatible(
            PROJECT, GOLDEN_REVISION, evaluator, candidate.versionId()
        ).block())
            .as("legacy common HELD_OUT evidence must fail closed")
            .isFalse();
        assertThat(repository.findEvidence(PROJECT, PRODUCTION_REVISION).block())
            .extracting(value -> value.annotationBatchStatus()).isEqualTo("PUBLISHED");

        ResolvedPreflight preflight = pairPreflight();
        ResolvedPreflight stored = repository.savePreflight(preflight).block();
        assertThat(stored).isEqualTo(preflight);
        assertThat(repository.findPreflight(
            PROJECT, evaluator, preflight.preflightId(), "comparison-owner", NOW
        ).block()).isEqualTo(preflight);

        CreateComparison command = new CreateComparison(
            UUID.fromString("73800000-0000-0000-0000-000000000021"),
            preflight, "a".repeat(64), "b".repeat(64),
            UUID.fromString("73800000-0000-0000-0000-000000000022"), NOW
        );
        var created = repository.create(command).block();
        var replay = repository.create(new CreateComparison(
            UUID.randomUUID(), preflight, "a".repeat(64), "b".repeat(64),
            UUID.randomUUID(), NOW.plusSeconds(1)
        )).block();
        var mismatch = repository.create(new CreateComparison(
            UUID.randomUUID(), preflight, "a".repeat(64), "c".repeat(64),
            UUID.randomUUID(), NOW.plusSeconds(2)
        )).block();

        assertThat(created).isNotNull();
        assertThat(created.status()).isEqualTo(ComparisonStatus.RUN_SLOTS_RESERVED);
        assertThat(replay).isNotNull();
        assertThat(replay.id()).isEqualTo(created.id());
        assertThat(mismatch).isNull();
        assertThat(count("push_evaluator_quality_comparisons")).isOne();
        assertThat(count("push_evaluator_quality_comparison_run_slots")).isEqualTo(4);
        assertThat(distinctSlots()).containsExactlyInAnyOrder(
            "GOLDEN:BASELINE", "GOLDEN:CANDIDATE",
            "PRODUCTION:BASELINE", "PRODUCTION:CANDIDATE"
        );
        assertThat(distinctEvidenceAuthorities()).containsExactlyInAnyOrder(
            "GOLDEN:HUMAN_INDEPENDENT",
            "PRODUCTION:HUMAN_INDEPENDENT"
        );
        assertThat(count("push_evaluator_quality_command_receipts")).isOne();

        // Claim/bind three sides normally, while the first simulates a worker
        // crash after durable reservation but before run-id persistence.
        RunSlot abandoned = orchestration.claimNextReserved(
            "worker-a", NOW, NOW.plusSeconds(60)
        ).block();
        assertThat(abandoned).isNotNull();
        java.util.ArrayList<RunSlot> claimed = new java.util.ArrayList<>();
        for (int index = 0; index < 3; index++) {
            RunSlot slot = orchestration.claimNextReserved(
                "worker-a", NOW, NOW.plusSeconds(60)
            ).block();
            assertThat(slot).isNotNull();
            claimed.add(slot);
        }
        assertThat(orchestration.claimNextReserved(
            "worker-a", NOW, NOW.plusSeconds(60)
        ).block()).isNull();

        int runSeed = 100;
        for (RunSlot slot : claimed) {
            UUID runId = UUID.nameUUIDFromBytes(
                ("comparison-run:" + slot.id()).getBytes(
                    java.nio.charset.StandardCharsets.UTF_8
                )
            );
            seedCompletedRun(slot, runId, runSeed++);
            assertThat(orchestration.bindRun(
                slot.id(), slot.fencingToken(), "worker-a", runId,
                NOW.plusSeconds(10)
            ).block()).isNotNull();
        }

        RunSlot reclaimed = orchestration.claimNextReserved(
            "worker-b", NOW.plusSeconds(61), NOW.plusSeconds(121)
        ).block();
        assertThat(reclaimed).isNotNull();
        assertThat(reclaimed.id()).isEqualTo(abandoned.id());
        assertThat(reclaimed.fencingToken())
            .isEqualTo(abandoned.fencingToken() + 1);
        UUID recoveredRun = UUID.nameUUIDFromBytes(
            ("comparison-run:" + reclaimed.id()).getBytes(
                java.nio.charset.StandardCharsets.UTF_8
            )
        );
        seedCompletedRun(reclaimed, recoveredRun, runSeed);
        assertThat(orchestration.bindRun(
            reclaimed.id(), reclaimed.fencingToken(), "worker-b", recoveredRun,
            NOW.plusSeconds(62)
        ).block()).isNotNull();

        orchestration.reconcileComparison(created.id(), NOW.plusSeconds(63)).block();
        assertThat(comparisonStatus(created.id()))
            .isEqualTo("EVIDENCE_RUNS_QUEUED");
        for (int transition = 0; transition < 8; transition++) {
            RunSlot refreshed = orchestration.refreshNextActiveSlot(
                NOW.plusSeconds(64 + transition)
            ).block();
            assertThat(refreshed).isNotNull();
            orchestration.reconcileComparison(
                created.id(), NOW.plusSeconds(64 + transition)
            ).block();
        }
        assertThat(orchestration.refreshNextActiveSlot(
            NOW.plusSeconds(80)
        ).block()).isNull();
        assertThat(comparisonStatus(created.id()))
            .isEqualTo("OBSERVATIONS_PROJECTING");
        assertThat(count("push_quality_dataset_test_runs")).isEqualTo(5);
    }

    @Test
    @Order(2)
    void retryReusesHealthySlotsAndCancelIsAuditedAndIdempotent()
        throws SQLException {
        UUID retryComparison = UUID.fromString(
            "73800000-0000-0000-0000-000000000031"
        );
        var retryCreated = repository.create(new CreateComparison(
            retryComparison, pairPreflight(), "d".repeat(64), "e".repeat(64),
            UUID.randomUUID(), NOW.plusSeconds(100)
        )).block();
        assertThat(retryCreated).isNotNull();

        RunSlot failed = orchestration.claimNextReserved(
            "worker-retry", NOW.plusSeconds(101), NOW.plusSeconds(161)
        ).block();
        assertThat(failed).isNotNull();
        orchestration.failLaunch(
            failed.id(), failed.fencingToken(), "worker-retry",
            "INTENTIONAL_SLOT_FAILURE", NOW.plusSeconds(102)
        ).block();
        orchestration.reconcileComparison(
            retryComparison, NOW.plusSeconds(103)
        ).block();
        assertThat(comparisonStatus(retryComparison)).isEqualTo("FAILED");

        LifecycleCommand retry = new LifecycleCommand(
            PROJECT, evaluator, retryComparison, "governance-owner",
            CommandType.COMPARISON_RETRY, "3".repeat(64), "4".repeat(64),
            UUID.randomUUID(), NOW.plusSeconds(104)
        );
        assertThat(lifecycle.exists(PROJECT, evaluator, retryComparison).block())
            .isTrue();
        var retried = lifecycle.execute(retry).block();
        var replayed = lifecycle.execute(retry).block();
        var mismatch = lifecycle.execute(new LifecycleCommand(
            PROJECT, evaluator, retryComparison, "governance-owner",
            CommandType.COMPARISON_RETRY, "3".repeat(64), "5".repeat(64),
            UUID.randomUUID(), NOW.plusSeconds(105)
        )).block();

        assertThat(retried).isNotNull();
        assertThat(retried.status())
            .isEqualTo(ComparisonStatus.RUN_SLOTS_RESERVED);
        assertThat(retried.completedSlotsReused()).isZero();
        assertThat(retried.slotsChanged()).isOne();
        assertThat(replayed).isNotNull();
        assertThat(replayed.idempotentReplay()).isTrue();
        assertThat(mismatch).isNull();
        assertThat(comparisonStatus(retryComparison))
            .isEqualTo("RUN_SLOTS_RESERVED");
        assertThat(slotStatuses(retryComparison)).containsOnly("RESERVED");

        UUID cancelComparison = UUID.fromString(
            "73800000-0000-0000-0000-000000000041"
        );
        assertThat(repository.create(new CreateComparison(
            cancelComparison, pairPreflight(), "1".repeat(64), "2".repeat(64),
            UUID.randomUUID(), NOW.plusSeconds(110)
        )).block()).isNotNull();
        LifecycleCommand cancel = new LifecycleCommand(
            PROJECT, evaluator, cancelComparison, "governance-owner",
            CommandType.COMPARISON_CANCEL, "6".repeat(64), "7".repeat(64),
            UUID.randomUUID(), NOW.plusSeconds(111)
        );
        var cancelled = lifecycle.execute(cancel).block();
        var cancelReplay = lifecycle.execute(cancel).block();

        assertThat(cancelled).isNotNull();
        assertThat(cancelled.status()).isEqualTo(ComparisonStatus.CANCELLED);
        assertThat(cancelled.slotsChanged()).isEqualTo(4);
        assertThat(cancelReplay).isNotNull();
        assertThat(cancelReplay.idempotentReplay()).isTrue();
        assertThat(slotStatuses(cancelComparison)).containsOnly("CANCELLED");
        assertThat(auditActions(cancelComparison))
            .containsExactly("COMPARISON_CANCEL_ACCEPTED");
        assertThat(auditActions(retryComparison))
            .containsExactly("COMPARISON_RETRY_ACCEPTED");
    }

    @Test
    @Order(3)
    void claimsRepresentativeComparisonQueueWithoutDuplicateSlots()
        throws SQLException {
        int comparisonCount = 128;
        Instant claimAt = NOW.plusSeconds(1_000);
        long alreadyClaimable = claimableSlotCount(claimAt);

        for (int index = 0; index < comparisonCount; index++) {
            UUID comparisonId = UUID.nameUUIDFromBytes(
                ("comparison-queue-load:" + index).getBytes(
                    java.nio.charset.StandardCharsets.UTF_8
                )
            );
            var created = repository.create(new CreateComparison(
                comparisonId,
                pairPreflight(),
                queueHash(10_000 + index),
                queueHash(20_000 + index),
                UUID.nameUUIDFromBytes(
                    ("comparison-queue-correlation:" + index).getBytes(
                        java.nio.charset.StandardCharsets.UTF_8
                    )
                ),
                claimAt.minusSeconds(1)
            )).block();
            assertThat(created).isNotNull();
        }

        int expectedClaims = Math.toIntExact(
            alreadyClaimable + comparisonCount * 4L
        );
        List<RunSlot> claimed = Flux.range(0, expectedClaims)
            .flatMap(index -> orchestration.claimNextReserved(
                "comparison-queue-worker-" + index,
                claimAt,
                claimAt.plusSeconds(300)
            ), 24)
            .collectList()
            .block();

        assertThat(claimed).isNotNull().hasSize(expectedClaims);
        assertThat(claimed)
            .extracting(RunSlot::id)
            .doesNotHaveDuplicates();
        assertThat(claimed)
            .extracting(RunSlot::fencingToken)
            .allMatch(token -> token >= 1L);
        assertThat(orchestration.claimNextReserved(
            "comparison-queue-overflow-worker",
            claimAt,
            claimAt.plusSeconds(300)
        ).block()).isNull();
        assertThat(leasedSlotCount("comparison-queue-worker-%"))
            .isEqualTo(expectedClaims);
    }

    private static ResolvedPreflight pairPreflight() {
        PreflightRequest request = new PreflightRequest(
            ComparisonType.PAIR, ComparisonPurpose.APPROVAL,
            BaselineMode.PREVIOUS_APPROVED, null, candidate.versionId(),
            POLICY, GOLDEN_REVISION, PRODUCTION_REVISION
        );
        ResolvedEvidence golden = new ResolvedEvidence(
            new EvidenceRevisionRef(
                EvidenceSource.GOLDEN, OracleAuthorityModel.HUMAN_INDEPENDENT,
                GOLDEN_DATASET, GOLDEN_REVISION,
                "1".repeat(64), "2".repeat(64), null
            ), "READY", 1, 1, 0, 1.0
        );
        ResolvedEvidence production = new ResolvedEvidence(
            new EvidenceRevisionRef(
                EvidenceSource.PRODUCTION, OracleAuthorityModel.HUMAN_INDEPENDENT,
                PRODUCTION_DATASET, PRODUCTION_REVISION,
                "3".repeat(64), "4".repeat(64), "5".repeat(64)
            ), "READY", 1, 1, 0, 1.0
        );
        return new ResolvedPreflight(
            UUID.fromString("73800000-0000-0000-0000-000000000020"),
            PROJECT, evaluator, "comparison-owner", PROFILE_PUBLICATION,
            request, 0,
            baseline, candidate,
            new PolicyResolution(POLICY, 1, "6".repeat(64), true,
                TaskType.BINARY,
                mapper.createObjectNode()),
            List.of(golden, production), true, 4, 6400, null,
            null,
            CostEstimateStatus.NOT_CONFIGURED,
            CostAttributionStatus.UNAVAILABLE, List.of(),
            "7".repeat(64), "8".repeat(64), NOW.minusSeconds(1),
            NOW.plusSeconds(900)
        );
    }

    private static void resolveVersionsAndSeedEvidence() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT version.evaluator_code, version.id, version.version_number,
                        version.content_digest, version.created_by
                   FROM push_evaluator_template_versions version
                  WHERE version.evaluator_code = (
                      SELECT evaluator_code
                        FROM push_evaluator_template_versions
                       GROUP BY evaluator_code
                      HAVING COUNT(*) >= 2
                       ORDER BY evaluator_code
                       LIMIT 1
                  )
                  ORDER BY version.version_number
                  LIMIT 2
                 """)) {
            assertThat(result.next()).isTrue();
            evaluator = result.getString("evaluator_code");
            baseline = new EvaluatorVersionRef(
                result.getObject("id", UUID.class), result.getInt("version_number"),
                result.getString("content_digest"), result.getString("created_by")
            );
            assertThat(result.next()).isTrue();
            candidate = new EvaluatorVersionRef(
                result.getObject("id", UUID.class), result.getInt("version_number"),
                result.getString("content_digest"), result.getString("created_by")
            );
        }
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('73800000-0000-0000-0000-000000000001',
                        'Comparison repository test', 'comparison-owner')
                """);
            statement.executeUpdate("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '73800000-0000-0000-0000-000000000010',
                    '73800000-0000-0000-0000-000000000001',
                    'comparison-profile', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}',
                    '{}', repeat('e', 64), 'profile-owner'
                )
                """);
            statement.executeUpdate(("""
                INSERT INTO push_evaluator_profile_publications (
                    id, project_id, profile_id, profile_version,
                    publication_version, evaluator_bindings_json,
                    execution_plan_digest, published_by, published_at
                ) VALUES (
                    '73800000-0000-0000-0000-000000000011',
                    '73800000-0000-0000-0000-000000000001',
                    '73800000-0000-0000-0000-000000000010', 1,
                    'push-evaluator-profile-v1-publication-v1',
                    '[{"evaluatorCode":"%s","evaluatorVersionId":"%s",
                       "evaluatorVersion":%d,"definitionDigest":"%s",
                       "executionConfiguration":{"mechanism":"DETERMINISTIC"}}]',
                    repeat('f', 64), 'profile-owner',
                    '2026-08-30T07:58:00Z'
                )
                """).formatted(
                evaluator, candidate.versionId(), candidate.versionNumber(),
                candidate.artifactDigest()
            ));
            statement.executeUpdate("""
                INSERT INTO push_evaluator_profile_default_events (
                    id, project_id, publication_id, selected_by, selected_at
                ) VALUES (
                    '73800000-0000-0000-0000-000000000012',
                    '73800000-0000-0000-0000-000000000001',
                    '73800000-0000-0000-0000-000000000011',
                    'profile-owner', '2026-08-30T07:59:00Z'
                )
                """);
            statement.executeUpdate(("""
                INSERT INTO push_evaluator_quality_policy_versions (
                    id, project_id, evaluator_code, version_number, status,
                    task_type, risk_mode, primary_metric, policy_json,
                    content_hash, author_id, created_at, published_at
                ) VALUES (
                    '73800000-0000-0000-0000-000000000002',
                    '73800000-0000-0000-0000-000000000001', '%s', 1,
                    'PUBLISHED', 'BINARY', 'BALANCED', 'F1', '{}',
                    repeat('6', 64), 'policy-owner',
                    '2026-08-30T08:00:00Z', '2026-08-30T08:01:00Z'
                )
                """).formatted(evaluator));
            seedDataset(statement, GOLDEN_DATASET, GOLDEN_REVISION,
                "73800000-0000-0000-0000-000000000007", "HELD_OUT", "9");
            seedDataset(statement, PRODUCTION_DATASET, PRODUCTION_REVISION,
                "73800000-0000-0000-0000-000000000008",
                "PRODUCTION_MONITORING", "a");
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_revision_contamination_events (
                    id, project_id, revision_id, target_status, reason_code,
                    rationale, actor_id, request_hash, idempotency_key_hash,
                    occurred_at
                ) VALUES (
                    '73800000-0000-0000-0000-000000000015',
                    '73800000-0000-0000-0000-000000000001',
                    '73800000-0000-0000-0000-000000000005',
                    'CLEAN', NULL, 'Independent held-out review completed',
                    'evidence-curator', repeat('e',64), repeat('f',64),
                    '2026-08-30T08:00:30Z'
                )
                """);
            // Explicit pre-V752 history fixture. Production inserts remain
            // protected by the READY-pilot binding trigger.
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
                    '73800000-0000-0000-0000-000000000009',
                    '73800000-0000-0000-0000-000000000001', '%s',
                    '73800000-0000-0000-0000-000000000002',
                    'PRODUCTION_MONITORING', 'PUBLISHED', '{}', repeat('b',64),
                    '{}', repeat('c',64), repeat('d',64), 4, 4, 4, 0,
                    'production-content-retention-v1',
                    '73800000-0000-0000-0000-000000000004',
                    '73800000-0000-0000-0000-000000000006', 7,
                    'annotation-owner', '2026-08-30T08:00:00Z',
                    '2026-08-30T08:10:00Z'
                )
                """).formatted(evaluator));
            } finally {
                statement.execute("""
                    ALTER TABLE push_quality_annotation_batches
                    ENABLE TRIGGER trg_push_quality_annotation_batch_pilot_binding
                    """);
            }
            seedManualRunAndSamplingUnits(statement);
        }
    }

    private static void seedManualRunAndSamplingUnits(Statement statement)
        throws SQLException {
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
                '%s', '%s', 'manual-run-owner', 'AVAILABLE', 'READY', '{}',
                '{}', '{}', '%s', 1, 'COMPLETED', 1, 4, 4, 0, 100,
                'PASS', 1, '2026-08-30T08:00:00Z',
                '2026-08-30T08:00:00Z', '2026-08-30T08:00:01Z',
                '2026-08-30T08:00:02Z', '2026-08-30T08:00:02Z',
                '%s', 'INITIAL', repeat('1',64), repeat('2',64),
                repeat('3',64), 1, '2026-09-30T08:00:00Z',
                '2026-09-30T08:00:00Z', '2027-08-30T08:00:00Z'
            )
            """).formatted(
            MANUAL_OPERATIONAL_RUN, PROJECT, PROFILE, MANUAL_OPERATIONAL_RUN
        ));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_test_runs (
                id, project_id, dataset_id, dataset_revision_id,
                operational_run_id, profile_publication_id,
                profile_id, profile_version, execution_plan_digest,
                run_plan, purpose, status, revision, attempt, item_count,
                completed_item_count, failed_item_count,
                request_fingerprint, idempotency_key_hash, metrics,
                created_by, created_at, started_at, updated_at, completed_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', '%s', 1,
                repeat('4',64), '{"request":{}}', 'HELD_OUT', 'COMPLETED',
                1, 1, 1, 1, 0, repeat('5',64), repeat('6',64), '{}',
                'manual-run-owner', '2026-08-30T08:01:00Z',
                '2026-08-30T08:01:01Z', '2026-08-30T08:01:02Z',
                '2026-08-30T08:01:02Z'
            )
            """).formatted(
            MANUAL_DATASET_RUN, PROJECT, GOLDEN_DATASET, GOLDEN_REVISION,
            MANUAL_OPERATIONAL_RUN, PROFILE_PUBLICATION, PROFILE
        ));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_test_run_bindings (
                run_id, project_id, dataset_id, dataset_revision_id,
                evaluator_code, evaluator_version_id,
                evaluator_version_number, artifact_digest,
                output_schema_digest, binding_fingerprint, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', %d, '%s',
                repeat('7',64), repeat('8',64), '2026-08-30T08:01:00Z'
            )
            """).formatted(
            MANUAL_DATASET_RUN, PROJECT, GOLDEN_DATASET, GOLDEN_REVISION,
            evaluator, baseline.versionId(), baseline.versionNumber(),
            "6".repeat(64)
        ));
        for (int ordinal = 1; ordinal <= 4; ordinal++) {
            String probability = ordinal <= 2 ? "0.5" : "0.25";
            String stratum = ordinal <= 2 ? "STRATUM_A" : "STRATUM_B";
            int cluster = ordinal <= 2 ? 1 : ordinal - 1;
            UUID unitId = UUID.nameUUIDFromBytes(
                ("comparison-ess-unit:" + ordinal).getBytes(
                    java.nio.charset.StandardCharsets.UTF_8
                )
            );
            UUID rowId = UUID.nameUUIDFromBytes(
                ("comparison-ess-row:" + ordinal).getBytes(
                    java.nio.charset.StandardCharsets.UTF_8
                )
            );
            statement.executeUpdate(("""
                INSERT INTO push_quality_annotation_units (
                    id, batch_id, project_id, evaluator_code,
                    source_run_id, source_row_id, source_row_number, ordinal,
                    frozen_input_hash, stratum, inclusion_probability,
                    sampling_unit_id, cluster_id, sampling_stage,
                    assignment_state, created_at
                ) VALUES (
                    '%s', '73800000-0000-0000-0000-000000000009', '%s',
                    '%s', '%s', '%s', %d, %d, repeat('%s',64),
                    '%s', %s, 'unit-%d', 'cluster-%d', 1,
                    'ADJUDICATED', '2026-08-30T08:02:00Z'
                )
                """).formatted(
                unitId, PROJECT, evaluator, MANUAL_OPERATIONAL_RUN, rowId,
                ordinal, ordinal, hex(ordinal), stratum, probability, ordinal,
                cluster
            ));
        }
    }

    private static void seedDataset(
        Statement statement,
        UUID dataset,
        UUID revision,
        String itemId,
        String purpose,
        String hashCharacter
    ) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_quality_datasets (
                id, project_id, name, description, purpose, status, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '73800000-0000-0000-0000-000000000001',
                'Dataset %s', '', '%s', 'ACTIVE', 1,
                'dataset-owner', '2026-08-30T08:00:00Z',
                'dataset-owner', '2026-08-30T08:00:00Z'
            )
            """).formatted(dataset, dataset, purpose));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_items (
                id, project_id, dataset_id, item_name, push_title, push_body,
                locale, platform, campaign_type, overall_verdict,
                evaluator_expectations, label_status, lifecycle, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '73800000-0000-0000-0000-000000000001', '%s',
                'Item', 'Title', 'Body', 'ru', 'PUSH', 'PROMO', 'PASS',
                '{}', 'ADJUDICATED', 'ACTIVE', 1,
                'dataset-owner', '2026-08-30T08:00:00Z',
                'dataset-owner', '2026-08-30T08:00:00Z'
            )
            """).formatted(itemId, dataset));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_revisions (
                id, project_id, dataset_id, revision_number, dataset_revision,
                purpose, item_count, content_sha256, created_by, created_at
            ) VALUES (
                '%s', '73800000-0000-0000-0000-000000000001', '%s', 1, 1,
                '%s', 1, repeat('%s',64), 'dataset-owner',
                '2026-08-30T08:00:00Z'
            )
            """).formatted(revision, dataset, purpose, hashCharacter));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_revision_items (
                revision_id, item_id, ordinal, item_revision, item_name,
                input_snapshot, oracle_snapshot, label_status,
                project_id, dataset_id
            ) VALUES (
                '%s', '%s', 1, 1, 'Item',
                '{"title":"Title","description":"Body"}',
                '{"label":"PASS"}', 'ADJUDICATED',
                '73800000-0000-0000-0000-000000000001', '%s'
            )
            """).formatted(revision, itemId, dataset));
    }

    private static void seedCompletedRun(
        RunSlot slot,
        UUID runId,
        int seed
    ) throws SQLException {
        UUID derivedPublicationId = UUID.nameUUIDFromBytes(
            ("comparison-derived-publication:" + runId).getBytes(
                java.nio.charset.StandardCharsets.UTF_8
            )
        );
        String runtimeDefinitionDigest = queueHash(seed + 5_000);
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(("""
                INSERT INTO push_evaluator_profile_publications (
                    id, project_id, profile_id, profile_version,
                    publication_version, evaluator_bindings_json,
                    execution_plan_digest, published_by, published_at
                ) VALUES (
                    '%s', '%s', '%s', %d,
                    'push-evaluator-profile-v1-publication-v1',
                    '[{"evaluatorCode":"%s","evaluatorVersionId":"%s",
                       "evaluatorVersion":%d,"definitionDigest":"%s",
                       "executionConfiguration":{"mechanism":"DETERMINISTIC"}}]',
                    '%s', 'push-evaluator-quality-comparison-worker-v1',
                    '2026-08-30T09:00:00Z'
                )
                """).formatted(
                derivedPublicationId, slot.projectId(), PROFILE,
                1_000 + seed, slot.evaluatorCode(), slot.evaluatorVersionId(),
                slot.evaluatorVersionNumber(), runtimeDefinitionDigest,
                queueHash(seed + 6_000)
            ));
            statement.executeUpdate(("""
                INSERT INTO push_quality_dataset_test_runs (
                    id, project_id, dataset_id, dataset_revision_id,
                    profile_publication_id, profile_id, profile_version,
                    execution_plan_digest, run_plan, purpose, status, revision,
                    attempt, item_count, completed_item_count, failed_item_count,
                    request_fingerprint, idempotency_key_hash, metrics,
                    created_by, created_at, started_at, updated_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', %d, repeat('%s',64),
                    '{"request":{"profilePublicationId":"%s"},
                      "publicationId":"%s"}',
                    '%s', 'COMPLETED', 1, 1, 1, 1, 0,
                    repeat('%s',64), repeat('%s',64), '{}',
                    'push-evaluator-quality-comparison-worker-v1',
                    '2026-08-30T09:00:01Z', '2026-08-30T09:00:02Z',
                    '2026-08-30T09:00:03Z', '2026-08-30T09:00:03Z'
                )
                """).formatted(
                runId, slot.projectId(), slot.datasetId(),
                slot.datasetRevisionId(), derivedPublicationId, PROFILE,
                1_000 + seed, hex(seed), slot.profilePublicationId(),
                derivedPublicationId,
                slot.source() == EvidenceSource.GOLDEN
                    ? "HELD_OUT" : "PRODUCTION_MONITORING",
                hex(seed + 1), hex(seed + 2)
            ));
            statement.executeUpdate(("""
                INSERT INTO push_quality_dataset_test_run_bindings (
                    run_id, project_id, dataset_id, dataset_revision_id,
                    evaluator_code, evaluator_version_id,
                    evaluator_version_number, artifact_digest,
                    output_schema_digest, binding_fingerprint, created_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', %d, '%s',
                    repeat('%s',64), repeat('%s',64),
                    '2026-08-30T09:00:01Z'
                )
                """).formatted(
                runId, slot.projectId(), slot.datasetId(),
                slot.datasetRevisionId(), slot.evaluatorCode(),
                slot.evaluatorVersionId(), slot.evaluatorVersionNumber(),
                runtimeDefinitionDigest, hex(seed + 3), hex(seed + 4)
            ));
        }
    }

    private static long count(String table) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static long claimableSlotCount(Instant now) throws SQLException {
        try (Connection connection = connection();
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                 SELECT count(*)
                   FROM push_evaluator_quality_comparison_run_slots slot
                   JOIN push_evaluator_quality_comparisons comparison
                     ON comparison.id = slot.comparison_id
                    AND comparison.project_id = slot.project_id
                    AND comparison.evaluator_code = slot.evaluator_code
                  WHERE slot.status = 'RESERVED'
                    AND comparison.status IN (
                        'RUN_SLOTS_RESERVED', 'EVIDENCE_RUNS_QUEUED',
                        'EVIDENCE_RUNNING'
                    )
                    AND (
                        slot.lease_expires_at IS NULL
                        OR slot.lease_expires_at <= ?
                    )
                 """)) {
            statement.setObject(1, now.atOffset(java.time.ZoneOffset.UTC));
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getLong(1);
            }
        }
    }

    private static long leasedSlotCount(String workerPattern)
        throws SQLException {
        try (Connection connection = connection();
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                 SELECT count(*)
                   FROM push_evaluator_quality_comparison_run_slots
                  WHERE lease_owner LIKE ?
                 """)) {
            statement.setString(1, workerPattern);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getLong(1);
            }
        }
    }

    private static List<String> distinctSlots() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT source_type || ':' || side AS slot
                   FROM push_evaluator_quality_comparison_run_slots
                  ORDER BY source_type, side
                 """)) {
            java.util.ArrayList<String> values = new java.util.ArrayList<>();
            while (result.next()) values.add(result.getString(1));
            return values;
        }
    }

    private static List<String> distinctEvidenceAuthorities()
        throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT source_type || ':' || oracle_authority_model AS authority
                   FROM push_evaluator_quality_comparison_evidence_refs
                  ORDER BY source_type
                 """)) {
            java.util.ArrayList<String> values = new java.util.ArrayList<>();
            while (result.next()) values.add(result.getString(1));
            return values;
        }
    }

    private static String comparisonStatus(UUID comparisonId) throws SQLException {
        try (Connection connection = connection();
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                 SELECT status
                   FROM push_evaluator_quality_comparisons
                  WHERE id = ?
                 """)) {
            statement.setObject(1, comparisonId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1);
            }
        }
    }

    private static List<String> slotStatuses(UUID comparisonId)
        throws SQLException {
        try (Connection connection = connection();
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                 SELECT status
                   FROM push_evaluator_quality_comparison_run_slots
                  WHERE comparison_id = ?
                  ORDER BY source_type, side
                 """)) {
            statement.setObject(1, comparisonId);
            try (ResultSet result = statement.executeQuery()) {
                java.util.ArrayList<String> values = new java.util.ArrayList<>();
                while (result.next()) values.add(result.getString(1));
                return values;
            }
        }
    }

    private static List<String> auditActions(UUID comparisonId)
        throws SQLException {
        try (Connection connection = connection();
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                 SELECT action_code
                   FROM push_evaluator_quality_audit_events
                  WHERE aggregate_id = ?
                  ORDER BY occurred_at, id
                 """)) {
            statement.setObject(1, comparisonId);
            try (ResultSet result = statement.executeQuery()) {
                java.util.ArrayList<String> values = new java.util.ArrayList<>();
                while (result.next()) values.add(result.getString(1));
                return values;
            }
        }
    }

    private static String hex(int value) {
        return Integer.toHexString(Math.floorMod(value, 16));
    }

    private static String queueHash(int value) {
        return String.format("%064x", value);
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
    }
}
