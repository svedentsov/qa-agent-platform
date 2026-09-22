package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.audit.application.AuditEventFactory;
import com.svedentsov.qa.audit.application.AuditRuntimeSourceReceiptOwnershipValidator;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.application.DefaultAuditOutboxWriter;
import com.svedentsov.qa.audit.domain.*;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRepository;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityAuditReceiptBoundary;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.*;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetRevisionAllocator.Allocated;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.*;
import com.svedentsov.qa.pushquality.integration.platform.audit.PlatformPushAuditReceiptAdapter;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.AdjudicationState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewDecision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.AdjudicateItem;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.CreateDataset;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.CreateItem;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.ReviewItem;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Mono;

import java.sql.*;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("push-quality-postgres")
class PostgresPushDatasetTemporalMutationRepositoryPostgresTest {
    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-09-23T03:10:00Z");
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    )
        .withDatabaseName("dataset_temporal_mutations_v903")
        .withUsername("qa")
        .withPassword("qa");
    private static final ObjectMapper MAPPER = new ObjectMapper()
        .findAndRegisterModules();

    private static PostgresPushDatasetTemporalMutationRepository repository;
    private static PostgresPushDatasetRevisionAllocator allocator;
    private static TransactionalOperator transactions;
    private static DatabaseClient database;
    private static R2dbcTransactionManager transactionManager;

    @BeforeAll
    static void migrateThroughV906() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .target("906")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('%s', 'Temporal mutation writer', 'test')
                """.formatted(PROJECT_ID));
        }
        var factory = ConnectionFactories.get(
            "r2dbc:postgresql://qa:qa@" + POSTGRES.getHost()
                + ":" + POSTGRES.getMappedPort(5432)
                + "/" + POSTGRES.getDatabaseName()
        );
        database = DatabaseClient.create(factory);
        repository = new PostgresPushDatasetTemporalMutationRepository(
            database,
            MAPPER
        );
        allocator = new PostgresPushDatasetRevisionAllocator(database);
        transactionManager = new R2dbcTransactionManager(factory);
        transactions = TransactionalOperator.create(transactionManager);
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void appendOnlyDescriptorAndItemCommandsKeepExactIntervals()
        throws Exception {
        UUID datasetId = UUID.randomUUID();
        UUID initialDescriptorVersionId = UUID.randomUUID();
        CurrentDataset created = inTransaction(repository.create(
            new CreateDatasetCommand(
                PROJECT_ID,
                datasetId,
                initialDescriptorVersionId,
                "dataset-" + datasetId,
                "Temporal dataset",
                "",
                DatasetPurpose.REGRESSION,
                subject(),
                null,
                null,
                "writer",
                NOW
            )
        ));
        assertThat(created.currentRevision()).isEqualTo(1);

        UUID itemId = UUID.randomUUID();
        UUID initialItemVersionId = UUID.randomUUID();
        Long itemRevision = inTransaction(repository.lockCurrent(PROJECT_ID, datasetId)
            .flatMap(current -> allocate(current)
                .flatMap(revision -> repository.appendItem(new CreateItemCommand(
                    current,
                    itemId,
                    initialItemVersionId,
                    "item-" + itemId,
                    revision,
                    input("initial"),
                    expectedResult(),
                    hash('a'),
                    hash('b'),
                    LabelStatus.LABELED,
                    "MANUAL",
                    "writer",
                    NOW.plusSeconds(1)
                )).thenReturn(revision))));
        assertThat(itemRevision).isEqualTo(2L);

        UUID revisedItemVersionId = UUID.randomUUID();
        Long itemPatchRevision = inTransaction(repository.lockCurrent(PROJECT_ID, datasetId)
            .flatMap(current -> repository.lockCurrentItem(
                PROJECT_ID,
                datasetId,
                itemId,
                current.currentRevision()
            ).flatMap(before -> allocate(current)
                .flatMap(revision -> repository.appendItemRevision(
                    new ItemRevisionCommand(
                        current,
                        before,
                        revisedItemVersionId,
                        revision,
                        input("revised"),
                        expectedResult(),
                        hash('c'),
                        hash('d'),
                        before.reviewFacts(),
                        ItemLifecycle.ACTIVE,
                        "PATCH",
                        "writer",
                        NOW.plusSeconds(2)
                    )
                ).thenReturn(revision)))));
        assertThat(itemPatchRevision).isEqualTo(3L);

        UUID archivedDescriptorVersionId = UUID.randomUUID();
        Long archiveRevision = inTransaction(repository.lockCurrent(PROJECT_ID, datasetId)
            .flatMap(current -> allocate(current)
                .flatMap(revision -> repository.appendDescriptor(
                    new DescriptorRevisionCommand(
                        current,
                        archivedDescriptorVersionId,
                        revision,
                        "Archived temporal dataset",
                        "",
                        DatasetStatus.ARCHIVED,
                        "ARCHIVE",
                        "writer",
                        NOW.plusSeconds(3)
                    )
                ).thenReturn(revision))));
        assertThat(archiveRevision).isEqualTo(4L);

        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            assertThat(datasetState(connection, datasetId)).isEqualTo(
                new DatasetState(4, 4, "ARCHIVED")
            );
            assertThat(intervals(
                connection,
                "push_quality_dataset_versions",
                "dataset_id",
                datasetId
            )).containsExactly(
                new Interval(1, 4L),
                new Interval(4, null)
            );
            assertThat(intervals(
                connection,
                "push_quality_dataset_item_versions",
                "item_id",
                itemId
            )).containsExactly(
                new Interval(2, 3L),
                new Interval(3, null)
            );
            assertThatThrownBy(() -> statement.executeUpdate("""
                UPDATE push_quality_dataset_versions
                   SET name = 'mutated'
                 WHERE id = '%s'
                """.formatted(initialDescriptorVersionId)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining(
                    "Temporal dataset versions may only close one open interval"
                );
            assertThatThrownBy(() -> statement.executeUpdate("""
                UPDATE push_quality_dataset_item_versions
                   SET lifecycle = 'ARCHIVED'
                 WHERE id = '%s'
                """.formatted(initialItemVersionId)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining(
                    "Temporal dataset item versions may only close one open interval"
                );
        }
    }

    @Test
    void lifecycleServiceCommitsSafeAuditOutboxFactsAndRollsBackOnAuditFailure()
        throws Exception {
        long datasetsBefore = count("""
            SELECT count(*)
              FROM push_quality_datasets
             WHERE project_id = '%s'
            """.formatted(PROJECT_ID));
        long createdBefore = count("""
            SELECT count(*)
              FROM audit_event_outbox
             WHERE event_type = 'pushquality.dataset.created'
            """);
        long archivedBefore = count("""
            SELECT count(*)
              FROM audit_event_outbox
             WHERE event_type = 'pushquality.dataset.archived'
            """);
        long createdReceiptsBefore = count("""
            SELECT count(*)
              FROM audit_runtime_source_receipts
             WHERE expected_event_type = 'pushquality.dataset.created'
            """);
        long archivedReceiptsBefore = count("""
            SELECT count(*)
              FROM audit_runtime_source_receipts
             WHERE expected_event_type = 'pushquality.dataset.archived'
            """);

        PushDatasetTemporalMutationService service = temporalService(canonicalAudit());
        var created = service.createDataset(PROJECT_ID, new CreateDataset(
            "Audited temporal dataset",
            "",
            DatasetPurpose.REGRESSION,
            null,
            null
        )).block(Duration.ofSeconds(15));
        assertThat(created).isNotNull();
        var archived = service.archiveDataset(
            PROJECT_ID,
            created.datasetId(),
            created.etag()
        ).block(Duration.ofSeconds(15));
        assertThat(archived).isNotNull();
        assertThat(archived.lifecycle()).isEqualTo(DatasetStatus.ARCHIVED);

        try (Connection connection = jdbc()) {
            assertThat(datasetState(connection, created.datasetId())).isEqualTo(
                new DatasetState(2, 2, "ARCHIVED")
            );
        }
        assertThat(count("""
            SELECT count(*)
              FROM audit_event_outbox
             WHERE event_type = 'pushquality.dataset.created'
            """)).isEqualTo(createdBefore + 1);
        assertThat(count("""
            SELECT count(*)
              FROM audit_event_outbox
             WHERE event_type = 'pushquality.dataset.archived'
            """)).isEqualTo(archivedBefore + 1);
        assertThat(count("""
            SELECT count(*)
              FROM audit_runtime_source_receipts
             WHERE expected_event_type = 'pushquality.dataset.created'
            """)).isEqualTo(createdReceiptsBefore + 1);
        assertThat(count("""
            SELECT count(*)
              FROM audit_runtime_source_receipts
             WHERE expected_event_type = 'pushquality.dataset.archived'
            """)).isEqualTo(archivedReceiptsBefore + 1);

        PushDatasetTemporalMutationService failing = temporalService(
            ignored -> Mono.error(new IllegalStateException(
                "PUSH_DATASET_AUDIT_WRITE_FAILED"
            ))
        );
        assertThatThrownBy(() -> failing.createDataset(
            PROJECT_ID,
            new CreateDataset(
                "Rollback temporal dataset",
                "",
                DatasetPurpose.REGRESSION,
                null,
                null
            )
        ).block(Duration.ofSeconds(15))).isInstanceOf(RuntimeException.class);
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_datasets
             WHERE project_id = '%s'
            """.formatted(PROJECT_ID))).isEqualTo(datasetsBefore + 1);
    }

    @Test
    void reviewCommandsPersistSafeTemporalFactsAndAuditReceipts()
        throws Exception {
        long labeledBefore = count("""
            SELECT count(*)
              FROM audit_event_outbox
             WHERE event_type = 'pushquality.dataset.item.labeled'
            """);
        long reviewedBefore = count("""
            SELECT count(*)
              FROM audit_event_outbox
             WHERE event_type = 'pushquality.dataset.item.reviewed'
            """);
        long adjudicatedBefore = count("""
            SELECT count(*)
              FROM audit_event_outbox
             WHERE event_type = 'pushquality.dataset.item.adjudicated'
            """);
        PushDatasetTemporalMutationService temporal = temporalService(
            canonicalAudit()
        );
        var dataset = temporal.createDataset(PROJECT_ID, new CreateDataset(
            "Review temporal dataset",
            "",
            DatasetPurpose.REGRESSION,
            null,
            null
        )).block(Duration.ofSeconds(15));
        assertThat(dataset).isNotNull();
        var item = temporal.createItem(
            PROJECT_ID,
            dataset.datasetId(),
            dataset.etag(),
            new CreateItem(input("review"), expectedResult(), LabelStatus.UNLABELED)
        ).block(Duration.ofSeconds(15));
        assertThat(item).isNotNull();

        PushDatasetReviewCommandService review = reviewService(canonicalAudit());
        var labeled = review.labelItem(
            PROJECT_ID,
            dataset.datasetId(),
            item.itemId(),
            item.etag()
        ).block(Duration.ofSeconds(15));
        assertThat(labeled).isNotNull();
        var conflicted = review.reviewItem(
            PROJECT_ID,
            dataset.datasetId(),
            item.itemId(),
            labeled.etag(),
            new ReviewItem(ReviewDecision.CONFLICT, "CONFLICT_FOUND")
        ).block(Duration.ofSeconds(15));
        assertThat(conflicted).isNotNull();
        var adjudicated = review.adjudicateItem(
            PROJECT_ID,
            dataset.datasetId(),
            item.itemId(),
            conflicted.etag(),
            new AdjudicateItem("CONFLICT_RESOLVED")
        ).block(Duration.ofSeconds(15));
        assertThat(adjudicated).isNotNull();
        assertThat(adjudicated.labelStatus()).isEqualTo(LabelStatus.ADJUDICATED);
        assertThat(adjudicated.reviewState()).isEqualTo(ReviewState.CONFLICT);
        assertThat(adjudicated.adjudicationState())
            .isEqualTo(AdjudicationState.RESOLVED);
        assertThat(review.preflightReadiness(
            PROJECT_ID,
            dataset.datasetId()
        ).block(Duration.ofSeconds(15))).satisfies(preflight -> {
            assertThat(preflight.ready()).isTrue();
            assertThat(preflight.gaps()).isEmpty();
        });

        try (Connection connection = jdbc(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT label_status, review_state, adjudication_state,
                        labeled_by, reviewed_by, review_reason_code,
                        adjudicated_by, adjudication_reason_code
                   FROM push_quality_dataset_item_versions
                  WHERE project_id = '%s'
                    AND dataset_id = '%s'
                    AND item_id = '%s'
                    AND valid_to_revision IS NULL
                 """.formatted(PROJECT_ID, dataset.datasetId(), item.itemId()))) {
            assertThat(result.next()).isTrue();
            assertThat(result.getString("label_status")).isEqualTo("ADJUDICATED");
            assertThat(result.getString("review_state")).isEqualTo("CONFLICT");
            assertThat(result.getString("adjudication_state")).isEqualTo("RESOLVED");
            assertThat(result.getString("labeled_by")).isEqualTo("writer");
            assertThat(result.getString("reviewed_by")).isEqualTo("writer");
            assertThat(result.getString("review_reason_code"))
                .isEqualTo("CONFLICT_FOUND");
            assertThat(result.getString("adjudicated_by")).isEqualTo("writer");
            assertThat(result.getString("adjudication_reason_code"))
                .isEqualTo("CONFLICT_RESOLVED");
        }
        try (Connection connection = jdbc(); Statement statement = connection.createStatement();
             ResultSet constraints = statement.executeQuery("""
                 SELECT pg_get_constraintdef(contract.oid)
                   FROM pg_constraint contract
                  WHERE contract.conrelid =
                        'public.push_quality_dataset_item_versions'::regclass
                    AND contract.conname IN (
                        'ck_push_quality_dataset_item_review_reason_code_v904',
                        'ck_push_quality_dataset_item_adjudication_reason_code_v904'
                    )
                  ORDER BY contract.conname
                 """)) {
            List<String> definitions = new ArrayList<>();
            while (constraints.next()) {
                definitions.add(constraints.getString(1));
            }
            assertThat(definitions).hasSize(2);
            assertThat(definitions).allSatisfy(definition ->
                assertThat(definition).contains("[A-Z][A-Z0-9_]{0,119}")
            );
        }
        try (Connection connection = jdbc()) {
            assertThat(intervals(
                connection,
                "push_quality_dataset_item_versions",
                "item_id",
                item.itemId()
            )).containsExactly(
                new Interval(2, 3L),
                new Interval(3, 4L),
                new Interval(4, 5L),
                new Interval(5, null)
            );
        }
        assertThat(count("""
            SELECT count(*)
              FROM audit_event_outbox
             WHERE event_type = 'pushquality.dataset.item.labeled'
            """)).isEqualTo(labeledBefore + 1);
        assertThat(count("""
            SELECT count(*)
              FROM audit_event_outbox
             WHERE event_type = 'pushquality.dataset.item.reviewed'
            """)).isEqualTo(reviewedBefore + 1);
        assertThat(count("""
            SELECT count(*)
              FROM audit_event_outbox
             WHERE event_type = 'pushquality.dataset.item.adjudicated'
            """)).isEqualTo(adjudicatedBefore + 1);
    }

    @Test
    void readyPublicationWritesOneImmutableManifestReplaysAndRollsBackWithAudit()
        throws Exception {
        long publishedBefore = count("""
            SELECT count(*)
              FROM audit_event_outbox
             WHERE event_type = 'pushquality.dataset.ready.published'
            """);
        PushDatasetTemporalMutationService temporal = temporalService(
            canonicalAudit()
        );
        var dataset = temporal.createDataset(PROJECT_ID, new CreateDataset(
            "Ready publish dataset",
            "",
            DatasetPurpose.REGRESSION,
            null,
            null
        )).block(Duration.ofSeconds(15));
        assertThat(dataset).isNotNull();
        var item = temporal.createItem(
            PROJECT_ID,
            dataset.datasetId(),
            dataset.etag(),
            new CreateItem(
                input("ready"),
                expectedResult(),
                LabelStatus.LABELED
            )
        ).block(Duration.ofSeconds(15));
        assertThat(item).isNotNull();
        var reviewed = reviewService(canonicalAudit()).reviewItem(
            PROJECT_ID,
            dataset.datasetId(),
            item.itemId(),
            item.etag(),
            new ReviewItem(ReviewDecision.APPROVE, "APPROVED")
        ).block(Duration.ofSeconds(15));
        assertThat(reviewed).isNotNull();

        PushDatasetReadyPublicationService publication = readyPublicationService(
            canonicalAudit()
        );
        var published = publication.publishReady(
            PROJECT_ID,
            dataset.datasetId(),
            reviewed.etag()
        ).block(Duration.ofSeconds(15));
        assertThat(published).isNotNull();
        var replay = publication.publishReady(
            PROJECT_ID,
            dataset.datasetId(),
            reviewed.etag()
        ).block(Duration.ofSeconds(15));
        assertThat(replay).isNotNull();
        assertThat(replay.manifestId()).isEqualTo(published.manifestId());
        assertThat(replay.manifestSha256()).isEqualTo(published.manifestSha256());

        assertThat(count("""
            SELECT count(*)
              FROM push_quality_dataset_ready_manifests
             WHERE project_id = '%s'
               AND dataset_id = '%s'
            """.formatted(PROJECT_ID, dataset.datasetId()))).isOne();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_dataset_ready_manifest_items
             WHERE manifest_id = '%s'
            """.formatted(published.manifestId()))).isOne();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_datasets
             WHERE project_id = '%s'
               AND id = '%s'
               AND latest_ready_revision = %s
            """.formatted(
            PROJECT_ID,
            dataset.datasetId(),
            reviewed.revision()
        ))).isOne();
        assertThat(count("""
            SELECT count(*)
              FROM audit_event_outbox
             WHERE event_type = 'pushquality.dataset.ready.published'
            """)).isEqualTo(publishedBefore + 1);

        var rollbackDataset = temporal.createDataset(PROJECT_ID, new CreateDataset(
            "Ready publish rollback dataset",
            "",
            DatasetPurpose.REGRESSION,
            null,
            null
        )).block(Duration.ofSeconds(15));
        assertThat(rollbackDataset).isNotNull();
        var rollbackItem = temporal.createItem(
            PROJECT_ID,
            rollbackDataset.datasetId(),
            rollbackDataset.etag(),
            new CreateItem(
                input("rollback-ready"),
                expectedResult(),
                LabelStatus.LABELED
            )
        ).block(Duration.ofSeconds(15));
        assertThat(rollbackItem).isNotNull();
        var rollbackReviewed = reviewService(canonicalAudit()).reviewItem(
            PROJECT_ID,
            rollbackDataset.datasetId(),
            rollbackItem.itemId(),
            rollbackItem.etag(),
            new ReviewItem(ReviewDecision.APPROVE, "APPROVED")
        ).block(Duration.ofSeconds(15));
        assertThat(rollbackReviewed).isNotNull();

        PushDatasetReadyPublicationService failing = readyPublicationService(
            mutation -> Mono.error(new IllegalStateException(
                "PUSH_DATASET_AUDIT_WRITE_FAILED"
            ))
        );
        assertThatThrownBy(() -> failing.publishReady(
            PROJECT_ID,
            rollbackDataset.datasetId(),
            rollbackReviewed.etag()
        ).block(Duration.ofSeconds(15))).isInstanceOf(RuntimeException.class);
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_dataset_ready_manifests
             WHERE project_id = '%s'
               AND dataset_id = '%s'
            """.formatted(PROJECT_ID, rollbackDataset.datasetId()))).isZero();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_datasets
             WHERE project_id = '%s'
               AND id = '%s'
               AND latest_ready_revision IS NOT NULL
            """.formatted(PROJECT_ID, rollbackDataset.datasetId()))).isZero();
    }

    private static Mono<Long> allocate(CurrentDataset dataset) {
        return allocator.allocate(new PushDatasetRevisionAllocator.AllocateCommand(
            dataset.projectId(),
            dataset.datasetId(),
            dataset.currentRevision(),
            "writer",
            NOW
        )).flatMap(result -> result instanceof Allocated allocated
            ? Mono.just(allocated.revision())
            : Mono.error(new AssertionError("expected one exact successor revision"))
        );
    }

    private static VersionedSubjectSchema subject() {
        return new PushMessageEvaluatorDatasetSubjectAdapter().subjectSchema();
    }

    private static ObjectNode input(String revision) {
        ObjectNode input = MAPPER.createObjectNode();
        input.put("title", "title-" + revision);
        input.put("body", "body-" + revision);
        return input;
    }

    private static ObjectNode expectedResult() {
        ObjectNode result = MAPPER.createObjectNode();
        result.put("overallVerdict", "PASS");
        result.putArray("evaluatorExpectations");
        return result;
    }

    private static String hash(char value) {
        return String.valueOf(value).repeat(64);
    }

    private static <T> T inTransaction(Mono<T> work) {
        return transactions.transactional(work).block(Duration.ofSeconds(15));
    }

    private static DatasetState datasetState(Connection connection, UUID datasetId)
        throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT current_revision, revision, status
                   FROM push_quality_datasets
                  WHERE id = '%s'
                 """.formatted(datasetId))) {
            assertThat(result.next()).isTrue();
            return new DatasetState(
                result.getLong("current_revision"),
                result.getLong("revision"),
                result.getString("status")
            );
        }
    }

    private static List<Interval> intervals(
        Connection connection,
        String table,
        String key,
        UUID id
    ) throws SQLException {
        List<Interval> intervals = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT valid_from_revision, valid_to_revision
                   FROM %s
                  WHERE %s = '%s'
                  ORDER BY valid_from_revision
                 """.formatted(table, key, id))) {
            while (result.next()) {
                intervals.add(new Interval(
                    result.getLong("valid_from_revision"),
                    result.getObject("valid_to_revision", Long.class)
                ));
            }
        }
        return intervals;
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }

    private static long count(String sql) throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static PushDatasetTemporalMutationService temporalService(
        PushDatasetAuditPort audit
    ) {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
            new PushActor("writer", Optional.of("writer"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        VersionedDatasetSubjectAdapterRegistry subjects =
            new VersionedDatasetSubjectAdapterRegistry(List.of(
                new PushMessageEvaluatorDatasetSubjectAdapter()
            ));
        return new PushDatasetTemporalMutationService(
            projects,
            permissions,
            repository,
            allocator,
            subjects,
            new PushDatasetItemCanonicalizationService(
                subjects,
                code -> Mono.just(true),
                MAPPER
            ),
            audit,
            Clock.fixed(NOW, ZoneOffset.UTC),
            transactionManager
        );
    }

    private static PushDatasetReviewCommandService reviewService(
        PushDatasetAuditPort audit
    ) {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
            new PushActor("writer", Optional.of("writer"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        VersionedDatasetSubjectAdapterRegistry subjects =
            new VersionedDatasetSubjectAdapterRegistry(List.of(
                new PushMessageEvaluatorDatasetSubjectAdapter()
            ));
        return new PushDatasetReviewCommandService(
            projects,
            permissions,
            repository,
            allocator,
            new PushDatasetItemCanonicalizationService(
                subjects,
                code -> Mono.just(true),
                MAPPER
            ),
            new PushDatasetReadinessPolicyCodec(),
            audit,
            Clock.fixed(NOW, ZoneOffset.UTC),
            transactionManager
        );
    }

    private static PushDatasetReadyPublicationService readyPublicationService(
        PushDatasetAuditPort audit
    ) {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
            new PushActor("writer", Optional.of("writer"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        return new PushDatasetReadyPublicationService(
            projects,
            permissions,
            repository,
            reviewService(canonicalAudit()),
            new PushDatasetReadyManifestFactory(MAPPER),
            new PostgresPushDatasetReadyManifestRepository(
                database,
                MAPPER,
                transactionManager
            ),
            audit,
            Clock.fixed(NOW, ZoneOffset.UTC),
            transactionManager
        );
    }

    private static PushDatasetAuditPort canonicalAudit() {
        AuditEventFactory factory = new AuditEventFactory(MAPPER, "test");
        AuditTrustedContextResolver contexts = mock(AuditTrustedContextResolver.class);
        TrustedAuditContext context = new TrustedAuditContext(
            new AuditPrincipal(AuditActorType.HUMAN, "writer", null),
            null,
            null,
            null,
            "authenticated",
            null,
            null,
            null,
            new AuditResourceScope(
                AuditScopeType.PROJECT,
                PROJECT_ID.toString(),
                null,
                PROJECT_ID
            ),
            AuditCorrelation.empty()
        );
        when(contexts.currentIdentity(
            any(AuditResourceScope.class),
            any(AuditCorrelation.class),
            isNull(),
            isNull()
        )).thenReturn(Mono.just(context));
        return new CanonicalPushDatasetAuditAdapter(
            new DefaultAuditOutboxWriter(
                factory,
                new AuditOutboxRepository(database, factory)
            ),
            contexts,
            new PushQualityAuditReceiptBoundary(
                new PlatformPushAuditReceiptAdapter(
                    new PostgresAuditRuntimeSourceReceiptWriter(
                        database,
                        new AuditRuntimeSourceReceiptOwnershipValidator()
                    )
                ),
                transactionManager
            )
        );
    }

    private record Interval(long validFromRevision, Long validToRevision) {
    }

    private record DatasetState(
        long currentRevision,
        long revision,
        String status
    ) {
    }
}
