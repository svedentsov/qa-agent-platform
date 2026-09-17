package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationStartService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.EvaluatorVersionSelection;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ExactSingleEvaluatorLaunchRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.RunStatus;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushDatasetTestRunRepository;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartRequest;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPilotPort.CreatePilot;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPilotPort.SlotSeed;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityProjectionPort.ClaimedEvent;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityProjectionPort.ProjectionContext;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityProjectionPort.RawItem;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityStatistics;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityStatistics.BinaryObservation;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityStatistics.PredictedClass;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.*;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationService;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.*;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushEvaluatorQualityPilotRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushEvaluatorQualityProjectionRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushQualityAnnotationRepository;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.sql.*;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RUNTIME_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("push-quality-postgres")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PostgresPushQualityAnnotationRepositoryPostgresTest {

    private static final UUID PROJECT = uuid(1);
    private static final UUID POLICY = uuid(2);
    private static final UUID PROFILE = uuid(3);
    private static final UUID RUN = uuid(4);
    private static final UUID ROW = uuid(5);
    private static final UUID ORIGIN = uuid(6);
    private static final UUID BATCH = uuid(7);
    private static final UUID PILOT = uuid(70);
    private static final UUID LOAD_PILOT = uuid(76);
    private static final UUID SCREENING_PUBLICATION = uuid(52);
    private static final Instant NOW = Instant.parse("2026-08-30T10:00:00Z");
    private static final String EVALUATOR = "TOV_CULTURAL_REFERENCE_CLARITY";
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    ).withDatabaseName("qa_evaluator_quality_annotation")
        .withUsername("qa").withPassword("qa");

    private static PostgresPushQualityAnnotationRepository repository;
    private static PostgresPushEvaluatorQualityPilotRepository pilotRepository;
    private static PostgresPushEvaluatorQualityProjectionRepository
        projectionRepository;
    private static ObjectMapper mapper;
    private static EvaluatorVersionRef baselineVersion;
    private static EvaluatorVersionRef candidateVersion;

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
        candidateVersion = loadCandidateVersion();
        baselineVersion = loadBaselineVersion(candidateVersion.versionId());
        seedSourceRun();
        seedReadyPilot(PILOT, uuid(73), uuid(74), 1, 75200);
        seedReadyPilot(LOAD_PILOT, uuid(77), uuid(78), 256, 75300);
        ConnectionFactory factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName()
        );
        DatabaseClient database = DatabaseClient.create(factory);
        R2dbcTransactionManager transactions =
            new R2dbcTransactionManager(factory);
        mapper = new ObjectMapper().findAndRegisterModules();
        repository = new PostgresPushQualityAnnotationRepository(
            database, transactions, mapper
        );
        pilotRepository = new PostgresPushEvaluatorQualityPilotRepository(
            database, transactions, mapper
        );
        projectionRepository =
            new PostgresPushEvaluatorQualityProjectionRepository(
                database, mapper, transactions
            );
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    @Order(1)
    void enforcesBlindDoubleReviewDistinctAdjudicationAndImmutablePublication()
        throws SQLException {
        var created = repository.create(new CreateBatch(
            BATCH, PROJECT, EVALUATOR, PILOT,
            "retention-v1", NOW.plusSeconds(86_400), "batch-owner",
            "1".repeat(64),
            "2".repeat(64), uuid(20), NOW
        )).block();
        assertThat(created).isNotNull();
        assertThat(created.status()).isEqualTo(AnnotationBatchStatus.DRAFT);
        assertThat(created.pilotSnapshotId()).isEqualTo(PILOT);
        assertThat(created.pilotHash()).isEqualTo(hash(75209));
        assertThat(created.retentionHoldActive()).isTrue();

        List<FrameUnit> frame = repository.loadFrame(PROJECT, RUN).collectList().block();
        assertThat(frame).hasSize(1);
        FrameUnit source = frame.getFirst();
        var frozen = screenAndSample(
            BATCH, source, uuid(53), 73001L, 3, NOW.plusSeconds(1)
        );
        assertThat(frozen).isNotNull();
        assertThat(frozen.status()).isEqualTo(AnnotationBatchStatus.LABELING);
        assertThat(frozen.selectedSize()).isOne();

        var abandoned = repository.claim(new ClaimAssignment(
            PROJECT, BATCH, "reviewer-expired", false, "7".repeat(64),
            Duration.ofSeconds(1), NOW.plusSeconds(2)
        )).block();
        assertThat(abandoned).isNotNull();
        assertThat(abandoned.role()).isEqualTo(AnnotationRole.REVIEWER_A);

        var a = claim("reviewer-a", false, "8", NOW.plusSeconds(4));
        assertThat(a.role()).isEqualTo(AnnotationRole.REVIEWER_A);
        assertThat(expiredAssignmentCount()).isOne();
        assertThat(a.toString()).doesNotContain("prediction", "vote", "oracle");
        var voteA = submit(
            a, "reviewer-a", false, "PASS", "Reviewer A rationale",
            "8", "9", NOW.plusSeconds(5)
        );
        assertThat(voteA.unitState()).isEqualTo("CLAIMED");
        assertThat(submit(
            a, "reviewer-a", false, "PASS", "Reviewer A rationale",
            "8", "9", NOW.plusSeconds(6)
        ).voteId()).isEqualTo(voteA.voteId());

        var b = claim("reviewer-b", false, "a", NOW.plusSeconds(7));
        assertThat(b.role()).isEqualTo(AnnotationRole.REVIEWER_B);
        var voteB = submit(
            b, "reviewer-b", false, "FAIL", "Reviewer B rationale",
            "a", "b", NOW.plusSeconds(8)
        );
        assertThat(voteB.unitState()).isEqualTo("DISAGREEMENT");
        assertThat(voteB.batchStatus()).isEqualTo(AnnotationBatchStatus.ADJUDICATING);
        assertThat(repository.primaryVotesForAdjudication(
            PROJECT, a.unitId(), a.assignmentId(), "reviewer-a",
            NOW.plusSeconds(9)
        ).collectList().block()).isEmpty();

        assertThat(claim("reviewer-a", true, "c", NOW.plusSeconds(9))).isNull();
        var adjudicator = claim("reviewer-c", true, "d", NOW.plusSeconds(10));
        assertThat(adjudicator.role()).isEqualTo(AnnotationRole.ADJUDICATOR);
        var primaryVotes = repository.primaryVotesForAdjudication(
            PROJECT, adjudicator.unitId(), adjudicator.assignmentId(),
            "reviewer-c", NOW.plusSeconds(10)
        ).collectList().block();
        assertThat(primaryVotes).isNotNull().hasSize(2);
        assertThat(primaryVotes)
            .extracting(value -> value.role())
            .containsExactly(AnnotationRole.REVIEWER_A, AnnotationRole.REVIEWER_B);
        assertThat(primaryVotes)
            .extracting(value -> value.label())
            .containsExactly("PASS", "FAIL");
        assertThat(primaryVotes)
            .extracting(value -> value.rationale())
            .containsExactly("Reviewer A rationale", "Reviewer B rationale");
        assertThat(primaryVotes)
            .extracting(value -> value.submittedAt())
            .containsExactly(NOW.plusSeconds(5), NOW.plusSeconds(8));
        assertThat(repository.primaryVotesForAdjudication(
            PROJECT, adjudicator.unitId(), adjudicator.assignmentId(),
            "reviewer-c", adjudicator.leaseExpiresAt()
        ).collectList().block()).isEmpty();
        var finalVote = submit(
            adjudicator, "reviewer-c", true, "PASS",
            "Independent adjudication", "d", "e", NOW.plusSeconds(11)
        );
        assertThat(finalVote.unitState()).isEqualTo("ADJUDICATED");
        assertThat(finalVote.batchStatus())
            .isEqualTo(AnnotationBatchStatus.READY_TO_PUBLISH);

        var publishable = repository.publishableUnits(PROJECT, BATCH)
            .collectList().block();
        assertThat(publishable).hasSize(1);
        assertThat(publishable.getFirst().label()).isEqualTo("PASS");
        var published = repository.publish(new PublishRevision(
            PROJECT, BATCH, uuid(30), uuid(31),
            List.of(new MaterializedItem(
                publishable.getFirst().unitId(), "Pilot row", "Title", "Body", "PASS"
            )), "f".repeat(64), "batch-owner", "0".repeat(64),
            "1".repeat(64), uuid(32), NOW.plusSeconds(12)
        )).block();
        assertThat(published).isNotNull();
        assertThat(published.status()).isEqualTo(AnnotationBatchStatus.PUBLISHED);
        assertThat(voteCount()).isEqualTo(3);
        assertThat(distinctReviewerCount()).isEqualTo(3);
        assertThat(revisionItemLabel()).isEqualTo("ADJUDICATED");
        assertPublishedUnitReplaysIntoWeightedProjection(
            publishable.getFirst().unitId()
        );

        UUID correctionBatch = uuid(40);
        var correction = repository.createCorrection(new CreateCorrection(
            correctionBatch, PROJECT, BATCH, PILOT,
            "Correct disclosed disagreement with a new blind batch",
            "batch-owner", "2".repeat(64), "3".repeat(64),
            uuid(41), NOW.plusSeconds(13)
        )).block();
        assertThat(correction).isNotNull();
        assertThat(correction.correctionOfBatchId()).isEqualTo(BATCH);
        assertThat(correction.correctionOfDatasetId()).isEqualTo(uuid(30));
        assertThat(correction.correctionOfRevisionId()).isEqualTo(uuid(31));

        var correctionFrozen = screenAndSample(
            correctionBatch, source, uuid(54), 73002L, 4,
            NOW.plusSeconds(14)
        );
        assertThat(correctionFrozen).isNotNull();
        assertThat(correctionFrozen.status()).isEqualTo(AnnotationBatchStatus.LABELING);

        var correctionA = claim(
            correctionBatch, "correction-reviewer-a", false, "b",
            NOW.plusSeconds(15)
        );
        submit(
            correctionA, "correction-reviewer-a", false, "PASS",
            "Correction reviewer A rationale", "b", "5",
            NOW.plusSeconds(16)
        );
        var correctionB = claim(
            correctionBatch, "correction-reviewer-b", false, "c",
            NOW.plusSeconds(17)
        );
        var correctionVote = submit(
            correctionB, "correction-reviewer-b", false, "PASS",
            "Correction reviewer B rationale", "c", "6",
            NOW.plusSeconds(18)
        );
        assertThat(correctionVote.batchStatus())
            .isEqualTo(AnnotationBatchStatus.READY_TO_PUBLISH);

        var correctedItems = repository.publishableUnits(PROJECT, correctionBatch)
            .collectList().block();
        assertThat(correctedItems).hasSize(1);
        var corrected = repository.publish(new PublishRevision(
            PROJECT, correctionBatch, uuid(30), uuid(43),
            List.of(new MaterializedItem(
                correctedItems.getFirst().unitId(), "Corrected pilot row",
                "Title", "Body", "PASS"
            )), "7".repeat(64), "batch-owner", "8".repeat(64),
            "9".repeat(64), uuid(44), NOW.plusSeconds(19)
        )).block();
        assertThat(corrected).isNotNull();
        assertThat(corrected.publishedDatasetId()).isEqualTo(uuid(30));
        assertThat(corrected.publishedRevisionId()).isEqualTo(uuid(43));
        assertThat(datasetRevisionNumbers()).containsExactly(1, 2);
        assertThat(voteCount()).isEqualTo(5);
    }

    private static void assertPublishedUnitReplaysIntoWeightedProjection(
        UUID publishedUnitId
    ) {
        assertThat(publishedUnitId).isNotEqualTo(ROW);
        ClaimedEvent event = new ClaimedEvent(
            uuid(33), RUN, 1, hash(75310), 1, 1,
            "published-lineage-test", NOW.plusSeconds(60)
        );
        ProjectionContext context = new ProjectionContext(
            event, "COMPLETED", "batch-owner", true, true,
            uuid(34), uuid(35), PROJECT, EVALUATOR,
            EvidenceSource.PRODUCTION, ComparisonSide.CANDIDATE,
            uuid(30), uuid(31), uuid(32), uuid(32), hash(75311),
            candidateVersion.versionId(), candidateVersion.versionNumber(),
            candidateVersion.artifactDigest(), hash(75312), hash(75313),
            hash(75314), "READY", 1, 1, 0, 1.0, BATCH,
            mapper.createObjectNode(), NOW.plusSeconds(12)
        );

        List<RawItem> projected = projectionRepository.loadItems(context)
            .collectList().block();

        assertThat(projected).singleElement().satisfies(item -> {
            assertThat(item.revisionItemId()).isEqualTo(publishedUnitId);
            assertThat(item.inclusionProbability())
                .isNotNull()
                .isGreaterThan(0.0)
                .isLessThanOrEqualTo(1.0);
        });
        RawItem item = projected.getFirst();
        var weighted = new PushEvaluatorQualityStatistics()
            .weightedBinaryMetrics(
                List.of(new BinaryObservation(
                    item.revisionItemId().toString(), true,
                    PredictedClass.POSITIVE,
                    1.0 / item.inclusionProbability(),
                    item.stratum(), item.clusterId()
                )),
                0.95, 100, 75315L, context.samplingDesignDigest()
            );
        assertThat(weighted.get(MetricCode.F1).status())
            .isEqualTo(MetricStatus.DEFINED);
        assertThat(weighted.get(MetricCode.F1).weighted()).isTrue();
    }

    @Test
    @Order(2)
    void claimsRepresentativeAnnotationQueueConcurrentlyWithoutDuplicates()
        throws SQLException {
        int unitCount = 256;
        UUID loadBatch = uuid(60);
        seedAssignmentLoadBatch(loadBatch, unitCount);
        Instant claimAt = NOW.plusSeconds(2_000);

        List<com.svedentsov.qa.pushquality.evaluatorquality.application
            .PushQualityAnnotationPort.Assignment> claimed =
            Flux.range(0, unitCount)
                .flatMap(index -> repository.claim(new ClaimAssignment(
                    PROJECT,
                    loadBatch,
                    "annotation-load-reviewer-b-" + index,
                    false,
                    hash(80_000 + index),
                    Duration.ofMinutes(15),
                    claimAt
                )), 24)
                .collectList()
                .block();

        assertThat(claimed).isNotNull().hasSize(unitCount);
        assertThat(claimed)
            .extracting(value -> value.unitId())
            .doesNotHaveDuplicates();
        assertThat(claimed)
            .extracting(value -> value.assignmentId())
            .doesNotHaveDuplicates();
        assertThat(claimed)
            .extracting(value -> value.role())
            .containsOnly(AnnotationRole.REVIEWER_B);
        assertThat(loadAssignmentCount(loadBatch)).isEqualTo(unitCount * 2L);
        assertThat(repository.claim(new ClaimAssignment(
            PROJECT,
            loadBatch,
            "annotation-load-overflow-reviewer",
            false,
            hash(90_000),
            Duration.ofMinutes(15),
            claimAt
        )).block()).isNull();
    }

    @Test
    @Order(3)
    void createsExactPairPilotIdempotentlyAndFencesFailedReplay()
        throws SQLException {
        UUID pilotId = uuid(90);
        UUID baselineSlotId = uuid(91);
        UUID candidateSlotId = uuid(92);
        var revision = pilotRepository.findCalibrationRevision(
            PROJECT, uuid(71), uuid(72)
        ).block();
        assertThat(revision).isNotNull();
        assertThat(revision.itemCount()).isOne();
        CreatePilot command = new CreatePilot(
            pilotId, PROJECT, EVALUATOR, ComparisonType.PAIR,
            POLICY, "f".repeat(64), revision, SCREENING_PUBLICATION,
            baselineVersion, candidateVersion, 1.1, 0.9, 1_000, 75400L,
            hash(75401), hash(75402), "pilot-owner", uuid(93),
            List.of(
                new SlotSeed(
                    baselineSlotId, ComparisonSide.BASELINE, baselineVersion,
                    hash(75403), hash(75404)
                ),
                new SlotSeed(
                    candidateSlotId, ComparisonSide.CANDIDATE, candidateVersion,
                    hash(75405), hash(75406)
                )
            ),
            NOW.plusSeconds(3_000)
        );

        var created = pilotRepository.create(command).block();
        var replay = pilotRepository.create(command).block();

        assertThat(created).isNotNull();
        assertThat(created.status())
            .isEqualTo(AnnotationPilotStatus.RUN_SLOTS_RESERVED);
        assertThat(replay).isNotNull();
        assertThat(replay.id()).isEqualTo(pilotId);
        assertThat(pilotRepository.slots(pilotId).collectList().block())
            .extracting(slot -> slot.side())
            .containsExactly(ComparisonSide.BASELINE, ComparisonSide.CANDIDATE);

        Instant claimedAt = NOW.plusSeconds(3_001);
        var claimed = pilotRepository.claimNextReserved(
            "pilot-worker-test", claimedAt, Duration.ofMinutes(5)
        ).block();
        assertThat(claimed).isNotNull();
        assertThat(claimed.pilotId()).isEqualTo(pilotId);
        assertThat(claimed.fencingToken()).isOne();
        assertThat(pilotRepository.failLaunch(
            claimed.id(), 0, "pilot-worker-test", "STALE_WORKER",
            claimedAt.plusSeconds(1)
        ).block()).isNull();

        var failedSlot = pilotRepository.failLaunch(
            claimed.id(), claimed.fencingToken(), "pilot-worker-test",
            "PILOT_RUN_LAUNCH_FAILED", claimedAt.plusSeconds(2)
        ).block();
        assertThat(failedSlot).isNotNull();
        assertThat(failedSlot.status().name()).isEqualTo("FAILED");
        assertThat(pilotRepository.find(PROJECT, pilotId).block().status())
            .isEqualTo(AnnotationPilotStatus.FAILED);
        assertThat(pilotRepository.slots(pilotId)
            .map(slot -> slot.status().name()).collectList().block())
            .containsExactlyInAnyOrder("FAILED", "CANCELLED");
        assertThat(count(("""
            SELECT count(*)
              FROM push_evaluator_quality_audit_events
             WHERE aggregate_id = '%s'
               AND action_code IN (
                   'ANNOTATION_PILOT_CREATED', 'ANNOTATION_PILOT_FAILED'
               )
            """).formatted(pilotId))).isEqualTo(2);
    }

    @Test
    @Order(4)
    void carriesBaseAndDerivedPublicationLineageThroughRealPilotReplay()
        throws SQLException {
        UUID calibrationDatasetId = uuid(194);
        UUID calibrationItemId = uuid(195);
        UUID calibrationRevisionId = uuid(196);
        seedExactLaunchCalibrationRevision(
            calibrationDatasetId, calibrationItemId, calibrationRevisionId
        );

        ConnectionFactory factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        DatabaseClient database = DatabaseClient.create(factory);
        R2dbcTransactionManager transactions =
            new R2dbcTransactionManager(factory);
        var publications =
            new PostgresPushEvaluatorProfilePublicationRepository(
                database, mapper
            );
        var runs = new PostgresPushDatasetTestRunRepository(
            database, mapper, transactions
        );

        EvaluatorBinding candidateBinding = binding(
            EVALUATOR, candidateVersion.versionId(),
            candidateVersion.versionNumber(),
            candidateVersion.artifactDigest()
        );
        EvaluatorBinding auxiliaryBinding = binding(
            "TOV_TITLE_LENGTH", uuid(197), 1, hash(94197)
        );
        List<EvaluatorBinding> baseBindings = List.of(
            candidateBinding, auxiliaryBinding
        );
        RuntimeConfiguration baseRuntime = new RuntimeConfiguration(
            RUNTIME_CONFIGURATION_VERSION,
            uuid(198),
            PushEvaluationProfileSchemaCatalog.CURRENT,
            hash(94198),
            "DECISION",
            new ProfileScorePolicy(
                Map.of(EVALUATOR, 1, auxiliaryBinding.evaluatorCode(), 1),
                50, 50, "SHOW", null, null
            ),
            EvaluatorPromptLineage.materialized(baseBindings, hash(94199))
        );
        var basePublication = publications.append(
            new PushEvaluatorProfilePublicationCompiler().compileBindings(
                PROJECT, PROFILE, 2_000_000_001L, baseBindings, baseRuntime,
                NOW.plusSeconds(4_000)
            ),
            "pilot-lineage-owner"
        ).block();
        assertThat(basePublication).isNotNull();
        assertThat(basePublication.publication().bindings()).hasSize(2);

        var calibration = pilotRepository.findCalibrationRevision(
            PROJECT, calibrationDatasetId, calibrationRevisionId
        ).block();
        assertThat(calibration).isNotNull();
        UUID pilotId = uuid(199);
        UUID slotId = uuid(200);
        var pilot = pilotRepository.create(new CreatePilot(
            pilotId, PROJECT, EVALUATOR, ComparisonType.INITIAL_BASELINE,
            POLICY, "f".repeat(64), calibration, basePublication.id(),
            null, candidateVersion, 1.0, 0.9, 1_000, 94_200L,
            hash(94201), hash(94202), "pilot-lineage-owner", uuid(201),
            List.of(new SlotSeed(
                slotId, ComparisonSide.CANDIDATE, candidateVersion,
                hash(94203), hash(94204)
            )),
            NOW.plusSeconds(4_001)
        )).block();
        assertThat(pilot).isNotNull();
        assertThat(pilot.status())
            .isEqualTo(AnnotationPilotStatus.RUN_SLOTS_RESERVED);

        String worker = "pilot-publication-lineage-worker";
        var claimed = pilotRepository.claimNextReserved(
            worker, NOW.plusSeconds(4_002), Duration.ofMinutes(5)
        ).block();
        assertThat(claimed).isNotNull();
        assertThat(claimed.id()).isEqualTo(slotId);

        PushEvaluatorPromptLineageCompiler promptLineages = mock(
            PushEvaluatorPromptLineageCompiler.class
        );
        when(promptLineages.capture(eq(PROJECT), anyList()))
            .thenAnswer(invocation -> {
                List<EvaluatorBinding> exactBindings = invocation.getArgument(1);
                return reactor.core.publisher.Mono.just(
                    EvaluatorPromptLineage.materialized(
                        exactBindings, hash(94205)
                    )
                );
            });
        PushEvaluationUploadService operationalUploads = mock(
            PushEvaluationUploadService.class
        );
        PushEvaluationStartService operationalStarts = mock(
            PushEvaluationStartService.class
        );
        PushGlobalEvaluatorPort evaluators = mock(
            PushGlobalEvaluatorPort.class
        );
        when(evaluators.findVersion(anyString(), any(UUID.class)))
            .thenReturn(Mono.empty());
        com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run draft =
            mock(com.svedentsov.qa.pushquality.domain
                .PushEvaluationContracts.Run.class);
        com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run started =
            mock(com.svedentsov.qa.pushquality.domain
                .PushEvaluationContracts.Run.class);
        var replayDraft = new java.util.concurrent.atomic.AtomicReference<UUID>();
        when(draft.id()).thenAnswer(ignored -> replayDraft.get());
        when(draft.etag()).thenReturn("\"push-draft-1\"");
        when(started.id()).thenAnswer(ignored -> replayDraft.get());
        when(operationalUploads.uploadExactForTrustedWorker(
            eq(PROJECT), any(UUID.class), any(byte[].class),
            eq("push-evaluator-quality-comparison-worker-v1")
        )).thenAnswer(invocation -> {
            UUID exactRunId = invocation.getArgument(1);
            replayDraft.set(exactRunId);
            return seedReplayDraft(database, exactRunId).thenReturn(draft);
        });
        when(operationalStarts.readForTrustedWorker(
            eq(PROJECT), any(UUID.class),
            eq("push-evaluator-quality-comparison-worker-v1")
        )).thenReturn(Mono.just(draft));
        when(operationalStarts.prepareStartForTrustedWorker(
            eq(PROJECT), any(UUID.class), eq("\"push-draft-1\""),
            anyString(), any(StartRequest.class), any(),
            eq("push-evaluator-quality-comparison-worker-v1")
        )).thenAnswer(invocation -> {
            String startKey = invocation.getArgument(3);
            com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication exactPublication =
                invocation.getArgument(5);
            return Mono.just(new com.svedentsov.qa.pushquality.domain
                .PushEvaluationContracts.StartCommit(
                invocation.getArgument(1), PROJECT,
                "push-evaluator-quality-comparison-worker-v1", 1,
                exactPublication.publication().profileId(),
                Math.toIntExact(exactPublication.publication().profileVersion()),
                Map.of(), hash(94206), hash(94207), uuid(202),
                sha256(startKey), NOW.plusSeconds(4_003)
            ));
        });
        when(operationalStarts.commitPreparedStartForTrustedWorker(
            any(), eq("push-evaluator-quality-comparison-worker-v1")
        )).thenAnswer(invocation -> {
            com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit commit =
                invocation.getArgument(0);
            return startReplayDraft(database, commit.runId()).thenReturn(started);
        });

        PushDatasetTestRunService service = new PushDatasetTestRunService(
            mock(PushProjectScopeAuthorizer.class),
            mock(PermissionDecisionService.class),
            mock(PushDatasetPort.class),
            runs,
            publications,
            evaluators,
            promptLineages,
            operationalUploads,
            operationalStarts,
            mock(PushArtifactStorePort.class),
            java.time.Clock.fixed(
                NOW.plusSeconds(4_003).plusNanos(123),
                java.time.ZoneOffset.UTC
            ),
            mapper, mock(com.svedentsov.qa.pushquality.application.PushEvaluatorControlDependencyCapture.class)
        );
        var launched = service.launchExactSingleEvaluatorForQualityWorker(
            PROJECT,
            calibrationDatasetId,
            "pilot-publication-lineage-run",
            new ExactSingleEvaluatorLaunchRequest(
                calibrationRevisionId,
                basePublication.id(),
                new EvaluatorVersionSelection(
                    EVALUATOR, candidateVersion.versionId()
                )
            )
        ).block();
        assertThat(launched).isNotNull();
        assertThat(launched.status()).isEqualTo(RunStatus.RUNNING);
        assertThat(launched.profilePublicationId())
            .isNotEqualTo(basePublication.id());

        var derivedPublication = publications.findById(
            PROJECT, launched.profilePublicationId()
        ).block();
        assertThat(derivedPublication).isNotNull();
        assertThat(derivedPublication.publication().bindings())
            .singleElement()
            .satisfies(binding -> {
                assertThat(binding.evaluatorCode()).isEqualTo(EVALUATOR);
                assertThat(binding.evaluatorVersionId())
                    .isEqualTo(candidateVersion.versionId());
                assertThat(binding.evaluatorVersion())
                    .isEqualTo(candidateVersion.versionNumber());
                assertThat(binding.definitionDigest())
                    .isEqualTo(candidateVersion.artifactDigest());
            });

        Map<String, Object> runPlan = runs.loadRunPlan(
            PROJECT, launched.id()
        ).block();
        assertThat(runPlan).isNotNull();
        assertThat(runPlan.get("publicationId"))
            .isEqualTo(derivedPublication.id().toString());
        assertThat(runPlan.get("request")).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> request = (Map<String, Object>) runPlan.get("request");
        assertThat(request.get("profilePublicationId"))
            .isEqualTo(basePublication.id().toString());

        var exactBinding = runs.findExactBinding(PROJECT, launched.id()).block();
        assertThat(exactBinding).isNotNull();
        assertThat(exactBinding.evaluatorCode()).isEqualTo(EVALUATOR);
        assertThat(exactBinding.evaluatorVersionId())
            .isEqualTo(candidateVersion.versionId());
        assertThat(exactBinding.evaluatorVersionNumber())
            .isEqualTo(candidateVersion.versionNumber());
        assertThat(exactBinding.artifactDigest())
            .isEqualTo(candidateVersion.artifactDigest());
        assertThat(exactBinding.outputSchemaDigest()).hasSize(64);
        assertThat(exactBinding.bindingFingerprint()).hasSize(64);
        assertThat(exactBinding.createdAt()).isEqualTo(
            NOW.plusSeconds(4_003)
        );

        var queued = pilotRepository.bindRun(
            claimed.id(), claimed.fencingToken(), worker, launched.id(),
            NOW.plusSeconds(4_004)
        ).block();
        assertThat(queued).isNotNull();
        assertThat(queued.status().name()).isEqualTo("QUEUED");
        assertThat(queued.testRunId()).isEqualTo(launched.id());
        assertThat(queued.profilePublicationId())
            .isEqualTo(basePublication.id());
        assertThat(queued.runProfilePublicationId())
            .isEqualTo(derivedPublication.id())
            .isNotEqualTo(queued.profilePublicationId());
        assertThat(queued.version().versionId())
            .isEqualTo(candidateVersion.versionId());
        assertThat(queued.version().versionNumber())
            .isEqualTo(candidateVersion.versionNumber());
        assertThat(queued.version().artifactDigest())
            .isEqualTo(candidateVersion.artifactDigest());

        completeDatasetRun(launched.id(), calibrationRevisionId);
        var running = pilotRepository.refreshNextActiveSlot(
            NOW.plusSeconds(4_100)
        ).block();
        assertThat(running).isNotNull();
        assertThat(running.id()).isEqualTo(slotId);
        assertThat(running.status().name()).isEqualTo("RUNNING");
        var completed = pilotRepository.refreshNextActiveSlot(
            NOW.plusSeconds(4_101)
        ).block();
        assertThat(completed).isNotNull();
        assertThat(completed.id()).isEqualTo(slotId);
        assertThat(completed.status().name()).isEqualTo("COMPLETED");
        assertThat(pilotRepository.find(PROJECT, pilotId).block().status())
            .isEqualTo(AnnotationPilotStatus.AGGREGATING);
    }

    @Test
    @Order(5)
    void publishesThroughServiceReplaysExactRevisionAndComputesWeightedF1()
        throws SQLException {
        UUID batchId = uuid(220);
        UUID screeningRunId = uuid(221);
        Instant workflowAt = NOW.plusSeconds(5_000);
        var created = repository.create(new CreateBatch(
            batchId, PROJECT, EVALUATOR, PILOT,
            "retention-v1", workflowAt.plusSeconds(86_400),
            "cross-layer-owner-id", hash(95_220), hash(95_221),
            uuid(222), workflowAt
        )).block();
        assertThat(created).isNotNull();

        FrameUnit source = repository.loadFrame(PROJECT, RUN).blockFirst();
        assertThat(source).isNotNull();
        Batch sampled = screenAndSample(
            batchId, source, screeningRunId, 95_222L, 230,
            workflowAt.plusSeconds(1), 0.4
        );
        assertThat(sampled.status()).isEqualTo(AnnotationBatchStatus.LABELING);

        var reviewerA = repository.claim(new ClaimAssignment(
            PROJECT, batchId, "cross-layer-reviewer-a", false,
            hash(95_223), Duration.ofMinutes(15), workflowAt.plusSeconds(2)
        )).block();
        assertThat(reviewerA).isNotNull();
        var voteA = repository.submit(new SubmitVote(
            PROJECT, reviewerA.unitId(), "cross-layer-reviewer-a", false,
            reviewerA.aggregateRevision(), hash(95_223), "PASS",
            "Cross-layer reviewer A rationale", hash(95_224), hash(95_225),
            uuid(223), workflowAt.plusSeconds(3)
        )).block();
        assertThat(voteA).isNotNull();

        var reviewerB = repository.claim(new ClaimAssignment(
            PROJECT, batchId, "cross-layer-reviewer-b", false,
            hash(95_226), Duration.ofMinutes(15), workflowAt.plusSeconds(4)
        )).block();
        assertThat(reviewerB).isNotNull();
        var voteB = repository.submit(new SubmitVote(
            PROJECT, reviewerB.unitId(), "cross-layer-reviewer-b", false,
            reviewerB.aggregateRevision(), hash(95_226), "PASS",
            "Cross-layer reviewer B rationale", hash(95_227), hash(95_228),
            uuid(224), workflowAt.plusSeconds(5)
        )).block();
        assertThat(voteB).isNotNull();
        assertThat(voteB.batchStatus())
            .isEqualTo(AnnotationBatchStatus.READY_TO_PUBLISH);

        PushProjectScopeAuthorizer projects = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        PushArtifactStorePort artifacts = mock(PushArtifactStorePort.class);
        com.svedentsov.qa.pushquality.application.port.identity.PushActor identity = new com.svedentsov.qa.pushquality.application.port.identity.PushActor("cross-layer-owner-id", java.util.Optional.ofNullable("cross-layer-owner"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED);
        when(projects.requireProjectAccess(PROJECT))
            .thenReturn(Mono.just(identity));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(artifacts.readContentRevision(
            eq(PROJECT), eq(RUN), anyString()
        )).thenReturn(Mono.just(new NormalizedContent("Title", "Body")));

        PushQualityAnnotationService annotationService =
            new PushQualityAnnotationService(
                projects, permissions, repository, pilotRepository,
                mock(PushEvaluatorQualityComparisonPort.class),
                mock(PushDatasetTestRunService.class), artifacts, mapper
            );
        Batch published = annotationService.publish(
            PROJECT, batchId, "cross-layer-production-publish", uuid(225)
        ).block();
        assertThat(published).isNotNull();
        assertThat(published.status()).isEqualTo(AnnotationBatchStatus.PUBLISHED);
        assertThat(published.publishedDatasetId()).isNotNull();
        assertThat(published.publishedRevisionId()).isNotNull();

        ConnectionFactory factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        DatabaseClient database = DatabaseClient.create(factory);
        R2dbcTransactionManager transactions =
            new R2dbcTransactionManager(factory);
        var publications =
            new PostgresPushEvaluatorProfilePublicationRepository(
                database, mapper
            );
        var runs = new PostgresPushDatasetTestRunRepository(
            database, mapper, transactions
        );

        EvaluatorBinding candidateBinding = binding(
            EVALUATOR, candidateVersion.versionId(),
            candidateVersion.versionNumber(), candidateVersion.artifactDigest()
        );
        EvaluatorBinding auxiliaryBinding = binding(
            "TOV_TITLE_LENGTH", uuid(226), 1, hash(95_229)
        );
        List<EvaluatorBinding> baseBindings = List.of(
            candidateBinding, auxiliaryBinding
        );
        RuntimeConfiguration baseRuntime = new RuntimeConfiguration(
            RUNTIME_CONFIGURATION_VERSION, uuid(227),
            PushEvaluationProfileSchemaCatalog.CURRENT, hash(95_230),
            "DECISION",
            new ProfileScorePolicy(
                Map.of(EVALUATOR, 1, auxiliaryBinding.evaluatorCode(), 1),
                50, 50, "SHOW", null, null
            ),
            EvaluatorPromptLineage.materialized(baseBindings, hash(95_231))
        );
        var basePublication = publications.append(
            new PushEvaluatorProfilePublicationCompiler().compileBindings(
                PROJECT, PROFILE, 2_000_000_002L, baseBindings, baseRuntime,
                workflowAt.plusSeconds(6)
            ),
            "cross-layer-replay-owner"
        ).block();
        assertThat(basePublication).isNotNull();
        assertThat(basePublication.publication().bindings()).hasSize(2);

        PushEvaluatorPromptLineageCompiler promptLineages = mock(
            PushEvaluatorPromptLineageCompiler.class
        );
        when(promptLineages.capture(eq(PROJECT), anyList()))
            .thenAnswer(invocation -> {
                List<EvaluatorBinding> exactBindings = invocation.getArgument(1);
                return Mono.just(EvaluatorPromptLineage.materialized(
                    exactBindings, hash(95_232)
                ));
            });
        PushEvaluationUploadService operationalUploads = mock(
            PushEvaluationUploadService.class
        );
        PushEvaluationStartService operationalStarts = mock(
            PushEvaluationStartService.class
        );
        PushGlobalEvaluatorPort evaluators = mock(PushGlobalEvaluatorPort.class);
        when(evaluators.findVersion(anyString(), any(UUID.class)))
            .thenReturn(Mono.empty());
        com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run draft =
            mock(com.svedentsov.qa.pushquality.domain
                .PushEvaluationContracts.Run.class);
        com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run started =
            mock(com.svedentsov.qa.pushquality.domain
                .PushEvaluationContracts.Run.class);
        var replayDraft = new java.util.concurrent.atomic.AtomicReference<UUID>();
        when(draft.id()).thenAnswer(ignored -> replayDraft.get());
        when(draft.etag()).thenReturn("\"cross-layer-draft-1\"");
        when(started.id()).thenAnswer(ignored -> replayDraft.get());
        when(operationalUploads.uploadExactForTrustedWorker(
            eq(PROJECT), any(UUID.class), any(byte[].class),
            eq("push-evaluator-quality-comparison-worker-v1")
        )).thenAnswer(invocation -> {
            UUID exactRunId = invocation.getArgument(1);
            replayDraft.set(exactRunId);
            return seedReplayDraft(database, exactRunId).thenReturn(draft);
        });
        when(operationalStarts.readForTrustedWorker(
            eq(PROJECT), any(UUID.class),
            eq("push-evaluator-quality-comparison-worker-v1")
        )).thenReturn(Mono.just(draft));
        when(operationalStarts.prepareStartForTrustedWorker(
            eq(PROJECT), any(UUID.class), eq("\"cross-layer-draft-1\""),
            anyString(), any(StartRequest.class), any(),
            eq("push-evaluator-quality-comparison-worker-v1")
        )).thenAnswer(invocation -> {
            String startKey = invocation.getArgument(3);
            com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication exactPublication =
                invocation.getArgument(5);
            return Mono.just(new com.svedentsov.qa.pushquality.domain
                .PushEvaluationContracts.StartCommit(
                invocation.getArgument(1), PROJECT,
                "push-evaluator-quality-comparison-worker-v1", 1,
                exactPublication.publication().profileId(),
                Math.toIntExact(exactPublication.publication().profileVersion()),
                Map.of(), hash(95_233), hash(95_234), uuid(226),
                sha256(startKey), workflowAt.plusSeconds(7)
            ));
        });
        when(operationalStarts.commitPreparedStartForTrustedWorker(
            any(), eq("push-evaluator-quality-comparison-worker-v1")
        )).thenAnswer(invocation -> {
            com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit commit =
                invocation.getArgument(0);
            return startReplayDraft(database, commit.runId()).thenReturn(started);
        });

        PushDatasetTestRunService datasetReplay = new PushDatasetTestRunService(
            mock(PushProjectScopeAuthorizer.class),
            mock(PermissionDecisionService.class),
            mock(PushDatasetPort.class), runs, publications, evaluators,
            promptLineages, operationalUploads, operationalStarts,
            artifacts,
            java.time.Clock.fixed(
                workflowAt.plusSeconds(7), java.time.ZoneOffset.UTC
            ),
            mapper, mock(com.svedentsov.qa.pushquality.application.PushEvaluatorControlDependencyCapture.class)
        );
        var launched = datasetReplay.launchExactSingleEvaluatorForQualityWorker(
            PROJECT, published.publishedDatasetId(),
            "cross-layer-exact-replay",
            new ExactSingleEvaluatorLaunchRequest(
                published.publishedRevisionId(), basePublication.id(),
                new EvaluatorVersionSelection(
                    EVALUATOR, candidateVersion.versionId()
                )
            )
        ).block();
        assertThat(launched).isNotNull();
        assertThat(launched.status()).isEqualTo(RunStatus.RUNNING);
        assertThat(launched.datasetId())
            .isEqualTo(published.publishedDatasetId());
        assertThat(launched.datasetRevisionId())
            .isEqualTo(published.publishedRevisionId());
        assertThat(launched.profilePublicationId())
            .isNotEqualTo(basePublication.id());

        var derivedPublication = publications.findById(
            PROJECT, launched.profilePublicationId()
        ).block();
        assertThat(derivedPublication).isNotNull();
        assertThat(derivedPublication.publication().bindings())
            .singleElement()
            .satisfies(exact -> {
                assertThat(exact.evaluatorCode()).isEqualTo(EVALUATOR);
                assertThat(exact.evaluatorVersionId())
                    .isEqualTo(candidateVersion.versionId());
                assertThat(exact.definitionDigest())
                    .isEqualTo(candidateVersion.artifactDigest());
            });

        completeDatasetRun(launched.id(), published.publishedRevisionId());
        SamplingLineage sampling = samplingLineage(
            batchId, reviewerA.unitId()
        );
        ClaimedEvent event = new ClaimedEvent(
            uuid(228), launched.id(), 2, hash(95_233), 1, 1,
            "cross-layer-projection-worker", workflowAt.plusSeconds(60)
        );
        ProjectionContext context = new ProjectionContext(
            event, "COMPLETED", "cross-layer-replay-owner", true, true,
            uuid(229), uuid(230), PROJECT, EVALUATOR,
            EvidenceSource.PRODUCTION, ComparisonSide.CANDIDATE,
            published.publishedDatasetId(), published.publishedRevisionId(),
            basePublication.id(), derivedPublication.id(),
            derivedPublication.publication().executionPlanDigest(),
            candidateVersion.versionId(), candidateVersion.versionNumber(),
            candidateVersion.artifactDigest(), sampling.frameHash(),
            sampling.manifestHash(), sampling.designDigest(), "READY",
            1, 1, 0, 1.0, batchId, mapper.createObjectNode(),
            workflowAt.plusSeconds(61)
        );

        List<RawItem> projected = projectionRepository.loadItems(context)
            .collectList().block();
        assertThat(projected).singleElement().satisfies(item -> {
            assertThat(item.revisionItemId()).isEqualTo(reviewerA.unitId());
            assertThat(item.status()).isEqualTo("COMPLETED");
            assertThat(item.inclusionProbability())
                .isEqualTo(sampling.inclusionProbability());
            assertThat(item.stratum()).isEqualTo(sampling.stratum());
            assertThat(item.clusterId()).isEqualTo(sampling.clusterId());
        });
        assertThat(count(("""
            SELECT count(*)
              FROM push_quality_annotation_batches batch
              JOIN push_quality_annotation_units unit
                ON unit.batch_id = batch.id
               AND unit.project_id = batch.project_id
              JOIN push_quality_dataset_revision_items revision_item
                ON revision_item.revision_id = batch.published_revision_id
               AND revision_item.dataset_id = batch.published_dataset_id
               AND revision_item.item_id = unit.id
              JOIN push_quality_dataset_test_runs replay
                ON replay.id = '%s'
               AND replay.dataset_id = batch.published_dataset_id
               AND replay.dataset_revision_id = batch.published_revision_id
              JOIN push_quality_dataset_test_run_items replay_item
                ON replay_item.run_id = replay.id
               AND replay_item.revision_item_id = revision_item.item_id
             WHERE batch.id = '%s'
               AND batch.project_id = '%s'
            """).formatted(launched.id(), batchId, PROJECT))).isOne();

        RawItem item = projected.getFirst();
        String oracleDecision = item.oracleSnapshot()
            .path("evaluatorExpectations").path(EVALUATOR)
            .path("decision").asText();
        String predictedDecision = item.prediction()
            .path(EVALUATOR).path("decision").asText();
        assertThat(oracleDecision).isEqualTo("PASS");
        assertThat(predictedDecision).isEqualTo("PASS");
        PredictedClass predicted = "PASS".equals(predictedDecision)
            ? PredictedClass.POSITIVE : PredictedClass.NEGATIVE;
        var metrics = new PushEvaluatorQualityStatistics()
            .weightedBinaryMetrics(
                List.of(new BinaryObservation(
                    item.revisionItemId().toString(),
                    "PASS".equals(oracleDecision), predicted,
                    1.0 / item.inclusionProbability(),
                    item.stratum(), item.clusterId()
                )),
                0.95, 100, 95_234L, sampling.designDigest()
            );
        assertThat(metrics.get(MetricCode.F1).status())
            .isEqualTo(MetricStatus.DEFINED);
        assertThat(metrics.get(MetricCode.F1).weighted()).isTrue();
    }

    private static Batch screenAndSample(
        UUID batchId,
        FrameUnit source,
        UUID screeningRunId,
        long seed,
        int hashSeed,
        Instant now
    ) throws SQLException {
        return screenAndSample(
            batchId, source, screeningRunId, seed, hashSeed, now, 1.0
        );
    }

    private static Batch screenAndSample(
        UUID batchId,
        FrameUnit source,
        UUID screeningRunId,
        long seed,
        int hashSeed,
        Instant now,
        double inclusionProbability
    ) throws SQLException {
        source = source.withContent(new NormalizedContent(
            "Исходный заголовок screening",
            "Исходное описание screening"
        ));
        UUID screeningDatasetId = deterministicScreeningDatasetId(batchId);
        UUID screeningRevisionId = deterministicScreeningRevisionId(batchId);
        UUID screeningItemId = deterministicScreeningItemId(
            batchId, source.sourceRowId()
        );
        var frozen = repository.freezeAndReserveScreening(new FreezeFrame(
            PROJECT, batchId, EVALUATOR, source.sourceRunId(),
            screeningDatasetId, screeningRevisionId,
            SCREENING_PUBLICATION, seed,
            "{}", hash(hashSeed), List.of(source),
            List.of(new ScreeningSlotSpec(
                "CANDIDATE", candidateVersion, hash(hashSeed + 1),
                hash(hashSeed + 2)
            )), "batch-owner", hash(hashSeed + 3), hash(hashSeed + 4),
            uuid(100 + hashSeed), now
        )).block();
        assertThat(frozen).isNotNull();
        assertThat(frozen.status()).isEqualTo(AnnotationBatchStatus.SCREENING);
        assertThat(frozen.selectedSize()).isZero();
        assertPrivateScreeningRevision(
            screeningDatasetId, screeningRevisionId, screeningItemId, source
        );
        seedCompletedScreeningRun(
            screeningRunId, hashSeed * 100, screeningDatasetId,
            screeningRevisionId, screeningItemId
        );

        var reserved = repository.screeningSlots(PROJECT, batchId)
            .collectList().block();
        assertThat(reserved).hasSize(1);
        assertThat(reserved.getFirst().status()).isEqualTo("RESERVED");
        var queued = repository.bindScreeningRun(new BindScreeningRun(
            PROJECT, batchId, reserved.getFirst().id(), screeningRunId,
            reserved.getFirst().aggregateRevision(),
            reserved.getFirst().fencingToken(), now.plusMillis(1)
        )).block();
        assertThat(queued).isNotNull();
        assertThat(queued.status()).isEqualTo("QUEUED");

        var screened = repository.refreshScreening(
            PROJECT, batchId, now.plusMillis(2)
        ).block();
        assertThat(screened).isNotNull();
        assertThat(screened.status()).isEqualTo(AnnotationBatchStatus.SCREENING);
        assertThat(repository.screeningSlots(PROJECT, batchId)
            .map(slot -> slot.status()).collectList().block())
            .containsExactly("COMPLETED");

        List<FrameUnit> screenedFrame = repository.loadScreenedFrame(
            PROJECT, batchId
        ).collectList().block();
        assertThat(screenedFrame).hasSize(1);
        assertThat(screenedFrame.getFirst().stratum())
            .contains("candidate=PASS", "baseline=NONE");
        var sampled = repository.selectSample(new SelectSample(
            PROJECT, batchId, EVALUATOR, "{}", hash(hashSeed + 5),
            hash(hashSeed + 6),
            List.of(new SelectedUnit(
                screenedFrame.getFirst(), inclusionProbability, 1
            )),
            "batch-owner", hash(hashSeed + 7), hash(hashSeed + 8),
            uuid(200 + hashSeed), now.plusMillis(3)
        )).block();
        assertThat(sampled).isNotNull();
        assertThat(sampled.status()).isEqualTo(AnnotationBatchStatus.LABELING);
        return sampled;
    }

    private static com.svedentsov.qa.pushquality.evaluatorquality.application
        .PushQualityAnnotationPort.Assignment claim(
        String actor,
        boolean adjudicator,
        String tokenCharacter,
        Instant now
    ) {
        return claim(BATCH, actor, adjudicator, tokenCharacter, now);
    }

    private static com.svedentsov.qa.pushquality.evaluatorquality.application
        .PushQualityAnnotationPort.Assignment claim(
        UUID batchId,
        String actor,
        boolean adjudicator,
        String tokenCharacter,
        Instant now
    ) {
        return repository.claim(new ClaimAssignment(
            PROJECT, batchId, actor, adjudicator, tokenCharacter.repeat(64),
            Duration.ofMinutes(15), now
        )).block();
    }

    private static com.svedentsov.qa.pushquality.evaluatorquality.application
        .PushQualityAnnotationPort.VoteResult submit(
        com.svedentsov.qa.pushquality.evaluatorquality.application
            .PushQualityAnnotationPort.Assignment assignment,
        String actor,
        boolean adjudication,
        String label,
        String rationale,
        String tokenCharacter,
        String keyCharacter,
        Instant now
    ) {
        return repository.submit(new SubmitVote(
            PROJECT, assignment.unitId(), actor, adjudication,
            assignment.aggregateRevision(), tokenCharacter.repeat(64),
            label, rationale, keyCharacter.repeat(64),
            (keyCharacter.equals("9") ? "a" : keyCharacter).repeat(64),
            UUID.randomUUID(), now
        )).block();
    }

    private record SamplingLineage(
        String frameHash,
        String manifestHash,
        String designDigest,
        double inclusionProbability,
        String stratum,
        String clusterId
    ) {
    }

    private static SamplingLineage samplingLineage(UUID batchId, UUID unitId)
        throws SQLException {
        try (Connection connection = connection();
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                 SELECT batch.sampling_frame_hash,
                        batch.selected_sample_hash,
                        batch.sampling_design_digest,
                        unit.inclusion_probability,
                        unit.stratum,
                        unit.cluster_id
                   FROM push_quality_annotation_batches batch
                   JOIN push_quality_annotation_units unit
                     ON unit.batch_id = batch.id
                    AND unit.project_id = batch.project_id
                  WHERE batch.id = ?
                    AND batch.project_id = ?
                    AND unit.id = ?
                 """)) {
            statement.setObject(1, batchId);
            statement.setObject(2, PROJECT);
            statement.setObject(3, unitId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                SamplingLineage lineage = new SamplingLineage(
                    result.getString("sampling_frame_hash"),
                    result.getString("selected_sample_hash"),
                    result.getString("sampling_design_digest"),
                    result.getBigDecimal("inclusion_probability").doubleValue(),
                    result.getString("stratum"),
                    result.getString("cluster_id")
                );
                assertThat(result.next()).isFalse();
                return lineage;
            }
        }
    }

    private static EvaluatorVersionRef loadCandidateVersion() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT id, version_number, content_digest, created_by
                   FROM push_evaluator_template_versions
                  WHERE evaluator_code = 'TOV_CULTURAL_REFERENCE_CLARITY'
                  ORDER BY version_number DESC
                  LIMIT 1
                 """)) {
            assertThat(result.next()).isTrue();
            return new EvaluatorVersionRef(
                result.getObject("id", UUID.class),
                result.getInt("version_number"),
                result.getString("content_digest"),
                result.getString("created_by")
            );
        }
    }

    private static EvaluatorVersionRef loadBaselineVersion(UUID candidateId)
        throws SQLException {
        try (Connection connection = connection();
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                 SELECT id, version_number, content_digest, created_by
                   FROM push_evaluator_template_versions
                  WHERE evaluator_code = ? AND id <> ?
                  ORDER BY version_number DESC
                  LIMIT 1
                 """)) {
            statement.setString(1, EVALUATOR);
            statement.setObject(2, candidateId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new EvaluatorVersionRef(
                    result.getObject("id", UUID.class),
                    result.getInt("version_number"),
                    result.getString("content_digest"),
                    result.getString("created_by")
                );
            }
        }
    }

    private static EvaluatorBinding binding(
        String evaluatorCode,
        UUID versionId,
        int versionNumber,
        String artifactDigest
    ) {
        return new EvaluatorBinding(
            evaluatorCode,
            "TONE_OF_VOICE",
            CONFIGURABLE_EVALUATOR_EXECUTE,
            versionId,
            versionNumber,
            artifactDigest,
            "evaluator-version:" + versionId + ":" + versionNumber,
            artifactDigest,
            PushEvaluatorPromptContracts.RuntimeConfiguration
                .DEFAULT_DETERMINISTIC
        );
    }

    private static void seedExactLaunchCalibrationRevision(
        UUID datasetId,
        UUID itemId,
        UUID revisionId
    ) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(("""
                INSERT INTO push_quality_datasets (
                    id, project_id, name, description, purpose, status,
                    revision, created_by, created_at, updated_by, updated_at
                ) VALUES (
                    '%s', '%s', 'Exact worker lineage calibration', '',
                    'CALIBRATION', 'ACTIVE', 1, 'pilot-lineage-owner',
                    '2026-08-30T11:05:00Z', 'pilot-lineage-owner',
                    '2026-08-30T11:05:00Z'
                )
                """).formatted(datasetId, PROJECT));
            statement.executeUpdate(("""
                INSERT INTO push_quality_dataset_items (
                    id, project_id, dataset_id, item_name, push_title,
                    push_body, locale, platform, campaign_type,
                    overall_verdict, evaluator_expectations, label_status,
                    lifecycle, revision, created_by, created_at,
                    updated_by, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 'Exact lineage row', 'Title', 'Body',
                    'ru', 'PUSH', 'PROMO', 'PASS', '{}', 'ADJUDICATED',
                    'ACTIVE', 1, 'pilot-lineage-owner',
                    '2026-08-30T11:05:00Z', 'pilot-lineage-owner',
                    '2026-08-30T11:05:00Z'
                )
                """).formatted(itemId, PROJECT, datasetId));
            statement.executeUpdate(("""
                INSERT INTO push_quality_dataset_revisions (
                    id, project_id, dataset_id, revision_number,
                    dataset_revision, purpose, item_count, content_sha256,
                    created_by, created_at
                ) VALUES (
                    '%s', '%s', '%s', 1, 1, 'CALIBRATION', 1, '%s',
                    'pilot-lineage-owner', '2026-08-30T11:05:00Z'
                )
                """).formatted(
                revisionId, PROJECT, datasetId, hash(94194)
            ));
            statement.executeUpdate(("""
                INSERT INTO push_quality_dataset_revision_items (
                    revision_id, item_id, ordinal, item_revision, item_name,
                    input_snapshot, oracle_snapshot, label_status,
                    project_id, dataset_id
                ) VALUES (
                    '%s', '%s', 1, 1, 'Exact lineage row',
                    '{"title":"Title","body":"Body","locale":"ru",'
                        '"platform":"PUSH","campaignType":"PROMO",'
                        '"id":"exact-lineage-row",'
                        '"insightTitle":"Insight",'
                        '"insightDescription":"Description"}',
                    '{"overallVerdict":"PASS","evaluatorExpectations":{}}',
                    'ADJUDICATED', '%s', '%s'
                )
                """).formatted(revisionId, itemId, PROJECT, datasetId));
        }
    }

    private static void completeDatasetRun(
        UUID runId,
        UUID revisionId
    ) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(("""
                UPDATE push_quality_dataset_test_run_items
                   SET status = 'COMPLETED',
                       prediction = '{"%s":{"decision":"PASS"}}',
                       quality = '{}',
                       completed_at = '2026-08-30T11:07:00Z'
                 WHERE run_id = '%s'
                   AND dataset_revision_id = '%s'
                   AND status = 'QUEUED'
                """).formatted(EVALUATOR, runId, revisionId));
            statement.executeUpdate(("""
                UPDATE push_quality_dataset_test_runs
                   SET status = 'COMPLETED',
                       revision = revision + 1,
                       completed_item_count = item_count,
                       failed_item_count = 0,
                       metrics = '{}',
                       updated_at = '2026-08-30T11:07:00Z',
                       completed_at = '2026-08-30T11:07:00Z'
                 WHERE id = '%s'
                   AND dataset_revision_id = '%s'
                   AND status = 'RUNNING'
                """).formatted(runId, revisionId));
        }
    }

    private static void seedCompletedScreeningRun(
        UUID runId,
        int seed,
        UUID screeningDatasetId,
        UUID screeningRevisionId,
        UUID screeningItemId
    )
        throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(("""
                INSERT INTO push_quality_dataset_test_runs (
                    id, project_id, dataset_id, dataset_revision_id,
                    profile_publication_id, profile_id, profile_version,
                    execution_plan_digest, run_plan, purpose, status, revision,
                    attempt, item_count, completed_item_count, failed_item_count,
                    request_fingerprint, idempotency_key_hash, metrics,
                    created_by, created_at, started_at, updated_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', 1,
                    '%s',
                    '{"request":{"profilePublicationId":"%s"},'
                        '"publicationId":"%s"}',
                    'SCREENING', 'COMPLETED', 1, 1, 1, 1, 0,
                    '%s', '%s', '{}', 'screening-worker',
                    '2026-08-30T09:30:00Z', '2026-08-30T09:30:01Z',
                    '2026-08-30T09:30:02Z', '2026-08-30T09:30:02Z'
                )
                """).formatted(
                runId, PROJECT, screeningDatasetId, screeningRevisionId,
                SCREENING_PUBLICATION, PROFILE, hash(seed),
                SCREENING_PUBLICATION, SCREENING_PUBLICATION,
                hash(seed + 1), hash(seed + 2)
            ));
            statement.executeUpdate(("""
                INSERT INTO push_quality_dataset_test_run_bindings (
                    run_id, project_id, dataset_id, dataset_revision_id,
                    evaluator_code, evaluator_version_id,
                    evaluator_version_number, artifact_digest,
                    output_schema_digest, binding_fingerprint, created_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', %d, '%s',
                    '%s', '%s', '2026-08-30T09:30:00Z'
                )
                """).formatted(
                runId, PROJECT, screeningDatasetId, screeningRevisionId,
                EVALUATOR, candidateVersion.versionId(),
                candidateVersion.versionNumber(),
                hash(74001), hash(seed + 3),
                hash(seed + 4)
            ));
            statement.executeUpdate(("""
                INSERT INTO push_quality_dataset_test_run_items (
                    run_id, revision_item_id, ordinal, item_snapshot, status,
                    prediction, quality, completed_at, project_id, dataset_id,
                    dataset_revision_id
                ) VALUES (
                    '%s', '%s', 1, '{}', 'COMPLETED',
                    '{"TOV_CULTURAL_REFERENCE_CLARITY":{"decision":"PASS"}}', '{}',
                    '2026-08-30T09:30:02Z', '%s', '%s', '%s'
                )
                """).formatted(
                runId, screeningItemId, PROJECT, screeningDatasetId,
                screeningRevisionId
            ));
        }
    }

    private static void assertPrivateScreeningRevision(
        UUID datasetId,
        UUID revisionId,
        UUID itemId,
        FrameUnit source
    ) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(("""
                 SELECT dataset.purpose AS dataset_purpose,
                        revision.purpose AS revision_purpose,
                        item.id AS item_id,
                        item.push_title,
                        item.push_body,
                        revision_item.input_snapshot ->> 'title' AS snapshot_title,
                        revision_item.input_snapshot ->> 'body' AS snapshot_body,
                        revision_item.input_snapshot ->> 'id' AS source_row_id,
                        revision_item.input_snapshot ->> 'sourceRunId' AS source_run_id,
                        revision_item.input_snapshot
                            ->> 'artifactLocator' AS artifact_locator,
                        revision_item.oracle_snapshot -> 'evaluatorExpectations'
                            -> '%s' ->> 'decision' AS oracle_decision
                   FROM push_quality_datasets dataset
                   JOIN push_quality_dataset_revisions revision
                     ON revision.dataset_id = dataset.id
                   JOIN push_quality_dataset_items item
                     ON item.dataset_id = dataset.id
                   JOIN push_quality_dataset_revision_items revision_item
                     ON revision_item.revision_id = revision.id
                    AND revision_item.item_id = item.id
                  WHERE dataset.id = '%s'
                    AND revision.id = '%s'
                 """).formatted(EVALUATOR, datasetId, revisionId))) {
            assertThat(result.next()).isTrue();
            assertThat(result.getString("dataset_purpose")).isEqualTo("SCREENING");
            assertThat(result.getString("revision_purpose")).isEqualTo("SCREENING");
            assertThat(result.getObject("item_id", UUID.class)).isEqualTo(itemId)
                .isNotEqualTo(source.sourceRowId());
            assertThat(result.getString("push_title"))
                .isEqualTo(source.content().title());
            assertThat(result.getString("push_body"))
                .isEqualTo(source.content().description());
            assertThat(result.getString("snapshot_title"))
                .isEqualTo(source.content().title());
            assertThat(result.getString("snapshot_body"))
                .isEqualTo(source.content().description());
            assertThat(result.getString("source_row_id"))
                .isEqualTo(source.sourceRowId().toString());
            assertThat(result.getString("source_run_id"))
                .isEqualTo(source.sourceRunId().toString());
            assertThat(result.getString("artifact_locator"))
                .isEqualTo(source.artifactLocator());
            assertThat(result.getString("oracle_decision")).isEqualTo("ABSTAIN");
            assertThat(result.next()).isFalse();
        }
    }

    private static void seedReadyPilot(
        UUID pilotId,
        UUID slotId,
        UUID runId,
        int targetSize,
        int seed
    ) throws SQLException {
        UUID datasetId = uuid(71);
        UUID revisionId = uuid(72);
        UUID itemId = uuid(75);
        UUID runPublicationId = uuid(seed + 100_000);
        long runProfileVersion = 1_000_000_000L + seed;
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            if (count("SELECT count(*) FROM push_quality_datasets WHERE id = '"
                + datasetId + "'") == 0) {
                statement.executeUpdate(("""
                    INSERT INTO push_quality_datasets (
                        id, project_id, name, description, purpose, status,
                        revision, created_by, created_at, updated_by, updated_at
                    ) VALUES (
                        '%s', '%s', 'Annotation pilot calibration', '',
                        'CALIBRATION', 'ACTIVE', 1, 'batch-owner',
                        '2026-08-30T09:15:00Z', 'batch-owner',
                        '2026-08-30T09:15:00Z'
                    )
                    """).formatted(datasetId, PROJECT));
                statement.executeUpdate(("""
                    INSERT INTO push_quality_dataset_items (
                        id, project_id, dataset_id, item_name, push_title,
                        push_body, locale, platform, campaign_type,
                        overall_verdict, evaluator_expectations, label_status,
                        lifecycle, revision, created_by, created_at,
                        updated_by, updated_at
                    ) VALUES (
                        '%s', '%s', '%s', 'Calibration row', 'Title', 'Body',
                        'ru', 'PUSH', 'PROMO', 'PASS', '{}', 'ADJUDICATED',
                        'ACTIVE', 1, 'batch-owner', '2026-08-30T09:15:00Z',
                        'batch-owner', '2026-08-30T09:15:00Z'
                    )
                    """).formatted(itemId, PROJECT, datasetId));
                statement.executeUpdate(("""
                    INSERT INTO push_quality_dataset_revisions (
                        id, project_id, dataset_id, revision_number,
                        dataset_revision, purpose, item_count, content_sha256,
                        created_by, created_at
                    ) VALUES (
                        '%s', '%s', '%s', 1, 1, 'CALIBRATION', 1, '%s',
                        'batch-owner', '2026-08-30T09:15:00Z'
                    )
                    """).formatted(
                    revisionId, PROJECT, datasetId, hash(75201)
                ));
                statement.executeUpdate(("""
                    INSERT INTO push_quality_dataset_revision_items (
                        revision_id, item_id, ordinal, item_revision, item_name,
                        input_snapshot, oracle_snapshot, label_status,
                        project_id, dataset_id
                    ) VALUES (
                        '%s', '%s', 1, 1, 'Calibration row',
                        '{"title":"Title","description":"Body"}',
                        '{"label":"PASS"}', 'ADJUDICATED', '%s', '%s'
                    )
                    """).formatted(revisionId, itemId, PROJECT, datasetId));
            }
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
                       "executionConfiguration":{"mechanism":"LLM"}}]',
                    '%s', 'pilot-worker', '2026-08-30T09:19:00Z'
                )
                """).formatted(
                runPublicationId, PROJECT, PROFILE, runProfileVersion,
                EVALUATOR, candidateVersion.versionId(),
                candidateVersion.versionNumber(),
                candidateVersion.artifactDigest(), hash(seed + 20)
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
                    '%s', '%s', '%s', '%s', '%s', '%s', %d, '%s',
                    '{"request":{"profilePublicationId":"%s"},'
                        '"publicationId":"%s"}',
                    'CALIBRATION', 'COMPLETED', 1, 1, 1, 1, 0,
                    '%s', '%s', '{}', 'pilot-worker',
                    '2026-08-30T09:20:00Z', '2026-08-30T09:20:01Z',
                    '2026-08-30T09:20:02Z', '2026-08-30T09:20:02Z'
                )
                """).formatted(
                runId, PROJECT, datasetId, revisionId, runPublicationId,
                PROFILE, runProfileVersion, hash(seed), SCREENING_PUBLICATION,
                runPublicationId, hash(seed + 1), hash(seed + 2)
            ));
            statement.executeUpdate(("""
                INSERT INTO push_quality_dataset_test_run_bindings (
                    run_id, project_id, dataset_id, dataset_revision_id,
                    evaluator_code, evaluator_version_id,
                    evaluator_version_number, artifact_digest,
                    output_schema_digest, binding_fingerprint, created_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', %d, '%s',
                    '%s', '%s', '2026-08-30T09:20:00Z'
                )
                """).formatted(
                runId, PROJECT, datasetId, revisionId, EVALUATOR,
                candidateVersion.versionId(), candidateVersion.versionNumber(),
                candidateVersion.artifactDigest(), hash(seed + 3), hash(seed + 4)
            ));
            statement.executeUpdate(("""
                INSERT INTO push_quality_dataset_test_run_items (
                    run_id, revision_item_id, ordinal, item_snapshot, status,
                    prediction, quality, completed_at, project_id, dataset_id,
                    dataset_revision_id
                ) VALUES (
                    '%s', '%s', 1, '{}', 'COMPLETED',
                    '{"%s":{"decision":"PASS"}}', '{}',
                    '2026-08-30T09:20:02Z', '%s', '%s', '%s'
                )
                """).formatted(
                runId, itemId, EVALUATOR, PROJECT, datasetId, revisionId
            ));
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
                       '%s', '%s', %d, '%s', 1, 0.9, 1000, %d,
                       'REQUESTED', '%s', '%s', 1, 'batch-owner', '%s',
                       '2026-08-30T09:21:00Z', '2026-08-30T09:21:00Z'
                  FROM push_quality_dataset_revision_items item
                 WHERE item.revision_id = '%s'
                 GROUP BY item.revision_id
                """).formatted(
                pilotId, PROJECT, EVALUATOR, POLICY, "f".repeat(64),
                datasetId, revisionId, hash(75201), SCREENING_PUBLICATION,
                candidateVersion.versionId(), candidateVersion.versionNumber(),
                candidateVersion.artifactDigest(), seed, hash(seed + 5),
                hash(seed + 6), uuid(seed), revisionId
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
                    '2026-08-30T09:21:00Z', '2026-08-30T09:21:00Z'
                )
                """).formatted(
                slotId, pilotId, PROJECT, EVALUATOR, POLICY, datasetId,
                revisionId, SCREENING_PUBLICATION, candidateVersion.versionId(),
                candidateVersion.versionNumber(), candidateVersion.artifactDigest(),
                hash(seed + 7), hash(seed + 8)
            ));
            statement.executeUpdate(("""
                UPDATE push_evaluator_quality_annotation_pilots
                   SET status = 'RUN_SLOTS_RESERVED', aggregate_revision = 2,
                       updated_at = '2026-08-30T09:21:01Z'
                 WHERE id = '%s'
                """).formatted(pilotId));
            statement.executeUpdate(("""
                UPDATE push_evaluator_quality_annotation_pilot_slots
                   SET status = 'QUEUED', test_run_id = '%s',
                       run_profile_publication_id = '%s',
                       aggregate_revision = 2,
                       updated_at = '2026-08-30T09:21:02Z'
                 WHERE id = '%s'
                """).formatted(runId, runPublicationId, slotId));
            statement.executeUpdate(("""
                UPDATE push_evaluator_quality_annotation_pilots
                   SET status = 'RUNNING', aggregate_revision = 3,
                       updated_at = '2026-08-30T09:21:03Z'
                 WHERE id = '%s'
                """).formatted(pilotId));
            statement.executeUpdate(("""
                UPDATE push_evaluator_quality_annotation_pilot_slots
                   SET status = 'RUNNING', aggregate_revision = 3,
                       updated_at = '2026-08-30T09:21:04Z'
                 WHERE id = '%s'
                """).formatted(slotId));
            statement.executeUpdate(("""
                UPDATE push_evaluator_quality_annotation_pilot_slots
                   SET status = 'COMPLETED', aggregate_revision = 4,
                       updated_at = '2026-08-30T09:21:05Z'
                 WHERE id = '%s'
                """).formatted(slotId));
            statement.executeUpdate(("""
                UPDATE push_evaluator_quality_annotation_pilots
                   SET status = 'AGGREGATING', aggregate_revision = 4,
                       updated_at = '2026-08-30T09:21:06Z'
                 WHERE id = '%s'
                """).formatted(pilotId));
            statement.executeUpdate(("""
                UPDATE push_evaluator_quality_annotation_pilots
                   SET status = 'READY', ready_snapshot = '{"version":"v1"}',
                       snapshot_hash = '%s', sample_size_method = 'sample-size-v3',
                       target_size = %d, observed_size = 1,
                       remaining_size = %d, aggregate_revision = 5,
                       updated_at = '2026-08-30T09:21:07Z',
                       ready_at = '2026-08-30T09:21:07Z'
                 WHERE id = '%s'
                """).formatted(
                hash(seed + 9), targetSize, Math.max(targetSize - 1, 0), pilotId
            ));
        }
    }

    private static void seedSourceRun() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('73900000-0000-0000-0000-000000000001',
                        'Annotation repository test', 'batch-owner')
                """);
            statement.executeUpdate("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '73900000-0000-0000-0000-000000000003',
                    '73900000-0000-0000-0000-000000000001',
                    'annotation-test', 1, 'PUBLISHED', 'profile-v1',
                    '{}','{}','{}','{}','{}', repeat('a',64), 'batch-owner'
                )
                """);
            statement.executeUpdate("""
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
                    '73900000-0000-0000-0000-000000000004',
                    '73900000-0000-0000-0000-000000000001', 'batch-owner',
                    'AVAILABLE','READY','{}','{}','{}',
                    '73900000-0000-0000-0000-000000000003',1,
                    'COMPLETED',1,1,1,0,95,'PASS',1,
                    '2026-08-30T09:00:00Z','2026-08-30T09:00:00Z',
                    '2026-08-30T09:01:00Z','2026-08-30T09:02:00Z',
                    '2026-08-30T09:02:00Z',
                    '73900000-0000-0000-0000-000000000004','INITIAL',
                    repeat('b',64),repeat('a',64),repeat('c',64),1,
                    '2026-09-30T09:02:00Z','2026-09-30T09:02:00Z',
                    '2027-08-30T09:02:00Z'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    '73900000-0000-0000-0000-000000000010',
                    '73900000-0000-0000-0000-000000000001',
                    '73900000-0000-0000-0000-000000000006', repeat('d',64),
                    'pushquality://projects/73900000-0000-0000-0000-000000000001/runs/73900000-0000-0000-0000-000000000004/normalized/73900000-0000-0000-0000-000000000010',
                    'AVAILABLE','batch-owner','2026-08-30T09:00:00Z',
                    '2026-09-30T09:00:00Z'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, system_verdict,
                    effective_verdict, quality_score, max_severity,
                    requires_human_review, semantic_state, review_state,
                    source_state, content_visibility, display_metrics_json,
                    row_version, review_version, created_at, updated_at
                ) VALUES (
                    '73900000-0000-0000-0000-000000000005',
                    '73900000-0000-0000-0000-000000000001',
                    '73900000-0000-0000-0000-000000000004',1,
                    '73900000-0000-0000-0000-000000000006',
                    repeat('e',64),repeat('d',64),'PASS','PASS',95,'LOW',
                    false,'COMPLETED','UNREVIEWED','AVAILABLE','AVAILABLE','{}',
                    0,0,'2026-08-30T09:00:00Z','2026-08-30T09:02:00Z'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_policy_versions (
                    id, project_id, evaluator_code, version_number, status,
                    task_type, risk_mode, primary_metric, policy_json,
                    content_hash, author_id, created_at, published_at
                ) VALUES (
                    '73900000-0000-0000-0000-000000000002',
                    '73900000-0000-0000-0000-000000000001',
                    'TOV_CULTURAL_REFERENCE_CLARITY',1,'PUBLISHED','BINARY','BALANCED','F1','{}',
                    repeat('f',64),'policy-owner','2026-08-30T08:00:00Z',
                    '2026-08-30T08:01:00Z'
                )
                """);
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
                       "executionConfiguration":{"mechanism":"LLM"}}]',
                    '%s', 'batch-owner', '2026-08-30T09:10:00Z'
                )
                """).formatted(
                SCREENING_PUBLICATION, PROJECT, PROFILE, EVALUATOR,
                candidateVersion.versionId(), candidateVersion.versionNumber(),
                hash(74001), hash(74000)
            ));
        }
    }

    private static void seedAssignmentLoadBatch(UUID batchId, int unitCount)
        throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(("""
                INSERT INTO push_quality_annotation_batches (
                    id, project_id, evaluator_code, policy_version_id,
                    pilot_snapshot_id,
                    source_type, status, sampling_frame_snapshot,
                    sampling_frame_hash, selected_sample_manifest,
                    selected_sample_hash, sampling_design_digest,
                    target_size, selected_size, adjudicated_size,
                    remaining_labels, retention_policy_version,
                    aggregate_revision, created_by, created_at, updated_at,
                    pilot_snapshot, pilot_hash, sample_size_method,
                    sample_size_calculated_at, raw_content_retention_until,
                    retention_hold_active
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s',
                    'PRODUCTION_MONITORING', 'LABELING', '{}', '%s', '{}',
                    '%s', '%s', %d, %d, 0, %d, 'retention-v1', 1,
                    'annotation-load-owner', '2026-08-30T10:30:00Z',
                    '2026-08-30T10:30:00Z',
                    (SELECT ready_snapshot
                       FROM push_evaluator_quality_annotation_pilots
                      WHERE id = '%s'),
                    (SELECT snapshot_hash
                       FROM push_evaluator_quality_annotation_pilots
                      WHERE id = '%s'),
                    (SELECT sample_size_method
                       FROM push_evaluator_quality_annotation_pilots
                      WHERE id = '%s'),
                    (SELECT ready_at
                       FROM push_evaluator_quality_annotation_pilots
                      WHERE id = '%s'),
                    '2026-09-30T10:30:00Z', TRUE
                )
                """).formatted(
                batchId, PROJECT, EVALUATOR, POLICY, LOAD_PILOT,
                hash(91_000), hash(91_001), hash(91_002),
                unitCount, unitCount, unitCount,
                LOAD_PILOT, LOAD_PILOT, LOAD_PILOT, LOAD_PILOT
            ));
            statement.executeUpdate(("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                )
                SELECT md5('annotation-load-revision-' || item)::uuid,
                       '%s',
                       md5('annotation-load-origin-' || item)::uuid,
                       md5('annotation-load-content-a-' || item)
                           || md5('annotation-load-content-b-' || item),
                       'pushquality://projects/%s/runs/%s/normalized/load-'
                           || item,
                       'AVAILABLE', 'annotation-load-owner',
                       '2026-08-30T10:30:00Z', '2026-09-30T10:30:00Z'
                  FROM generate_series(1, %d) AS series(item)
                """).formatted(PROJECT, PROJECT, RUN, unitCount));
            statement.executeUpdate(("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, system_verdict,
                    effective_verdict, quality_score, max_severity,
                    requires_human_review, semantic_state, review_state,
                    source_state, content_visibility, display_metrics_json,
                    row_version, review_version, created_at, updated_at
                )
                SELECT md5('annotation-load-row-' || item)::uuid,
                       '%s', '%s', item + 1,
                       md5('annotation-load-origin-' || item)::uuid,
                       md5('annotation-load-user-a-' || item)
                           || md5('annotation-load-user-b-' || item),
                       md5('annotation-load-content-a-' || item)
                           || md5('annotation-load-content-b-' || item),
                       'PASS', 'PASS', 95, 'LOW', FALSE, 'COMPLETED',
                       'UNREVIEWED', 'AVAILABLE', 'AVAILABLE', '{}', 0, 0,
                       '2026-08-30T10:30:00Z', '2026-08-30T10:30:00Z'
                  FROM generate_series(1, %d) AS series(item)
                """).formatted(PROJECT, RUN, unitCount));
            statement.executeUpdate(("""
                INSERT INTO push_quality_annotation_units (
                    id, batch_id, project_id, evaluator_code,
                    source_run_id, source_row_id, source_row_number, ordinal,
                    frozen_input_hash, stratum, inclusion_probability,
                    sampling_unit_id, cluster_id, sampling_stage,
                    assignment_state, created_at
                )
                SELECT md5('annotation-load-unit-' || item)::uuid,
                       '%s', '%s', '%s', '%s',
                       md5('annotation-load-row-' || item)::uuid,
                       item + 1, item,
                       md5('annotation-load-content-a-' || item)
                           || md5('annotation-load-content-b-' || item),
                       'candidate=PASS|baseline=NONE', 1.0,
                       'load-unit-' || item, 'load-cluster-' || item, 1,
                       'CLAIMED', '2026-08-30T10:30:00Z'
                  FROM generate_series(1, %d) AS series(item)
                """).formatted(batchId, PROJECT, EVALUATOR, RUN, unitCount));
            statement.executeUpdate(("""
                INSERT INTO push_quality_annotation_assignments (
                    id, unit_id, batch_id, project_id, evaluator_code,
                    actor_id, assignment_role, status, lease_token_hash,
                    aggregate_revision, claimed_at, lease_expires_at,
                    submitted_at, attempt, created_at, updated_at
                )
                SELECT md5('annotation-load-assignment-a-' || item)::uuid,
                       md5('annotation-load-unit-' || item)::uuid,
                       '%s', '%s', '%s',
                       'annotation-load-reviewer-a-' || item,
                       'REVIEWER_A', 'SUBMITTED',
                       md5('annotation-load-token-a-' || item)
                           || md5('annotation-load-token-b-' || item),
                       1, '2026-08-30T10:30:00Z',
                       '2026-08-30T11:30:00Z', '2026-08-30T10:31:00Z',
                       1, '2026-08-30T10:30:00Z',
                       '2026-08-30T10:31:00Z'
                  FROM generate_series(1, %d) AS series(item)
                """).formatted(batchId, PROJECT, EVALUATOR, unitCount));
        }
    }

    private static long voteCount() throws SQLException {
        return count("SELECT COUNT(*) FROM push_quality_annotation_votes");
    }

    private static long expiredAssignmentCount() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(("""
                 SELECT count(*)
                   FROM push_quality_annotation_assignments
                  WHERE batch_id = '%s'
                    AND status = 'EXPIRED'
                 """).formatted(BATCH))) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static List<Integer> datasetRevisionNumbers() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(("""
                 SELECT revision_number
                   FROM push_quality_dataset_revisions
                  WHERE dataset_id = '%s'
                  ORDER BY revision_number
                 """).formatted(uuid(30)))) {
            java.util.ArrayList<Integer> values = new java.util.ArrayList<>();
            while (result.next()) values.add(result.getInt(1));
            return values;
        }
    }

    private static long distinctReviewerCount() throws SQLException {
        return count("SELECT COUNT(DISTINCT reviewer_id) FROM push_quality_annotation_votes");
    }

    private static long loadAssignmentCount(UUID batchId) throws SQLException {
        try (Connection connection = connection();
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                 SELECT count(*)
                   FROM push_quality_annotation_assignments
                  WHERE batch_id = ?
                 """)) {
            statement.setObject(1, batchId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getLong(1);
            }
        }
    }

    private static String revisionItemLabel() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT label_status
                   FROM push_quality_dataset_revision_items
                  WHERE revision_id = '73900000-0000-0000-0000-000000000031'
                 """)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static Mono<Void> seedReplayDraft(DatabaseClient database, UUID id) {
        return database.sql("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_state, preflight_status,
                    preflight_summary_json, column_mapping_json, input_snapshot_json,
                    profile_id, profile_version, status, progress, total_rows, processed_rows,
                    partial_failure_count, decision_version, created_at, uploaded_at, updated_at,
                    root_run_id, run_type, input_snapshot_hash, config_fingerprint, source_sha256,
                    version, retention_deadline, source_expires_at, metadata_expires_at
                ) SELECT :id, project_id, owner_id, source_state, preflight_status,
                    preflight_summary_json, column_mapping_json, NULL,
                    NULL, NULL, 'UPLOADED', 0, total_rows, 0,
                    0, decision_version, created_at, uploaded_at, updated_at,
                    :id, run_type, input_snapshot_hash, config_fingerprint, source_sha256,
                    1, retention_deadline, NULL, NULL
                  FROM push_evaluation_runs WHERE id=:source
                """).bind("id", id).bind("source", RUN).fetch().rowsUpdated()
            .doOnNext(updated -> assertThat(updated).isEqualTo(1L)).then();
    }

    private static Mono<Void> startReplayDraft(DatabaseClient database, UUID draftId) {
        return database.sql("""
                UPDATE push_evaluation_runs draft SET status='VALIDATING', started_at=now(),
                    input_snapshot_json='{}'::jsonb, profile_id=test.profile_id,
                    profile_version=test.profile_version
                  FROM push_quality_dataset_test_runs test
                 WHERE draft.id=:id AND test.id=draft.dataset_test_run_id
                   AND test.project_id=draft.project_id AND draft.status='UPLOADED'
                """).bind("id", draftId).fetch().rowsUpdated()
            .doOnNext(updated -> assertThat(updated).isEqualTo(1L)).then();
    }

    private static long count(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static UUID deterministicScreeningDatasetId(UUID batchId) {
        return UUID.nameUUIDFromBytes(
            ("annotation-screening-dataset:" + batchId)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
    }

    private static UUID deterministicScreeningRevisionId(UUID batchId) {
        return UUID.nameUUIDFromBytes(
            ("annotation-screening-revision:" + batchId)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
    }

    private static UUID deterministicScreeningItemId(
        UUID batchId,
        UUID sourceRowId
    ) {
        return UUID.nameUUIDFromBytes(
            ("screening-item:" + batchId + ":" + sourceRowId)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
    }

    private static UUID uuid(int suffix) {
        return UUID.fromString("73900000-0000-0000-0000-" + String.format("%012d", suffix));
    }

    private static String hash(int seed) {
        return String.format("%064x", seed);
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(
                    value.getBytes(java.nio.charset.StandardCharsets.UTF_8)
                )
            );
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
    }
}
