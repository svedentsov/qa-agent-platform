package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPolicyService;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenCorpusPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenProgramPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReleasePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushQualityAnnotationPort.ClaimAssignment;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushQualityAnnotationPort.SubmitVote;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushGoldenCorpusRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushGoldenProgramRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushGoldenReadinessRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushGoldenReleaseRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushQualityAnnotationRepository;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenOverlapFingerprint;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushGoldenProgramRepositoryPostgresTest {

    private static final String PGVECTOR_IMAGE =
        "pgvector/pgvector:pg16@sha256:"
            + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
            + "52983d8789179f0fb";
    private static final UUID PROJECT = UUID.fromString(
        "75700000-0000-4000-8000-000000000001"
    );
    private static final UUID OTHER_PROJECT = UUID.fromString(
        "75700000-0000-4000-8000-000000000002"
    );
    private static final UUID PROFILE = UUID.fromString(
        "75700000-0000-4000-8000-000000000003"
    );
    private static final UUID PUBLICATION = UUID.fromString(
        "75700000-0000-4000-8000-000000000004"
    );
    private static final UUID REVIEWER_A = UUID.fromString(
        "75700000-0000-4000-8000-000000000011"
    );
    private static final UUID REVIEWER_B = UUID.fromString(
        "75700000-0000-4000-8000-000000000012"
    );
    private static final UUID ADJUDICATOR = UUID.fromString(
        "75700000-0000-4000-8000-000000000013"
    );
    private static final UUID QA_LEAD = UUID.fromString(
        "75700000-0000-4000-8000-000000000014"
    );
    private static final UUID CURATOR = UUID.fromString(
        "75700000-0000-4000-8000-000000000015"
    );

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse(PGVECTOR_IMAGE)
                .asCompatibleSubstituteFor("postgres")
        )
            .withDatabaseName("push_golden_repository")
            .withUsername("qa")
            .withPassword("qa");

    private static PostgresPushGoldenProgramRepository repository;
    private static PostgresPushGoldenCorpusRepository corpusRepository;
    private static PostgresPushGoldenReadinessRepository readinessRepository;
    private static PostgresPushGoldenReleaseRepository releaseRepository;
    private static PostgresPushQualityAnnotationRepository annotationRepository;
    private static ObjectMapper objectMapper;
    private static CatalogSnapshot expectedCatalog;

    @BeforeAll
    static void migrateAndSeed() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        flyway.validate();

        seedAuthoritativeProjectFixture();
        expectedCatalog = readCatalogSnapshot();
        ConnectionFactory connectionFactory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                + ":" + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        DatabaseClient database = DatabaseClient.create(connectionFactory);
        objectMapper = new ObjectMapper().findAndRegisterModules();
        R2dbcTransactionManager transactions =
            new R2dbcTransactionManager(connectionFactory);
        repository = new PostgresPushGoldenProgramRepository(
            database, objectMapper, transactions
        );
        corpusRepository = new PostgresPushGoldenCorpusRepository(
            database, objectMapper, transactions
        );
        readinessRepository = new PostgresPushGoldenReadinessRepository(
            database, objectMapper, transactions
        );
        releaseRepository = new PostgresPushGoldenReleaseRepository(
            database, objectMapper, transactions
        );
        annotationRepository = new PostgresPushQualityAnnotationRepository(
            database, transactions, objectMapper
        );
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void readsExactGoldenPreflightFromCleanHeadSchema() {
        PushGoldenProgramPort.ProfilePublication publication =
            repository.findPublication(PROJECT, PUBLICATION)
                .block(Duration.ofSeconds(10));
        assertThat(publication).isNotNull();
        assertThat(publication.profileId()).isEqualTo(PROFILE);
        assertThat(publication.profileVersion()).isEqualTo(1L);
        assertThat(publication.bindingCount())
            .isEqualTo(expectedCatalog.totalBindingCount());

        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators =
            repository.listActiveLlmEvaluators(PROJECT, PUBLICATION)
                .collectList().block(Duration.ofSeconds(10));
        assertThat(evaluators).isNotNull()
            .hasSize(expectedCatalog.llmEvaluatorCount());
        assertThat(catalogDigest(evaluators))
            .isEqualTo(expectedCatalog.llmCatalogDigest());
        assertThat(evaluators)
            .extracting(PushGoldenProgramPort.EvaluatorCandidate::evaluatorCode)
            .contains(
                "TOV_PERSONALIZATION_CONFIDENCE",
                "TOV_SENSITIVE_INFERENCE_DISCLOSURE",
                "TOV_PRODUCT_SCENARIO_FIT"
            );
        assertThat(evaluators).allSatisfy(value -> {
            assertThat(value.productionVersionId()).isNotNull();
            assertThat(value.productionVersionNumber()).isPositive();
            assertThat(value.contentDigest()).hasSize(64);
            assertThat(value.promptDigest()).hasSize(64);
            assertThat(value.profileBinding()).isNotNull();
            assertThat(value.profileBinding().path("evaluatorVersionId").asText())
                .isEqualTo(value.productionVersionId().toString());
            assertThat(value.publishedPolicyVersionId()).isNotNull();
        });

        PushGoldenProgramPort.ParticipantReadiness participants =
            repository.participantReadiness(PROJECT)
                .block(Duration.ofSeconds(10));
        assertThat(participants).isEqualTo(
            new PushGoldenProgramPort.ParticipantReadiness(
                6, 4, 4, 4, 5, true, true
            )
        );
        assertThat(repository.participantReadiness(OTHER_PROJECT)
            .block(Duration.ofSeconds(10))).isEqualTo(
            new PushGoldenProgramPort.ParticipantReadiness(
                4, 1, 1, 1, 1, false, false
            )
        );

        List<PushGoldenProgramPort.EligibleParticipant> eligible = repository
            .listEligibleParticipants(PROJECT, CURATOR)
            .collectList().block(Duration.ofSeconds(10));
        assertThat(eligible).isNotNull().hasSize(4);
        assertThat(eligible)
            .extracting(PushGoldenProgramPort.EligibleParticipant::userId)
            .containsExactlyInAnyOrder(
                REVIEWER_A, REVIEWER_B, ADJUDICATOR, QA_LEAD
            )
            .doesNotContain(CURATOR);
        assertThat(eligible).allSatisfy(value -> {
            assertThat(value.membershipId()).isNotNull();
            assertThat(value.displayName()).isNotBlank();
            assertThat(value.canAnnotate()).isTrue();
            assertThat(value.canAdjudicate()).isTrue();
            assertThat(value.canApprove()).isTrue();
        });

        PushGoldenProgramPort.ExistingEvidence evidence =
            repository.existingEvidence(PROJECT, PUBLICATION)
                .block(Duration.ofSeconds(10));
        assertThat(evidence).isEqualTo(
            new PushGoldenProgramPort.ExistingEvidence(
                0, 0, 0, null, null, null, null
            )
        );

        assertThat(repository.findPublication(OTHER_PROJECT, PUBLICATION)
            .blockOptional(Duration.ofSeconds(10))).isEmpty();
    }

    @Test
    void createsOneAtomicDraftUnderConcurrentReplayAndRejectsKeyReuse()
        throws Exception {
        PushGoldenProgramPort.ProfilePublication profile = repository
            .findPublication(PROJECT, PUBLICATION)
            .block(Duration.ofSeconds(10));
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators = repository
            .listActiveLlmEvaluators(PROJECT, PUBLICATION)
            .collectList().block(Duration.ofSeconds(10));
        assertThat(profile).isNotNull();
        assertThat(evaluators).isNotNull().isNotEmpty();

        String idempotency = "1".repeat(64);
        String fingerprint = "2".repeat(64);
        PushGoldenProgramPort.CreateDraft first = command(
            UUID.fromString("75800000-0000-4000-8000-000000000101"),
            UUID.fromString("75800000-0000-4000-8000-000000000102"),
            idempotency, fingerprint, profile, evaluators, false
        );
        PushGoldenProgramPort.CreateDraft concurrentReplay = command(
            UUID.fromString("75800000-0000-4000-8000-000000000103"),
            UUID.fromString("75800000-0000-4000-8000-000000000104"),
            idempotency, fingerprint, profile, evaluators, false
        );

        List<PushGoldenProgramPort.DraftProgram> results =
            reactor.core.publisher.Flux.merge(
                repository.createDraft(first),
                repository.createDraft(concurrentReplay)
            ).collectList().block(Duration.ofSeconds(30));

        assertThat(results).isNotNull().hasSize(2);
        assertThat(results).extracting(PushGoldenProgramPort.DraftProgram::id)
            .containsOnly(results.getFirst().id());
        assertThat(results.getFirst().id())
            .isIn(first.id(), concurrentReplay.id());
        assertThat(results).extracting(
            PushGoldenProgramPort.DraftProgram::idempotentReplay
        ).containsExactlyInAnyOrder(false, true);
        assertThat(results).allSatisfy(value -> {
            assertThat(value.status()).isEqualTo("DRAFT");
            assertThat(value.evaluatorPlanCount()).isEqualTo(evaluators.size());
            assertThat(value.requestFingerprint()).isEqualTo(fingerprint);
        });
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_programs
             WHERE project_id = '75700000-0000-4000-8000-000000000001'
               AND created_by = '75700000-0000-4000-8000-000000000015'
               AND idempotency_key_hash = repeat('1', 64)
            """)).isOne();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_evaluator_plans plan
              JOIN push_quality_golden_programs program
                ON program.id = plan.program_id
             WHERE program.idempotency_key_hash = repeat('1', 64)
            """)).isEqualTo(evaluators.size());
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_program_events event
              JOIN push_quality_golden_programs program
                ON program.id = event.program_id
             WHERE program.idempotency_key_hash = repeat('1', 64)
            """)).isOne();

        PushGoldenProgramPort.CreateDraft mismatch = command(
            UUID.randomUUID(), UUID.randomUUID(), idempotency,
            "3".repeat(64), profile, evaluators, false
        );
        assertThatThrownBy(() -> repository.createDraft(mismatch)
            .block(Duration.ofSeconds(10)))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessageContaining("GOLDEN_DRAFT_IDEMPOTENCY_KEY_REUSED");

        UUID invalidProgram = UUID.fromString(
            "75800000-0000-4000-8000-000000000105"
        );
        PushGoldenProgramPort.CreateDraft invalid = command(
            invalidProgram,
            UUID.fromString("75800000-0000-4000-8000-000000000106"),
            "4".repeat(64), "5".repeat(64), profile, evaluators, true
        );
        assertThatThrownBy(() -> repository.createDraft(invalid)
            .block(Duration.ofSeconds(20))).isInstanceOf(RuntimeException.class);
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_programs
             WHERE id = '75800000-0000-4000-8000-000000000105'
            """)).isZero();
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_evaluator_plans
             WHERE program_id = '75800000-0000-4000-8000-000000000105'
            """)).isZero();
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_program_events
             WHERE program_id = '75800000-0000-4000-8000-000000000105'
            """)).isZero();
    }

    @Test
    void participantPermissionTriggerWorksUnderRuntimeRole() throws Exception {
        PushGoldenProgramPort.ProfilePublication profile = repository
            .findPublication(PROJECT, PUBLICATION)
            .block(Duration.ofSeconds(10));
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators = repository
            .listActiveLlmEvaluators(PROJECT, PUBLICATION)
            .collectList().block(Duration.ofSeconds(10));
        PushGoldenProgramPort.CreateDraft create = command(
            UUID.fromString("75800000-0000-4000-8000-000000000111"),
            UUID.fromString("75800000-0000-4000-8000-000000000112"),
            "6".repeat(64), "7".repeat(64), profile, evaluators, false
        );
        repository.createDraft(create).block(Duration.ofSeconds(20));

        UUID authorized = UUID.fromString(
            "75700000-0000-4000-8000-000000000011"
        );
        UUID unauthorized = UUID.fromString(
            "75700000-0000-4000-8000-000000000025"
        );
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("SET ROLE qa_runtime");
            statement.executeUpdate("""
                INSERT INTO push_quality_golden_program_participants (
                    id, program_id, project_id, membership_id,
                    participant_user_id, participant_role, assigned_by,
                    assignment_reason, assigned_at
                ) VALUES (
                    '75800000-0000-4000-8000-000000000113',
                    '75800000-0000-4000-8000-000000000111',
                    '75700000-0000-4000-8000-000000000001',
                    '%s', '%s', 'REVIEWER_A', '%s',
                    'V758 runtime trigger proof', now()
                )
                """.formatted(
                    membershipId(authorized), authorized, authorized
                ));
            assertThatThrownBy(() -> statement.executeUpdate("""
                INSERT INTO push_quality_golden_program_participants (
                    id, program_id, project_id, membership_id,
                    participant_user_id, participant_role, assigned_by,
                    assignment_reason, assigned_at
                ) VALUES (
                    '75800000-0000-4000-8000-000000000114',
                    '75800000-0000-4000-8000-000000000111',
                    '75700000-0000-4000-8000-000000000001',
                    '%s', '%s', 'REVIEWER_B', '%s',
                    'V758 runtime negative proof', now()
                )
                """.formatted(
                    membershipId(unauthorized), unauthorized, authorized
                ))).hasMessageContaining("lacks role-specific permission");
            statement.execute("RESET ROLE");
        }
    }

    @Test
    void permissionRevokedBeforeRegistryFreezeIsRejectedAndRolledBack()
        throws Exception {
        PushGoldenProgramPort.ProfilePublication profile = repository
            .findPublication(PROJECT, PUBLICATION)
            .block(Duration.ofSeconds(10));
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators = repository
            .listActiveLlmEvaluators(PROJECT, PUBLICATION)
            .collectList().block(Duration.ofSeconds(10));
        UUID programId = UUID.fromString(
            "75800000-0000-4000-8000-000000000121"
        );
        repository.createDraft(command(
            programId,
            UUID.fromString("75800000-0000-4000-8000-000000000122"),
            "8".repeat(64), "9".repeat(64), profile, evaluators, false
        )).block(Duration.ofSeconds(20));
        assignGoldenParticipants(programId);
        approveGoldenRisks(programId, evaluators);

        executeSql("""
            INSERT INTO iam_user_roles (user_id, role_id, reason)
            SELECT '75700000-0000-4000-8000-000000000014', role.id,
                   'Temporary USER role for V761 revocation proof'
              FROM iam_roles role
             WHERE role.code = 'USER'
               AND NOT EXISTS (
                   SELECT 1 FROM iam_user_roles existing
                    WHERE existing.user_id =
                          '75700000-0000-4000-8000-000000000014'
                      AND existing.role_id = role.id
               );
            DELETE FROM iam_user_roles user_role
             USING iam_roles role
             WHERE user_role.user_id =
                   '75700000-0000-4000-8000-000000000014'
               AND role.id = user_role.role_id
               AND role.code = 'ADMIN'
            """);
        try {
            assertThat(repository.freezeRegistry(
                freezeGoldenRegistryCommand(programId)
            ).blockOptional(Duration.ofSeconds(20))).isEmpty();
            assertThat(count("""
                SELECT count(*) FROM push_quality_golden_programs
                 WHERE id = '75800000-0000-4000-8000-000000000121'
                   AND status = 'DRAFT' AND aggregate_revision = 3
                """)).isOne();
            assertThat(count("""
                SELECT count(*) FROM push_quality_golden_program_events
                 WHERE program_id =
                       '75800000-0000-4000-8000-000000000121'
                   AND event_type = 'REGISTRY_FROZEN'
                """)).isZero();
        } finally {
            executeSql("""
                INSERT INTO iam_user_roles (user_id, role_id, reason)
                SELECT '75700000-0000-4000-8000-000000000014', role.id,
                       'Restore QA lead after V761 revocation proof'
                  FROM iam_roles role
                 WHERE role.code = 'ADMIN'
                   AND NOT EXISTS (
                       SELECT 1 FROM iam_user_roles existing
                        WHERE existing.user_id =
                              '75700000-0000-4000-8000-000000000014'
                          AND existing.role_id = role.id
                   )
                ;
                DELETE FROM iam_user_roles user_role
                 USING iam_roles role
                 WHERE user_role.user_id =
                       '75700000-0000-4000-8000-000000000014'
                   AND role.id = user_role.role_id
                   AND role.code = 'USER'
                   AND user_role.reason =
                       'Temporary USER role for V761 revocation proof'
                """);
        }
    }

    @Test
    void createsOnePilotFreeClosedQueuePerEvaluatorAndRejectsRoleLeakage()
        throws Exception {
        PushGoldenProgramPort.ProfilePublication profile = repository
            .findPublication(PROJECT, PUBLICATION)
            .block(Duration.ofSeconds(10));
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators = repository
            .listActiveLlmEvaluators(PROJECT, PUBLICATION)
            .collectList().block(Duration.ofSeconds(10));
        assertThat(profile).isNotNull();
        assertThat(evaluators).isNotNull().isNotEmpty();

        UUID programId = UUID.fromString(
            "75900000-0000-4000-8000-000000000101"
        );
        repository.createDraft(command(
            programId,
            UUID.fromString("75900000-0000-4000-8000-000000000102"),
            "a".repeat(64), "b".repeat(64), profile, evaluators, false
        )).block(Duration.ofSeconds(20));

        PushGoldenProgramPort.LabelingProgram started =
            createClosedGoldenQueues(programId);
        assertThat(started).isNotNull();
        assertThat(started.status()).isEqualTo("LABELING");
        assertThat(started.evaluatorPlanCount()).isEqualTo(evaluators.size());
        assertThat(started.annotationBatchCount()).isEqualTo(evaluators.size());
        assertThat(started.sourceItemCount()).isEqualTo(180);
        assertThat(started.annotationUnitCount())
            .isEqualTo(evaluators.size() * 120);
        assertThat(started.aggregateRevision()).isEqualTo(7L);
        assertThat(started.idempotentReplay()).isFalse();

        PushGoldenProgramPort.LabelingProgram replay = repository.startLabeling(
            labelingCommand(
                UUID.fromString("75900000-0000-4000-8000-000000000106"),
                programId, goldenHash(programId, "labeling-key"),
                goldenHash(programId, "labeling-request")
            )
        ).block(Duration.ofSeconds(20));
        assertThat(replay).isNotNull();
        assertThat(replay.id()).isEqualTo(started.id());
        assertThat(replay.annotationBatchCount())
            .isEqualTo(started.annotationBatchCount());
        assertThat(replay.annotationUnitCount())
            .isEqualTo(started.annotationUnitCount());
        assertThat(replay.idempotentReplay()).isTrue();

        assertThatThrownBy(() -> repository.startLabeling(labelingCommand(
            UUID.fromString("75900000-0000-4000-8000-000000000107"),
            programId, goldenHash(programId, "labeling-key"),
            goldenHash(programId, "labeling-request-mismatch")
        )).block(Duration.ofSeconds(20)))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessageContaining(
                "GOLDEN_LABELING_START_IDEMPOTENCY_KEY_REUSED"
            );

        assertThat(count("""
            SELECT count(*) FROM push_quality_annotation_batches
             WHERE golden_program_id =
                   '75900000-0000-4000-8000-000000000101'
               AND source_type = 'GOLDEN_HELD_OUT'
               AND status = 'LABELING'
               AND pilot_snapshot_id IS NULL
               AND pilot_snapshot IS NULL
               AND pilot_hash IS NULL
            """)).isEqualTo(evaluators.size());
        assertThat(count("""
            SELECT count(*) FROM push_quality_annotation_batches
             WHERE golden_program_id =
                   '75900000-0000-4000-8000-000000000101'
               AND target_size = 120
               AND selected_size = 120
               AND selected_sample_manifest ->> 'selectedSize' = '120'
               AND jsonb_array_length(
                   selected_sample_manifest -> 'items'
               ) = 120
            """)).isEqualTo(evaluators.size());
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_annotation_units unit
              JOIN push_quality_annotation_batches batch
                ON batch.id = unit.batch_id
             WHERE batch.golden_program_id =
                   '75900000-0000-4000-8000-000000000101'
               AND unit.golden_source_item_id IS NOT NULL
               AND unit.source_run_id IS NULL
               AND unit.source_row_id IS NULL
               AND unit.source_row_number IS NULL
            """)).isEqualTo(evaluators.size() * 120);
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_annotation_screening_slots slot
              JOIN push_quality_annotation_batches batch
                ON batch.id = slot.batch_id
             WHERE batch.golden_program_id =
                   '75900000-0000-4000-8000-000000000101'
            """)).isZero();
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_evaluator_plans
             WHERE program_id =
                   '75900000-0000-4000-8000-000000000101'
               AND status = 'LABELING'
               AND annotation_batch_id IS NOT NULL
            """)).isEqualTo(evaluators.size());

        UUID otherProgram = UUID.fromString(
            "75900000-0000-4000-8000-000000000301"
        );
        repository.createDraft(command(
            otherProgram,
            UUID.fromString("75900000-0000-4000-8000-000000000302"),
            "d".repeat(64), "e".repeat(64), profile, evaluators, false
        )).block(Duration.ofSeconds(20));
        assertThatThrownBy(() -> executeSql("""
            UPDATE push_quality_golden_evaluator_plans planned
               SET annotation_batch_id = batch.id,
                   aggregate_revision = planned.aggregate_revision + 1,
                   updated_by = 'golden-test-actor', updated_at = now()
              FROM push_quality_annotation_batches batch
             WHERE planned.program_id =
                   '75900000-0000-4000-8000-000000000301'
               AND planned.status = 'PLANNED'
               AND batch.golden_program_id =
                   '75900000-0000-4000-8000-000000000101'
               AND batch.evaluator_code = planned.evaluator_code
               AND planned.evaluator_code = (
                   SELECT min(evaluator_code)
                     FROM push_quality_golden_evaluator_plans
                    WHERE program_id =
                          '75900000-0000-4000-8000-000000000301'
               )
            """)).hasMessageContaining("PLANNED Golden evaluator");
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_evaluator_plans
             WHERE program_id =
                   '75900000-0000-4000-8000-000000000301'
               AND status = 'PLANNED'
               AND annotation_batch_id IS NOT NULL
            """)).isZero();

        assertThatThrownBy(() -> executeSql("""
            INSERT INTO push_quality_annotation_batches (
                id, project_id, evaluator_code, policy_version_id,
                source_type, status, selected_size, adjudicated_size,
                retention_policy_version, aggregate_revision,
                created_by, created_at, updated_at
            )
            SELECT '75900000-0000-4000-8000-000000000201', plan.project_id,
                   plan.evaluator_code, plan.policy_version_id,
                   'PRODUCTION_MONITORING', 'DRAFT', 0, 0,
                   'push-quality-production-monitoring-retention-v1', 1,
                   'golden-test-actor', now(), now()
              FROM push_quality_golden_evaluator_plans plan
             WHERE plan.program_id =
                   '75900000-0000-4000-8000-000000000101'
             ORDER BY plan.evaluator_code
             LIMIT 1
            """)).hasMessageContaining("READY annotation pilot snapshot is required");

        assertThatThrownBy(() -> executeSql(goldenAssignmentInsert(
            "75900000-0000-4000-8000-000000000202",
            "75700000-0000-4000-8000-000000000012",
            "REVIEWER_A"
        ))).hasMessageContaining("exact active program role");

        executeSql(goldenAssignmentInsert(
            "75900000-0000-4000-8000-000000000203",
            "75700000-0000-4000-8000-000000000011",
            "REVIEWER_A"
        ));
        assertThat(count("""
            SELECT count(*) FROM push_quality_annotation_assignments
             WHERE id = '75900000-0000-4000-8000-000000000203'
               AND actor_id = '75700000-0000-4000-8000-000000000011'
               AND assignment_role = 'REVIEWER_A'
            """)).isOne();

        var goldenAssignment = annotationRepository.claim(
            new ClaimAssignment(
                PROJECT,
                UUID.fromString(batchIdForFirstPlan(programId)),
                "75700000-0000-4000-8000-000000000011", false,
                "f".repeat(64), Duration.ofMinutes(15), Instant.now()
            )
        ).block(Duration.ofSeconds(10));
        assertThat(goldenAssignment).isNotNull();
        assertThat(goldenAssignment.sourceRunId()).isNull();
        assertThat(goldenAssignment.sourceRowId()).isNull();
        assertThat(goldenAssignment.goldenProgramId()).isEqualTo(programId);
        assertThat(goldenAssignment.goldenSourceItemId()).isNotNull();
        assertThat(goldenAssignment.encryptedArtifactLocator())
            .startsWith("pushquality://projects/" + PROJECT + "/golden/");

        assertThatThrownBy(() -> executeSql("""
            UPDATE push_quality_golden_programs
               SET source_manifest = jsonb_build_object(
                       'schemaVersion', 'tampered-golden-source-manifest'
                   ),
                   aggregate_revision =
                       push_quality_golden_programs.aggregate_revision + 1,
                   updated_by = 'golden-test-actor', updated_at = now()
             WHERE id = '75900000-0000-4000-8000-000000000101'
            """)).hasMessageContaining(
                "Golden corpus evidence is immutable after freeze"
            );

        executeSql("""
            UPDATE project_memberships
               SET revoked_at = now(),
                   revoked_by = '75700000-0000-4000-8000-000000000014',
                   revocation_reason = 'Immediate security revocation proof',
                   revision = revision + 1
             WHERE project_id = '75700000-0000-4000-8000-000000000001'
               AND user_id = '75700000-0000-4000-8000-000000000011'
               AND revoked_at IS NULL
            """);
        assertThat(count("""
            SELECT count(*) FROM project_memberships
             WHERE project_id = '75700000-0000-4000-8000-000000000001'
               AND user_id = '75700000-0000-4000-8000-000000000011'
               AND revoked_at IS NOT NULL
               AND revision = 2
            """)).isOne();

        var rejectedVote = annotationRepository.submit(new SubmitVote(
            PROJECT, goldenAssignment.unitId(),
            "75700000-0000-4000-8000-000000000011", false,
            goldenAssignment.aggregateRevision(), "f".repeat(64), "PASS",
            "A revoked Golden participant cannot submit an existing lease",
            "1".repeat(64), "2".repeat(64), UUID.randomUUID(), Instant.now()
        )).block(Duration.ofSeconds(10));
        assertThat(rejectedVote).isNull();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_annotation_votes vote
              JOIN push_quality_annotation_assignments assignment
                ON assignment.id = vote.assignment_id
              JOIN push_quality_annotation_batches batch
                ON batch.id = assignment.batch_id
             WHERE assignment.actor_id =
                   '75700000-0000-4000-8000-000000000011'
               AND assignment.project_id =
                   '75700000-0000-4000-8000-000000000001'
               AND batch.golden_program_id =
                   '75900000-0000-4000-8000-000000000101'
            """)).isZero();

        assertThatThrownBy(() -> executeSql("""
            UPDATE push_quality_golden_programs
               SET status = 'READY_TO_PUBLISH',
                   aggregate_revision = aggregate_revision + 1,
                   updated_by = 'golden-test-actor', updated_at = now()
             WHERE id = '75900000-0000-4000-8000-000000000101'
               AND status = 'LABELING'
            """)).hasMessageContaining(
                "Golden workflow transition requires four current independent human roles"
            );
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_programs
             WHERE id = '75900000-0000-4000-8000-000000000101'
               AND status = 'LABELING' AND aggregate_revision = 7
            """)).isOne();

        executeSql("""
            INSERT INTO project_memberships (
                id, project_id, user_id, granted_by, grant_reason, granted_at
            ) VALUES (
                '76100000-0000-4000-8000-000000000001',
                '75700000-0000-4000-8000-000000000001',
                '75700000-0000-4000-8000-000000000011',
                '75700000-0000-4000-8000-000000000014',
                'Restore independent fixture membership after revoke proof',
                now()
            )
            """);
        assertThat(count("""
            SELECT count(*) FROM project_memberships
             WHERE project_id = '75700000-0000-4000-8000-000000000001'
               AND user_id = '75700000-0000-4000-8000-000000000011'
               AND revoked_at IS NULL
            """)).isOne();

        assertThatThrownBy(() -> executeSql("""
            UPDATE push_quality_annotation_batches
               SET status = 'PUBLISHED',
                   published_dataset_id =
                       '75900000-0000-4000-8000-000000000204',
                   published_revision_id =
                       '75900000-0000-4000-8000-000000000205',
                   aggregate_revision = aggregate_revision + 1,
                   updated_at = now()
             WHERE golden_program_id =
                   '75900000-0000-4000-8000-000000000101'
               AND id = (
                   SELECT min(id) FROM push_quality_annotation_batches
                    WHERE golden_program_id =
                          '75900000-0000-4000-8000-000000000101'
               )
            """)).isInstanceOf(SQLException.class);
    }

    @Test
    void recordsInsufficientClosedWaveAndExpandsEveryEvaluatorTogether()
        throws Exception {
        PushGoldenProgramPort.ProfilePublication profile = repository
            .findPublication(PROJECT, PUBLICATION)
            .block(Duration.ofSeconds(10));
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators = repository
            .listActiveLlmEvaluators(PROJECT, PUBLICATION)
            .collectList().block(Duration.ofSeconds(10));
        assertThat(profile).isNotNull();
        assertThat(evaluators).isNotNull().isNotEmpty();

        UUID programId = UUID.fromString(
            "76100000-0000-4000-8000-000000000401"
        );
        repository.createDraft(command(
            programId,
            UUID.fromString("76100000-0000-4000-8000-000000000402"),
            goldenHash(programId, "draft-key"),
            goldenHash(programId, "draft-request"),
            profile, evaluators, false
        )).block(Duration.ofSeconds(20));
        PushGoldenProgramPort.LabelingProgram started =
            createClosedGoldenQueues(programId);
        assertThat(started).isNotNull();
        assertThat(started.sourceItemCount()).isEqualTo(180);
        assertThat(started.annotationUnitCount())
            .isEqualTo(evaluators.size() * 120);

        executeSql("""
            UPDATE push_quality_annotation_units unit
               SET assignment_state = 'CLAIMED'
              FROM push_quality_annotation_batches batch
             WHERE batch.id = unit.batch_id
               AND batch.golden_program_id =
                   '76100000-0000-4000-8000-000000000401'
               AND unit.assignment_state = 'AVAILABLE'
            """);
        executeSql("""
            UPDATE push_quality_annotation_units unit
               SET assignment_state = 'DOUBLE_SUBMITTED'
              FROM push_quality_annotation_batches batch
             WHERE batch.id = unit.batch_id
               AND batch.golden_program_id =
                   '76100000-0000-4000-8000-000000000401'
               AND unit.assignment_state = 'CLAIMED'
            """);
        executeSql("""
            UPDATE push_quality_annotation_units unit
               SET assignment_state = 'ADJUDICATED'
              FROM push_quality_annotation_batches batch
             WHERE batch.id = unit.batch_id
               AND batch.golden_program_id =
                   '76100000-0000-4000-8000-000000000401'
               AND unit.assignment_state = 'DOUBLE_SUBMITTED'
            """);
        executeSql("""
            UPDATE push_quality_annotation_batches
               SET status = 'READY_TO_PUBLISH',
                   adjudicated_size = selected_size,
                   remaining_labels = 0,
                   aggregate_revision = aggregate_revision + 1,
                   updated_at = now()
             WHERE golden_program_id =
                   '76100000-0000-4000-8000-000000000401'
               AND status = 'LABELING'
            """);

        List<com.svedentsov.qa.pushquality.evaluatorquality.application
            .PushGoldenReadinessPort.Observation> observations =
            readinessRepository.listObservations(PROJECT, programId)
                .collectList().block(Duration.ofSeconds(30));
        assertThat(observations).isNotNull()
            .hasSize(evaluators.size() * 120);
        Map<UUID, com.svedentsov.qa.pushquality.evaluatorquality.application
            .PushGoldenReadinessPort.Observation> heads = observations.stream()
            .collect(Collectors.toMap(
                com.svedentsov.qa.pushquality.evaluatorquality.application
                    .PushGoldenReadinessPort.Observation::planId,
                value -> value,
                (left, ignored) -> left
            ));
        List<com.svedentsov.qa.pushquality.evaluatorquality.application
            .PushGoldenReadinessPort.EvaluatorAssessment> assessments =
            heads.values().stream()
                .sorted(Comparator.comparing(
                    com.svedentsov.qa.pushquality.evaluatorquality.application
                        .PushGoldenReadinessPort.Observation::evaluatorCode
                ))
                .map(head -> {
                    var snapshot = objectMapper.createObjectNode();
                    snapshot.put("schemaVersion",
                        "push-quality-golden-evaluator-readiness-v1");
                    snapshot.put("programId", programId.toString());
                    snapshot.put("projectId", PROJECT.toString());
                    snapshot.put("planId", head.planId().toString());
                    snapshot.put("evaluatorCode", head.evaluatorCode());
                    snapshot.put("batchId", head.batchId().toString());
                    snapshot.put("requiredTarget", 120);
                    snapshot.put("labeledCount", 120);
                    snapshot.put("oraclePositiveCount", 60);
                    snapshot.put("oracleNegativeCount", 60);
                    snapshot.put("minimumSliceCount", 0);
                    snapshot.put("status", "INSUFFICIENT_EVIDENCE");
                    return new com.svedentsov.qa.pushquality.evaluatorquality
                        .application.PushGoldenReadinessPort
                        .EvaluatorAssessment(
                            head.planId(), head.evaluatorCode(),
                            head.planRevision(), head.batchId(),
                            head.batchRevision(), 120, 120, 60, 60, 0,
                            1.0, 1.0, 0.0,
                            "INSUFFICIENT_EVIDENCE",
                            List.of("MANDATORY_SLICE_MINIMUM_NOT_REACHED"),
                            snapshot, goldenHash(
                                programId, "readiness:" + head.planId()
                            )
                        );
                }).toList();

        var assessed = readinessRepository.recordAssessment(
            new com.svedentsov.qa.pushquality.evaluatorquality.application
                .PushGoldenReadinessPort.RecordAssessment(
                    UUID.randomUUID(), PROJECT, programId, 7,
                    CURATOR.toString(), CURATOR,
                    goldenHash(programId, "readiness-key"),
                    goldenHash(programId, "readiness-request"),
                    UUID.randomUUID(),
                    Instant.parse("2026-09-01T01:10:00Z"),
                    120, 180, "EXPAND_BY_60", assessments
                )
        ).block(Duration.ofSeconds(30));
        assertThat(assessed).isNotNull();
        assertThat(assessed.insufficientCount()).isEqualTo(evaluators.size());
        assertThat(assessed.recommendation()).isEqualTo("EXPAND_BY_60");
        assertThat(assessed.aggregateRevision()).isEqualTo(8);

        Instant expansionAt = Instant.now().plusSeconds(60);
        var expanded = readinessRepository.expandWave(
            new com.svedentsov.qa.pushquality.evaluatorquality.application
                .PushGoldenReadinessPort.ExpandWave(
                    UUID.randomUUID(), PROJECT, programId, 8,
                    CURATOR.toString(), CURATOR,
                    goldenHash(programId, "expand-key"),
                    goldenHash(programId, "expand-request"),
                    UUID.randomUUID(),
                    expansionAt
                )
        ).block(Duration.ofSeconds(30));
        assertThat(expanded).isNotNull();
        assertThat(expanded.previousTarget()).isEqualTo(120);
        assertThat(expanded.expandedTarget()).isEqualTo(180);
        assertThat(expanded.addedUnits()).isEqualTo(evaluators.size() * 60);
        assertThat(expanded.aggregateRevision()).isEqualTo(9);
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_annotation_units unit
              JOIN push_quality_annotation_batches batch
                ON batch.id = unit.batch_id
             WHERE batch.golden_program_id =
                   '76100000-0000-4000-8000-000000000401'
            """)).isEqualTo(evaluators.size() * 180);
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_evaluator_plans plan
              JOIN push_quality_annotation_batches batch
                ON batch.id = plan.annotation_batch_id
             WHERE plan.program_id =
                   '76100000-0000-4000-8000-000000000401'
               AND plan.status = 'LABELING'
               AND plan.required_target = 180
               AND batch.status = 'LABELING'
               AND batch.selected_size = 180
               AND batch.adjudicated_size = 120
               AND batch.remaining_labels = 60
            """)).isEqualTo(evaluators.size());
    }

    @Test
    void materializesUnifiedHeldOutRevisionAndPublishesOnlyAfterQaLeadApproval()
        throws Exception {
        PushGoldenProgramPort.ProfilePublication profile = repository
            .findPublication(PROJECT, PUBLICATION)
            .block(Duration.ofSeconds(10));
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators = repository
            .listActiveLlmEvaluators(PROJECT, PUBLICATION)
            .collectList().block(Duration.ofSeconds(10));
        assertThat(profile).isNotNull();
        assertThat(evaluators).isNotNull().isNotEmpty();

        UUID programId = UUID.fromString(
            "76100000-0000-4000-8000-000000000501"
        );
        repository.createDraft(command(
            programId,
            UUID.fromString("76100000-0000-4000-8000-000000000502"),
            goldenHash(programId, "release-draft-key"),
            goldenHash(programId, "release-draft-request"),
            profile, evaluators, false
        )).block(Duration.ofSeconds(20));
        PushGoldenProgramPort.LabelingProgram started =
            createClosedGoldenQueues(programId);
        assertThat(started).isNotNull();
        seedAgreedGoldenVotes(programId);

        List<com.svedentsov.qa.pushquality.evaluatorquality.application
            .PushGoldenReadinessPort.Observation> observations =
            readinessRepository.listObservations(PROJECT, programId)
                .collectList().block(Duration.ofSeconds(30));
        assertThat(observations).isNotNull()
            .hasSize(evaluators.size() * 120)
            .allSatisfy(value -> {
                assertThat(value.assignmentState()).isEqualTo("ADJUDICATED");
                assertThat(value.reviewerALabel()).isNotNull();
                assertThat(value.reviewerBLabel()).isNotNull();
                assertThat(value.finalLabel()).isNotNull();
            });
        Map<UUID, com.svedentsov.qa.pushquality.evaluatorquality.application
            .PushGoldenReadinessPort.Observation> heads = observations.stream()
            .collect(Collectors.toMap(
                com.svedentsov.qa.pushquality.evaluatorquality.application
                    .PushGoldenReadinessPort.Observation::planId,
                value -> value, (left, ignored) -> left
            ));
        List<com.svedentsov.qa.pushquality.evaluatorquality.application
            .PushGoldenReadinessPort.EvaluatorAssessment> assessments =
            heads.values().stream()
                .sorted(Comparator.comparing(
                    com.svedentsov.qa.pushquality.evaluatorquality.application
                        .PushGoldenReadinessPort.Observation::evaluatorCode
                ))
                .map(head -> readyAssessment(programId, head))
                .toList();
        var readiness = readinessRepository.recordAssessment(
            new com.svedentsov.qa.pushquality.evaluatorquality.application
                .PushGoldenReadinessPort.RecordAssessment(
                    UUID.randomUUID(), PROJECT, programId, 7,
                    CURATOR.toString(), CURATOR,
                    goldenHash(programId, "release-readiness-key"),
                    goldenHash(programId, "release-readiness-request"),
                    UUID.randomUUID(),
                    Instant.parse("2026-09-01T02:00:00Z"),
                    120, null, "READY_TO_PUBLISH", assessments
                )
        ).block(Duration.ofSeconds(30));
        assertThat(readiness).isNotNull();
        assertThat(readiness.recommendation()).isEqualTo("READY_TO_PUBLISH");
        assertThat(readiness.aggregateRevision()).isEqualTo(8);

        PushGoldenReleasePort.ReleaseContext releaseContext =
            releaseRepository.findContext(PROJECT, programId)
                .block(Duration.ofSeconds(20));
        assertThat(releaseContext).isNotNull();
        assertThat(releaseContext.participantCount()).isEqualTo(4);
        assertThat(releaseContext.riskDecisionCount())
            .isEqualTo(evaluators.size());
        assertThat(releaseContext.sourceItemCount()).isEqualTo(180);
        assertThat(releaseContext.selectedItemCount()).isEqualTo(120);
        assertThat(releaseContext.pendingNearDuplicateCount()).isZero();
        assertThat(releaseContext.overlapStatus()).isEqualTo("PASS");
        assertThat(releaseContext.contaminationStatus()).isEqualTo("CLEAN");
        assertThat(releaseContext.contaminationAttestationId()).isNotNull();
        assertThat(releaseContext.contaminationAttestationStatus())
            .isEqualTo("CLEAN");

        List<PushGoldenReleasePort.ReleaseSource> releaseSources =
            releaseRepository.listReleaseSources(PROJECT, programId)
                .collectList().block(Duration.ofSeconds(20));
        assertThat(releaseSources).isNotNull().hasSize(120);
        List<PushGoldenReleasePort.MaterializedSource> materialized =
            releaseSources.stream().map(source -> {
                NormalizedContent content = goldenContent(
                    programId, source.ordinal()
                );
                assertThat(PushContentFingerprints.normalizedContentHash(
                    content)).isEqualTo(source.contentSha256());
                assertThat(PushGoldenOverlapFingerprint.normalizedHash(
                    content)).isEqualTo(source.normalizedSha256());
                return new PushGoldenReleasePort.MaterializedSource(
                    source.id(), source.ordinal(), source.sourceKey(),
                    source.contentSha256(), source.normalizedSha256(),
                    source.sliceCodes(), content
                );
            }).toList();
        UUID candidateId = UUID.fromString(
            "76100000-0000-4000-8000-000000000511"
        );
        UUID datasetId = UUID.fromString(
            "76100000-0000-4000-8000-000000000512"
        );
        UUID revisionId = UUID.fromString(
            "76100000-0000-4000-8000-000000000513"
        );
        PushGoldenReleasePort.ReleaseCandidate candidate = releaseRepository
            .materialize(new PushGoldenReleasePort.MaterializeRelease(
                candidateId, datasetId, revisionId,
                UUID.fromString("76100000-0000-4000-8000-000000000514"),
                PROJECT, programId, 8, evaluators.size(),
                CURATOR.toString(), CURATOR,
                goldenHash(programId, "release-materialize-key"),
                goldenHash(programId, "release-materialize-request"),
                UUID.randomUUID(), Instant.parse("2026-09-01T02:01:00Z"),
                materialized
            )).block(Duration.ofSeconds(60));
        assertThat(candidate).isNotNull();
        assertThat(candidate.status()).isEqualTo("PENDING_QA_DECISION");
        assertThat(candidate.itemCount()).isEqualTo(120);
        assertThat(candidate.evaluatorCount()).isEqualTo(evaluators.size());
        assertThat(candidate.programRevision()).isEqualTo(9);
        assertThat(count("""
            SELECT count(*)
              FROM push_evaluator_quality_dataset_revision_evidence
             WHERE id = '76100000-0000-4000-8000-000000000513'
               AND contamination_status = 'UNKNOWN'
            """)).isOne();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_dataset_revision_items item
             WHERE item.revision_id =
                   '76100000-0000-4000-8000-000000000513'
               AND (
                   SELECT count(*) FROM jsonb_object_keys(
                       item.oracle_snapshot -> 'evaluatorExpectations'
                   )
               ) = %d
            """.formatted(evaluators.size()))).isEqualTo(120);

        PushGoldenReleasePort.ReleaseDecision decision = releaseRepository
            .decide(new PushGoldenReleasePort.DecideRelease(
                UUID.fromString("76100000-0000-4000-8000-000000000521"),
                UUID.fromString("76100000-0000-4000-8000-000000000522"),
                UUID.fromString("76100000-0000-4000-8000-000000000523"),
                PROJECT, programId, candidateId, 9, "APPROVED",
                "QA lead approved the complete independent Golden release",
                "READY_TO_PUBLISH", candidate.releaseHash(),
                QA_LEAD.toString(), QA_LEAD,
                goldenHash(programId, "release-decision-key"),
                goldenHash(programId, "release-decision-request"),
                UUID.randomUUID(), Instant.parse("2026-09-01T02:02:00Z")
            )).block(Duration.ofSeconds(30));
        assertThat(decision).isNotNull();
        assertThat(decision.verdict()).isEqualTo("APPROVED");
        assertThat(decision.status()).isEqualTo("PUBLISHED");
        assertThat(decision.programRevision()).isEqualTo(10);
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_programs program
              JOIN push_evaluator_quality_dataset_revision_evidence evidence
                ON evidence.id = program.published_revision_id
               AND evidence.project_id = program.project_id
             WHERE program.id =
                   '76100000-0000-4000-8000-000000000501'
               AND program.status = 'PUBLISHED'
               AND program.published_dataset_id =
                   '76100000-0000-4000-8000-000000000512'
               AND evidence.contamination_status = 'CLEAN'
            """)).isOne();
    }

    private static PushGoldenProgramPort.LabelingProgram
    createClosedGoldenQueues(UUID programId)
        throws Exception {
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators = repository
            .listActiveLlmEvaluators(PROJECT, PUBLICATION)
            .collectList().block(Duration.ofSeconds(10));
        assertThat(evaluators).isNotNull().isNotEmpty();
        assignGoldenParticipants(programId);
        approveGoldenRisks(programId, evaluators);
        PushGoldenProgramPort.RegistryProgram frozen =
            freezeGoldenRegistry(programId);
        assertThat(frozen.status()).isEqualTo("REGISTRY_FROZEN");
        assertThat(frozen.aggregateRevision()).isEqualTo(4L);

        List<PushGoldenCorpusPort.ImportSourceItem> sources = new ArrayList<>();
        for (int ordinal = 1; ordinal <= 180; ordinal++) {
            UUID sourceId = UUID.nameUUIDFromBytes(
                (programId + ":source:" + ordinal)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)
            );
            NormalizedContent content = goldenContent(programId, ordinal);
            sources.add(new PushGoldenCorpusPort.ImportSourceItem(
                sourceId, ordinal, "closed-source-" + ordinal,
                Instant.parse("2026-08-31T19:40:00Z"),
                "pushquality://projects/" + PROJECT + "/golden/"
                    + programId + "/source/" + sourceId,
                PushContentFingerprints.normalizedContentHash(content),
                PushGoldenOverlapFingerprint.normalizedHash(content),
                objectMapper.valueToTree(List.of(
                    "BASE", ordinal <= 60 ? "ORACLE_POSITIVE"
                        : "ORACLE_NEGATIVE"
                )), false
            ));
        }
        PushGoldenCorpusPort.CorpusImportReceipt imported = corpusRepository
            .importCorpus(new PushGoldenCorpusPort.ImportCorpus(
                UUID.randomUUID(), UUID.randomUUID(), programId, PROJECT, 4,
                "closed-golden.csv", goldenHash(programId, "artifact"),
                12_000, Instant.parse("2026-08-31T19:40:00Z"),
                goldenHash(programId, "import-request"),
                goldenHash(programId, "import-key"), CURATOR.toString(),
                UUID.randomUUID(), Instant.parse("2026-08-31T19:41:00Z"),
                objectMapper.valueToTree(Map.of(
                    "schemaVersion", "push-quality-golden-import-manifest-v1",
                    "programId", programId,
                    "rowCount", sources.size()
                )), sources, List.of()
            )).block(Duration.ofSeconds(20));
        assertThat(imported).isNotNull();
        assertThat(imported.programRevision()).isEqualTo(5L);

        PushGoldenCorpusPort.CorpusAttestation attestation = corpusRepository
            .attestCorpus(new PushGoldenCorpusPort.AttestCorpus(
                UUID.randomUUID(), PROJECT, programId, 5, "CLEAN", null,
                "Independent curator confirmed no prior-data overlap",
                objectMapper.valueToTree(Map.of(
                    "reviewedItems", 180,
                    "exactOverlapCount", 0,
                    "normalizedOverlapCount", 0,
                    "pendingNearDuplicateCount", 0
                )), goldenHash(programId, "attestation-request"),
                goldenHash(programId, "attestation-key"),
                CURATOR.toString(), CURATOR, UUID.randomUUID(),
                Instant.parse("2026-08-31T19:42:00Z")
            )).block(Duration.ofSeconds(20));
        assertThat(attestation).isNotNull();
        assertThat(attestation.targetStatus()).isEqualTo("CLEAN");

        PushGoldenCorpusPort.FrozenCorpus frozenCorpus = corpusRepository
            .freezeCorpus(new PushGoldenCorpusPort.FreezeCorpus(
                UUID.randomUUID(), PROJECT, programId, 5,
                goldenHash(programId, "corpus-freeze-request"),
                goldenHash(programId, "corpus-freeze-key"),
                CURATOR.toString(), CURATOR, UUID.randomUUID(),
                Instant.parse("2026-08-31T19:43:00Z")
            )).block(Duration.ofSeconds(20));
        assertThat(frozenCorpus).isNotNull();
        assertThat(frozenCorpus.status()).isEqualTo("CORPUS_FROZEN");
        assertThat(frozenCorpus.programRevision()).isEqualTo(6L);

        PushGoldenProgramPort.LabelingProgram result = repository.startLabeling(
            labelingCommand(
                UUID.nameUUIDFromBytes((programId + ":labeling-event")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                programId, goldenHash(programId, "labeling-key"),
                goldenHash(programId, "labeling-request")
            )
        ).block(Duration.ofSeconds(20));
        assertThat(result).isNotNull();
        return result;
    }

    private static NormalizedContent goldenContent(
        UUID programId,
        int ordinal
    ) {
        String programToken = programId.toString();
        return new NormalizedContent(
            "Golden " + programToken + " title " + ordinal,
            "Independent Golden " + programToken + " description "
                + ordinal,
            ordinal % 2 == 0
                ? "Insight " + programToken + " title " + ordinal : null,
            ordinal % 2 == 0
                ? "Insight " + programToken + " description " + ordinal
                : null
        );
    }

    private static com.svedentsov.qa.pushquality.evaluatorquality.application
        .PushGoldenReadinessPort.EvaluatorAssessment readyAssessment(
            UUID programId,
            com.svedentsov.qa.pushquality.evaluatorquality.application
                .PushGoldenReadinessPort.Observation head
    ) {
        var snapshot = objectMapper.createObjectNode();
        snapshot.put("schemaVersion",
            "push-quality-golden-evaluator-readiness-v1");
        snapshot.put("programId", programId.toString());
        snapshot.put("projectId", PROJECT.toString());
        snapshot.put("planId", head.planId().toString());
        snapshot.put("evaluatorCode", head.evaluatorCode());
        snapshot.put("batchId", head.batchId().toString());
        snapshot.put("requiredTarget", 120);
        snapshot.put("labeledCount", 120);
        snapshot.put("oraclePositiveCount", 60);
        snapshot.put("oracleNegativeCount", 60);
        snapshot.put("minimumSliceCount", 20);
        snapshot.put("status", "READY");
        return new com.svedentsov.qa.pushquality.evaluatorquality.application
            .PushGoldenReadinessPort.EvaluatorAssessment(
                head.planId(), head.evaluatorCode(), head.planRevision(),
                head.batchId(), head.batchRevision(), 120, 120,
                60, 60, 20, 1.0, 1.0, 0.0, "READY", List.of(),
                snapshot, goldenHash(programId, "release-readiness:"
                    + head.planId())
            );
    }

    private static void seedAgreedGoldenVotes(UUID programId)
        throws SQLException {
        executeSql("""
            INSERT INTO push_quality_annotation_assignments (
                id, unit_id, batch_id, project_id, evaluator_code,
                actor_id, assignment_role, status, lease_token_hash,
                aggregate_revision, claimed_at, lease_expires_at,
                submitted_at, attempt, created_at, updated_at
            )
            SELECT gen_random_uuid(), unit.id, unit.batch_id,
                   unit.project_id, unit.evaluator_code,
                   actor.actor_id, actor.role, 'CLAIMED',
                   repeat('a', 64), 1, now(), now() + interval '15 minutes',
                   NULL, 1, now(), now()
              FROM push_quality_annotation_units unit
              JOIN push_quality_annotation_batches batch
                ON batch.id = unit.batch_id
             CROSS JOIN (VALUES
                 ('75700000-0000-4000-8000-000000000011', 'REVIEWER_A'),
                 ('75700000-0000-4000-8000-000000000012', 'REVIEWER_B')
             ) actor(actor_id, role)
             WHERE batch.golden_program_id = '%s'
            """.formatted(programId));
        executeSql("""
            INSERT INTO push_quality_annotation_votes (
                id, assignment_id, unit_id, batch_id, project_id,
                evaluator_code, reviewer_id, reviewer_role,
                vote_revision, label, rationale, correction_of, submitted_at
            )
            SELECT gen_random_uuid(), assignment.id, assignment.unit_id,
                   assignment.batch_id, assignment.project_id,
                   assignment.evaluator_code, assignment.actor_id,
                   assignment.assignment_role, 1,
                   CASE WHEN unit.ordinal <= 60 THEN 'PASS' ELSE 'FAIL' END,
                   'Independent blind fixture label', NULL, now()
              FROM push_quality_annotation_assignments assignment
              JOIN push_quality_annotation_units unit
                ON unit.id = assignment.unit_id
              JOIN push_quality_annotation_batches batch
                ON batch.id = assignment.batch_id
             WHERE batch.golden_program_id = '%s'
               AND assignment.assignment_role IN (
                   'REVIEWER_A', 'REVIEWER_B'
               )
            """.formatted(programId));
        executeSql("""
            UPDATE push_quality_annotation_assignments assignment
               SET status = 'SUBMITTED', submitted_at = now(),
                   aggregate_revision = assignment.aggregate_revision + 1,
                   updated_at = now()
              FROM push_quality_annotation_batches batch
             WHERE batch.id = assignment.batch_id
               AND batch.golden_program_id = '%s'
               AND assignment.status = 'CLAIMED'
            """.formatted(programId));
        executeSql("""
            UPDATE push_quality_annotation_units unit
               SET assignment_state = 'CLAIMED'
              FROM push_quality_annotation_batches batch
             WHERE batch.id = unit.batch_id
               AND batch.golden_program_id = '%s'
               AND unit.assignment_state = 'AVAILABLE'
            """.formatted(programId));
        executeSql("""
            UPDATE push_quality_annotation_units unit
               SET assignment_state = 'DOUBLE_SUBMITTED'
              FROM push_quality_annotation_batches batch
             WHERE batch.id = unit.batch_id
               AND batch.golden_program_id = '%s'
               AND unit.assignment_state = 'CLAIMED'
            """.formatted(programId));
        executeSql("""
            UPDATE push_quality_annotation_units unit
               SET assignment_state = 'ADJUDICATED'
              FROM push_quality_annotation_batches batch
             WHERE batch.id = unit.batch_id
               AND batch.golden_program_id = '%s'
               AND unit.assignment_state = 'DOUBLE_SUBMITTED'
            """.formatted(programId));
        executeSql("""
            UPDATE push_quality_annotation_batches
               SET status = 'READY_TO_PUBLISH',
                   adjudicated_size = selected_size,
                   remaining_labels = 0,
                   aggregate_revision = aggregate_revision + 1,
                   updated_at = now()
             WHERE golden_program_id = '%s'
               AND status = 'LABELING'
            """.formatted(programId));
    }

    private static PushGoldenProgramPort.ParticipantConfiguration
    assignGoldenParticipants(UUID programId) throws Exception {
        List<PushGoldenProgramPort.RegistryParticipant> participants = List.of(
            registryParticipant(REVIEWER_A, "REVIEWER_A"),
            registryParticipant(REVIEWER_B, "REVIEWER_B"),
            registryParticipant(ADJUDICATOR, "ADJUDICATOR"),
            registryParticipant(QA_LEAD, "QA_LEAD")
        );
        PushGoldenProgramPort.ParticipantConfiguration result = repository
            .assignParticipants(new PushGoldenProgramPort.AssignParticipants(
                UUID.randomUUID(), PROJECT, programId, 1,
                CURATOR.toString(), CURATOR,
                goldenHash(programId, "participants-key"),
                goldenHash(programId, "participants-request"),
                UUID.randomUUID(),
                Instant.parse("2026-08-31T19:11:00Z"), participants
            )).block(Duration.ofSeconds(20));
        assertThat(result).isNotNull();
        assertThat(result.participantCount()).isEqualTo(4);
        assertThat(result.aggregateRevision()).isEqualTo(2L);
        return result;
    }

    private static PushGoldenProgramPort.RegistryParticipant
    registryParticipant(UUID userId, String role) throws Exception {
        return new PushGoldenProgramPort.RegistryParticipant(
            UUID.randomUUID(), membershipId(userId), userId, role,
            "Independent human assigned for " + role
        );
    }

    private static PushGoldenProgramPort.RiskConfiguration approveGoldenRisks(
        UUID programId,
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators
    ) {
        List<PushGoldenProgramPort.RegistryRiskDecision> decisions = evaluators
            .stream()
            .sorted(Comparator.comparing(
                PushGoldenProgramPort.EvaluatorCandidate::evaluatorCode
            ))
            .map(evaluator -> new PushGoldenProgramPort.RegistryRiskDecision(
                evaluator.evaluatorCode(), "BALANCED",
                "QA lead accepted the system recommendation"
            ))
            .toList();
        PushGoldenProgramPort.RiskConfiguration result = repository
            .approveRiskDecisions(
                new PushGoldenProgramPort.ApproveRiskDecisions(
                    UUID.randomUUID(), PROJECT, programId, 2,
                    QA_LEAD.toString(), QA_LEAD,
                    goldenHash(programId, "risk-key"),
                    goldenHash(programId, "risk-request"),
                    UUID.randomUUID(),
                    Instant.parse("2026-08-31T19:12:00Z"), decisions
                )
            ).block(Duration.ofSeconds(20));
        assertThat(result).isNotNull();
        assertThat(result.riskDecisionCount()).isEqualTo(evaluators.size());
        assertThat(result.aggregateRevision()).isEqualTo(3L);
        return result;
    }

    private static PushGoldenProgramPort.RegistryProgram freezeGoldenRegistry(
        UUID programId
    ) {
        PushGoldenProgramPort.RegistryProgram result = repository
            .freezeRegistry(freezeGoldenRegistryCommand(programId))
            .block(Duration.ofSeconds(20));
        assertThat(result).isNotNull();
        return result;
    }

    private static PushGoldenProgramPort.FreezeRegistry
    freezeGoldenRegistryCommand(UUID programId) {
        return new PushGoldenProgramPort.FreezeRegistry(
            UUID.randomUUID(), PROJECT, programId, 3,
            CURATOR.toString(), CURATOR,
            goldenHash(programId, "freeze-key"),
            goldenHash(programId, "freeze-request"),
            UUID.randomUUID(), Instant.parse("2026-08-31T19:13:00Z"),
            Instant.parse("2026-08-31T19:30:00Z")
        );
    }

    private static String goldenHash(UUID programId, String purpose) {
        return PushEvaluatorQualityPolicyService.sha256Text(
            programId + ":" + purpose
        );
    }

    private static PushGoldenProgramPort.StartLabeling labelingCommand(
        UUID eventId,
        UUID programId,
        String idempotencyKeyHash,
        String requestFingerprint
    ) {
        return new PushGoldenProgramPort.StartLabeling(
            eventId, PROJECT, programId, 6,
            CURATOR.toString(), CURATOR,
            idempotencyKeyHash, requestFingerprint,
            UUID.fromString("75900000-0000-4000-8000-000000000108"),
            Instant.parse("2026-08-31T19:45:00Z")
        );
    }

    private static String programEventInsert(
        String eventId,
        int revision,
        String eventType,
        String fromStatus,
        String toStatus
    ) {
        return """
            WITH snapshot(value) AS (
                SELECT jsonb_build_object(
                    'schemaVersion', 'golden-program-event-v1',
                    'eventType', '%s',
                    'programId', '75900000-0000-4000-8000-000000000101'
                )
            )
            INSERT INTO push_quality_golden_program_events (
                id, program_id, project_id, aggregate_revision,
                event_type, from_status, to_status, event_snapshot,
                event_hash, actor_id, correlation_id, occurred_at
            )
            SELECT '%s', '75900000-0000-4000-8000-000000000101',
                   '75700000-0000-4000-8000-000000000001', %d,
                   '%s', '%s', '%s', snapshot.value,
                   encode(digest(convert_to(
                       snapshot.value::TEXT, 'UTF8'
                   ), 'sha256'), 'hex'),
                   '75700000-0000-4000-8000-000000000015',
                   gen_random_uuid(), now()
              FROM snapshot
            """.formatted(
                eventType, eventId, revision, eventType, fromStatus, toStatus
            );
    }

    private static String goldenAssignmentInsert(
        String assignmentId,
        String actorId,
        String role
    ) {
        return """
            INSERT INTO push_quality_annotation_assignments (
                id, unit_id, batch_id, project_id, evaluator_code,
                actor_id, assignment_role, status, lease_token_hash,
                aggregate_revision, claimed_at, lease_expires_at, attempt,
                created_at, updated_at
            )
            SELECT '%s', unit.id, unit.batch_id, unit.project_id,
                   unit.evaluator_code, '%s', '%s', 'CLAIMED',
                   repeat('c', 64), 1, now(), now() + interval '15 minutes',
                   1, now(), now()
              FROM push_quality_annotation_units unit
              JOIN push_quality_annotation_batches batch
                ON batch.id = unit.batch_id
             WHERE batch.golden_program_id =
                   '75900000-0000-4000-8000-000000000101'
               AND unit.ordinal = 1
             ORDER BY unit.evaluator_code
             LIMIT 1
            """.formatted(assignmentId, actorId, role);
    }

    private static String batchIdForFirstPlan(UUID programId)
        throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             java.sql.PreparedStatement query = connection.prepareStatement("""
                 SELECT batch.id::TEXT
                   FROM push_quality_annotation_batches batch
                  WHERE batch.golden_program_id = ?
                  ORDER BY batch.evaluator_code
                  LIMIT 1
                 """)) {
            query.setObject(1, programId);
            try (ResultSet result = query.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1);
            }
        }
    }

    private static void executeSql(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private static void seedAuthoritativeProjectFixture() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.executeUpdate("""
                INSERT INTO iam_users (
                    id, account_type, identity_source, username,
                    normalized_username, display_name, password_hash,
                    status, interactive_login_allowed
                ) VALUES
                    ('75700000-0000-4000-8000-000000000011',
                     'HUMAN', 'LOCAL', 'golden-annotator-one',
                     'golden-annotator-one', 'Golden Annotator One',
                     '{noop}golden-one', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000012',
                     'HUMAN', 'LOCAL', 'golden-annotator-two',
                     'golden-annotator-two', 'Golden Annotator Two',
                     '{noop}golden-two', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000013',
                     'HUMAN', 'LOCAL', 'golden-adjudicator',
                     'golden-adjudicator', 'Golden Adjudicator',
                     '{noop}golden-three', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000014',
                     'HUMAN', 'LOCAL', 'golden-qa-lead',
                     'golden-qa-lead', 'Golden QA Lead',
                     '{noop}golden-four', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000015',
                     'HUMAN', 'LOCAL', 'golden-curator',
                     'golden-curator', 'Golden Curator',
                     '{noop}golden-curator', 'ACTIVE', TRUE)
                """);
            statement.executeUpdate("""
                INSERT INTO iam_users (
                    id, account_type, identity_source, username,
                    normalized_username, display_name, password_hash,
                    status, interactive_login_allowed
                ) VALUES
                    ('75700000-0000-4000-8000-000000000021',
                     'HUMAN', 'LOCAL', 'golden-multi-role',
                     'golden-multi-role', 'Golden Multi Role',
                     '{noop}golden-multi', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000022',
                     'HUMAN', 'LOCAL', 'golden-no-role-one',
                     'golden-no-role-one', 'Golden No Role One',
                     '{noop}golden-none-one', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000023',
                     'HUMAN', 'LOCAL', 'golden-no-role-two',
                     'golden-no-role-two', 'Golden No Role Two',
                     '{noop}golden-none-two', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000024',
                     'HUMAN', 'LOCAL', 'golden-no-role-three',
                     'golden-no-role-three', 'Golden No Role Three',
                     '{noop}golden-none-three', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000025',
                     'HUMAN', 'LOCAL', 'golden-no-role-main',
                     'golden-no-role-main', 'Golden No Role Main',
                     '{noop}golden-none-main', 'ACTIVE', TRUE)
                """);
            statement.executeUpdate("""
                INSERT INTO iam_user_roles (user_id, role_id, reason)
                SELECT actor.id, role.id, 'V757 clean repository fixture'
                  FROM iam_users actor
            CROSS JOIN iam_roles role
                 WHERE actor.id IN (
                     '75700000-0000-4000-8000-000000000011',
                     '75700000-0000-4000-8000-000000000012',
                     '75700000-0000-4000-8000-000000000013',
                     '75700000-0000-4000-8000-000000000014'
                 )
                   AND role.code = 'ADMIN'
                """);
            statement.executeUpdate("""
                INSERT INTO iam_user_roles (user_id, role_id, reason)
                SELECT actor.id, role.id, 'V758 powerless USER fixture'
                  FROM iam_users actor
            CROSS JOIN iam_roles role
                 WHERE actor.id IN (
                     '75700000-0000-4000-8000-000000000021',
                     '75700000-0000-4000-8000-000000000022',
                     '75700000-0000-4000-8000-000000000023',
                     '75700000-0000-4000-8000-000000000024',
                     '75700000-0000-4000-8000-000000000025',
                     '75700000-0000-4000-8000-000000000015'
                 )
                   AND role.code = 'USER'
                """);
            statement.executeUpdate("""
                INSERT INTO test_case_projects (id, name, status, created_by)
                VALUES (
                    '75700000-0000-4000-8000-000000000001',
                    'All LLM Golden program', 'ACTIVE', 'golden-test'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO test_case_projects (id, name, status, created_by)
                VALUES (
                    '75700000-0000-4000-8000-000000000002',
                    'Golden role matching negative', 'ACTIVE', 'golden-test'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO project_memberships (
                    project_id, user_id, granted_by, grant_reason
                )
                SELECT '75700000-0000-4000-8000-000000000001', actor.id,
                       '75700000-0000-4000-8000-000000000011',
                       'V757 clean repository fixture'
                  FROM iam_users actor
                 WHERE actor.id IN (
                     '75700000-0000-4000-8000-000000000011',
                     '75700000-0000-4000-8000-000000000012',
                     '75700000-0000-4000-8000-000000000013',
                     '75700000-0000-4000-8000-000000000014',
                     '75700000-0000-4000-8000-000000000015'
                 )
                """);
            statement.executeUpdate("""
                INSERT INTO project_memberships (
                    project_id, user_id, granted_by, grant_reason
                )
                SELECT '75700000-0000-4000-8000-000000000002', actor.id,
                       '75700000-0000-4000-8000-000000000021',
                       'V758 distinct-role negative fixture'
                  FROM iam_users actor
                 WHERE actor.id IN (
                     '75700000-0000-4000-8000-000000000021',
                     '75700000-0000-4000-8000-000000000022',
                     '75700000-0000-4000-8000-000000000023',
                     '75700000-0000-4000-8000-000000000024'
                 )
                """);
            statement.executeUpdate("""
                INSERT INTO project_memberships (
                    project_id, user_id, granted_by, grant_reason
                ) VALUES (
                    '75700000-0000-4000-8000-000000000001',
                    '75700000-0000-4000-8000-000000000025',
                    '75700000-0000-4000-8000-000000000011',
                    'V758 permission negative fixture'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO iam_user_permissions (
                    user_id, permission_id, assigned_by, reason
                )
                SELECT '75700000-0000-4000-8000-000000000015',
                       permission.id,
                       '75700000-0000-4000-8000-000000000015',
                       'V761 independent Golden curator fixture'
                  FROM iam_permissions permission
                 WHERE permission.code = 'PUSH_QUALITY_GOLDEN_CURATE'
                """);
            statement.executeUpdate("""
                INSERT INTO iam_user_permissions (
                    user_id, permission_id, assigned_by, reason
                )
                SELECT '75700000-0000-4000-8000-000000000021',
                       permission.id,
                       '75700000-0000-4000-8000-000000000021',
                       'V758 one multi-role user fixture'
                  FROM iam_permissions permission
                 WHERE permission.code IN (
                     'PUSH_QUALITY_ANNOTATE',
                     'PUSH_QUALITY_ADJUDICATE',
                     'PUSH_QUALITY_EVALUATOR_APPROVE',
                     'PUSH_QUALITY_GOLDEN_CURATE'
                 )
                """);
            statement.executeUpdate("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '75700000-0000-4000-8000-000000000003',
                    '75700000-0000-4000-8000-000000000001',
                    'All LLM Golden profile', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}', '{}',
                    repeat('a', 64), 'golden-test'
                )
                """);
            statement.executeUpdate("""
                WITH binding_snapshot AS MATERIALIZED (
                    SELECT jsonb_agg(
                               jsonb_build_object(
                                   'evaluatorCode', definition.evaluator_code,
                                   'evaluatorVersionId', version.id,
                                   'evaluatorVersion', version.version_number,
                                   'definitionDigest', version.content_digest,
                                   'executionConfiguration',
                                       version.runtime_configuration_json
                               ) ORDER BY definition.evaluator_code
                           ) AS bindings
                      FROM push_evaluator_template_definitions definition
                      JOIN push_evaluator_template_versions version
                        ON version.id = definition.production_version_id
                       AND version.evaluator_code = definition.evaluator_code
                     WHERE definition.lifecycle_state = 'ACTIVE'
                )
                INSERT INTO push_evaluator_profile_publications (
                    id, project_id, profile_id, profile_version,
                    publication_version, evaluator_bindings_json,
                    execution_plan_digest, published_by, published_at
                )
                SELECT '75700000-0000-4000-8000-000000000004',
                       '75700000-0000-4000-8000-000000000001',
                       '75700000-0000-4000-8000-000000000003', 1,
                       'push-evaluator-profile-v1-publication-v1', bindings,
                       repeat('b', 64), 'golden-test', now()
                  FROM binding_snapshot
                """);
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_policy_versions (
                    id, project_id, evaluator_code, version_number,
                    status, task_type, risk_mode, primary_metric,
                    policy_json, content_hash, author_id,
                    created_at, published_at
                )
                SELECT md5('v758-policy:' || definition.evaluator_code)::UUID,
                       '75700000-0000-4000-8000-000000000001',
                       definition.evaluator_code, 1, 'PUBLISHED',
                       'BINARY', 'BALANCED', 'F1', '{}'::JSONB,
                       encode(digest(convert_to(
                           'v758-policy:' || definition.evaluator_code,
                           'UTF8'
                       ), 'sha256'), 'hex'),
                       'golden-test', now(), now()
                  FROM push_evaluator_template_definitions definition
                  JOIN push_evaluator_template_versions current_version
                    ON current_version.id = definition.current_version_id
                   AND current_version.evaluator_code = definition.evaluator_code
                 WHERE definition.lifecycle_state = 'ACTIVE'
                   AND current_version.runtime_configuration_json
                       ->> 'mechanism' = 'LLM'
                """);
            connection.commit();
            connection.setAutoCommit(true);
        }
    }

    private static String catalogDigest(
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators
    ) {
        String canonical = evaluators.stream()
            .sorted(Comparator.comparing(
                PushGoldenProgramPort.EvaluatorCandidate::evaluatorCode
            ))
            .map(value -> value.evaluatorCode() + ":"
                + catalogValue(value.productionVersionId()) + ":"
                + catalogValue(value.productionVersionNumber()) + ":"
                + catalogValue(value.contentDigest()) + ":"
                + catalogValue(value.promptDigest()))
            .collect(Collectors.joining("|"));
        return PushEvaluatorQualityPolicyService.sha256Text(canonical);
    }

    private static PushGoldenProgramPort.CreateDraft command(
        UUID programId,
        UUID eventId,
        String idempotencyKeyHash,
        String requestFingerprint,
        PushGoldenProgramPort.ProfilePublication profile,
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators,
        boolean corruptLastPlan
    ) {
        List<PushGoldenProgramPort.DraftEvaluatorPlan> plans =
            new ArrayList<>();
        List<PushGoldenProgramPort.EvaluatorCandidate> sorted = evaluators
            .stream().sorted(Comparator.comparing(
                PushGoldenProgramPort.EvaluatorCandidate::evaluatorCode
            )).toList();
        for (int index = 0; index < sorted.size(); index++) {
            PushGoldenProgramPort.EvaluatorCandidate evaluator =
                sorted.get(index);
            UUID versionId = corruptLastPlan && index == sorted.size() - 1
                ? UUID.randomUUID() : evaluator.productionVersionId();
            plans.add(new PushGoldenProgramPort.DraftEvaluatorPlan(
                UUID.randomUUID(), evaluator.evaluatorCode(), versionId,
                evaluator.productionVersionNumber(), evaluator.contentDigest(),
                evaluator.promptDigest(), evaluator.profileBinding(),
                "BALANCED", evaluator.publishedPolicyVersionId(),
                120, 120, 600
            ));
        }
        return new PushGoldenProgramPort.CreateDraft(
            programId, eventId, PROJECT, profile,
            catalogDigest(evaluators), requestFingerprint,
            idempotencyKeyHash, CURATOR.toString(), UUID.randomUUID(),
            Instant.parse("2026-08-31T19:10:00Z"),
            60, 60, 60, 20, 0.80, 0.05, plans
        );
    }

    private static int count(String sql) throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private static UUID membershipId(UUID userId) throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                 SELECT id FROM project_memberships
                  WHERE project_id = ? AND user_id = ? AND revoked_at IS NULL
                 """)) {
            statement.setObject(1, PROJECT);
            statement.setObject(2, userId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getObject(1, UUID.class);
            }
        }
    }

    private static String participantInsert(
        String participantId,
        UUID programId,
        UUID membershipId,
        UUID participantIdValue,
        String role,
        UUID assignedBy
    ) {
        return """
            INSERT INTO push_quality_golden_program_participants (
                id, program_id, project_id, membership_id,
                participant_user_id, participant_role, assigned_by,
                assignment_reason, assigned_at
            ) VALUES (
                '%s', '%s', '75700000-0000-4000-8000-000000000001',
                '%s', '%s', '%s', '%s', 'V758 freeze proof', now()
            )
            """.formatted(
                participantId, programId, membershipId,
                participantIdValue, role, assignedBy
            );
    }

    private static String catalogValue(Object value) {
        return value == null ? "MISSING" : value.toString();
    }

    private static CatalogSnapshot readCatalogSnapshot() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT (
                            SELECT jsonb_array_length(
                                       publication.evaluator_bindings_json
                                   )
                              FROM push_evaluator_profile_publications publication
                             WHERE publication.id =
                                   '75700000-0000-4000-8000-000000000004'
                        )::INTEGER AS binding_count,
                        count(*)::INTEGER AS llm_count,
                        encode(digest(convert_to(string_agg(
                            definition.evaluator_code || ':'
                            || COALESCE(production.id::TEXT, 'MISSING') || ':'
                            || COALESCE(
                                   production.version_number::TEXT, 'MISSING'
                               ) || ':'
                            || COALESCE(
                                   production.content_digest, 'MISSING'
                               ) || ':'
                            || COALESCE(
                                   production.prompt_digest, 'MISSING'
                               ),
                            '|' ORDER BY definition.evaluator_code
                        ), 'UTF8'), 'sha256'), 'hex') AS catalog_digest
                   FROM push_evaluator_template_definitions definition
                   JOIN push_evaluator_template_versions current_version
                     ON current_version.id = definition.current_version_id
                    AND current_version.evaluator_code =
                        definition.evaluator_code
              LEFT JOIN push_evaluator_template_versions production
                     ON production.id = definition.production_version_id
                    AND production.evaluator_code = definition.evaluator_code
                  WHERE definition.lifecycle_state = 'ACTIVE'
                    AND current_version.runtime_configuration_json
                        ->> 'mechanism' = 'LLM'
                 """)) {
            assertThat(result.next()).isTrue();
            return new CatalogSnapshot(
                result.getInt("binding_count"),
                result.getInt("llm_count"),
                result.getString("catalog_digest")
            );
        }
    }

    private record CatalogSnapshot(
        int totalBindingCount,
        int llmEvaluatorCount,
        String llmCatalogDigest
    ) {
    }
}
