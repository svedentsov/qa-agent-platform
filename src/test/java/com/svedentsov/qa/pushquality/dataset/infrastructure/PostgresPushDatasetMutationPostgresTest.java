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
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationStartService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService;
import com.svedentsov.qa.pushquality.dataset.application.*;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetMutationPort.Identity;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.CreateReadyManifestRevisionCommand;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort.CreateDatasetCommand;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewDecision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.CreateDataset;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.CreateItem;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.ReviewItem;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport;
import com.svedentsov.qa.pushquality.integration.platform.audit.PlatformPushAuditReceiptAdapter;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("push-quality-postgres")
class PostgresPushDatasetMutationPostgresTest {
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID OTHER_PROJECT = UUID.randomUUID();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))
        .withDatabaseName("qa_dataset_mutation_receipts").withUsername("qa").withPassword("qa");
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static PostgresPushDatasetRepository datasets;
    private static PostgresPushDatasetTestRunRepository revisions;
    private static PostgresPushDatasetMutationRepository receipts;
    private static PostgresPushDatasetTemporalMutationRepository temporalDatasets;
    private static PostgresPushDatasetRevisionAllocator temporalRevisionAllocator;
    private static DatabaseClient database;
    private static R2dbcTransactionManager transactionManager;
    private static final PushDatasetAuditPort NOOP_AUDIT = mutation -> Mono.empty();
    private PushProjectScopeAuthorizer projects;
    private PermissionDecisionService permissions;
    private PushDatasetMutationService service;

    @BeforeAll
    static void prepare() throws Exception {
        POSTGRES.start();
        try (var connection = jdbc(); var statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        PushQualityMigrationTestSupport.migrateAllPending(Flyway.configure()
            .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
            .locations("classpath:db/migration").load());
        try (var connection = jdbc(); var statement = connection.createStatement()) {
            statement.execute("INSERT INTO test_case_projects(id, name, created_by) VALUES "
                + "('%s', 'Dataset receipts', 'owner'), ('%s', 'Other receipts', 'owner')"
                .formatted(PROJECT, OTHER_PROJECT));
        }
        var factory = ConnectionFactories.get("r2dbc:postgresql://qa:qa@" + POSTGRES.getHost()
            + ":" + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName());
        database = DatabaseClient.create(factory);
        transactionManager = new R2dbcTransactionManager(factory);
        datasets = new PostgresPushDatasetRepository(database, MAPPER, transactionManager);
        revisions = new PostgresPushDatasetTestRunRepository(database, MAPPER, transactionManager);
        receipts = new PostgresPushDatasetMutationRepository(database, MAPPER, transactionManager);
        temporalDatasets = new PostgresPushDatasetTemporalMutationRepository(database, MAPPER);
        temporalRevisionAllocator = new PostgresPushDatasetRevisionAllocator(database);
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @BeforeEach
    void authorize() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        when(projects.requireProjectAccess(any())).thenReturn(Mono.just(identity("owner")));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        var datasetService = new PushDatasetService(projects, permissions, datasets,
            NOOP_AUDIT, new PushDatasetQualityCalculator(), Clock.systemUTC(), MAPPER, transactionManager);
        var revisionService = new PushDatasetTestRunService(projects, permissions, datasets, revisions,
            mock(PushEvaluatorProfilePublicationPort.class), mock(PushGlobalEvaluatorPort.class),
            mock(PushEvaluatorPromptLineageCompiler.class), mock(PushEvaluationUploadService.class),
            mock(PushEvaluationStartService.class),
            mock(PushArtifactStorePort.class), Clock.systemUTC(), MAPPER,
            mock(PushEvaluatorControlDependencyCapture.class));
        service = new PushDatasetMutationService(projects, permissions, receipts,
            datasetService, revisionService,
            mock(com.svedentsov.qa.pushquality.dataset.application
                .PushDatasetReadyRevisionFreezeService.class),
            NOOP_AUDIT, MAPPER);
    }

    @Test
    void readyFreezeFailsClosedWhenNoCurrentReadyManifestExists() {
        Dataset dataset = createDataset();

        assertThatThrownBy(() -> revisions.createReadyManifestRevision(
            new CreateReadyManifestRevisionCommand(
                UUID.randomUUID(), PROJECT, dataset.id(), dataset.revision(),
                "owner", Instant.now()
            )
        ).block())
            .isInstanceOf(IllegalStateException.class);
        assertThat(revisions.listRevisions(PROJECT, dataset.id())
            .collectList().block()).isEmpty();
    }

    @Test
    void readyManifestFreezePersistsExactTemporalOracleAndDigest() {
        PushDatasetAuditPort audit = canonicalAudit();
        PushDatasetTemporalMutationService temporal = temporalService(audit);
        var created = temporal.createDataset(PROJECT, new CreateDataset(
            "Temporal freeze " + UUID.randomUUID(), "",
            DatasetPurpose.REGRESSION, null, null
        )).block(Duration.ofSeconds(15));
        assertThat(created).isNotNull();

        var item = temporal.createItem(
            PROJECT,
            created.datasetId(),
            created.etag(),
            new CreateItem(temporalInput(), temporalOracle(), LabelStatus.LABELED)
        ).block(Duration.ofSeconds(15));
        assertThat(item).isNotNull();
        var reviewed = reviewService(audit).reviewItem(
            PROJECT,
            created.datasetId(),
            item.itemId(),
            item.etag(),
            new ReviewItem(ReviewDecision.APPROVE, "APPROVED")
        ).block(Duration.ofSeconds(15));
        assertThat(reviewed).isNotNull();

        var published = readyPublicationService(audit).publishReady(
            PROJECT, created.datasetId(), reviewed.etag()
        ).block(Duration.ofSeconds(15));
        assertThat(published).isNotNull();

        var command = new CreateReadyManifestRevisionCommand(
            UUID.randomUUID(), PROJECT, created.datasetId(), published.revision(),
            "owner", Instant.now()
        );
        var frozen = revisions.createReadyManifestRevision(command).block(Duration.ofSeconds(15));
        assertThat(frozen).isNotNull();
        assertThat(frozen.sourceReadyManifestId()).isEqualTo(published.manifestId());
        assertThat(frozen.sourceReadyManifestSha256()).isEqualTo(published.manifestSha256());
        assertThat(revisions.createReadyManifestRevision(command).block(Duration.ofSeconds(15)))
            .isEqualTo(frozen);
        assertThat(revisions.listRevisions(PROJECT, created.datasetId())
            .collectList().block(Duration.ofSeconds(15))).containsExactly(frozen);

        var runtimeItems = revisions.loadRevisionItems(frozen.id())
            .collectList().block(Duration.ofSeconds(15));
        assertThat(runtimeItems).hasSize(1);
        assertThat(runtimeItems.getFirst().oracle().evaluatorExpectations()
            .containsKey("SYNTHETIC_EVALUATOR")).isTrue();
        assertThat(persistedTemporalSnapshotIntegrity(frozen.id())).satisfies(integrity -> {
            assertThat(integrity.manifestLineageMatches()).isTrue();
            assertThat(integrity.itemCountMatches()).isTrue();
            assertThat(integrity.rawOracleMatchesSourceVersion()).isTrue();
            assertThat(integrity.rawOracleHashMatchesSourceVersion()).isTrue();
            assertThat(integrity.rawOracleFieldsPreserved()).isTrue();
            assertThat(integrity.persistedDigestMatches()).isTrue();
        });
    }

    @Test
    void lostAcknowledgementReplaysOriginalDatasetEvenAfterRenameAndArchive() {
        String key = UUID.randomUUID().toString();
        var request = datasetRequest();
        Dataset first = service.createDataset(PROJECT, key, request).block();
        datasets.updateDataset(new PushDatasetPort.UpdateDatasetCommand(PROJECT, first.id(),
            first.revision(), "Renamed " + key, "changed", DatasetStatus.ARCHIVED,
            "owner", Instant.now())).block();
        // A new service invocation models receipt recovery after losing the original response.
        Dataset replay = service.createDataset(PROJECT, key, request).block();
        assertThat(replay).isEqualTo(first);
        assertThat(datasets.findDataset(PROJECT, first.id()).block().status()).isEqualTo(DatasetStatus.ARCHIVED);
    }

    @Test
    void concurrentItemRetriesCreateExactlyOneItemAndOneDatasetRevisionBump() {
        Dataset dataset = createDataset();
        String key = UUID.randomUUID().toString();
        var request = itemRequest("first");
        List<DatasetItem> responses = Flux.range(0, 12)
            .flatMap(ignored -> service.createItem(PROJECT, dataset.id(), key, request), 12)
            .collectList().block(Duration.ofSeconds(30));
        assertThat(responses).hasSize(12).allMatch(responses.getFirst()::equals);
        assertThat(responses.getFirst().oracle()).isEqualTo(request.oracle());
        assertThat(responses.getFirst().oracleVisible()).isTrue();
        assertThat(datasets.listItems(PROJECT, dataset.id()).collectList().block()).hasSize(1);
        assertThat(datasets.findDataset(PROJECT, dataset.id()).block().revision()).isEqualTo(dataset.revision() + 1);
    }

    @Test
    void replayUsesImmutablePublicItemReceiptAfterCurrentItemChanges() {
        Dataset dataset = createDataset();
        String key = UUID.randomUUID().toString();
        var request = itemRequest("first");
        DatasetItem first = service.createItem(PROJECT, dataset.id(), key, request).block();
        datasets.updateItem(new PushDatasetPort.UpdateItemCommand(PROJECT, dataset.id(), first.id(),
            first.revision(), "Renamed item", first.input(), request.oracle(), LabelStatus.REVIEWED,
            ItemLifecycle.ARCHIVED, "owner", Instant.now())).block();
        assertThat(service.createItem(PROJECT, dataset.id(), key, request).block()).isEqualTo(first);
        assertThat(datasets.findItem(PROJECT, dataset.id(), first.id()).block().lifecycle()).isEqualTo(ItemLifecycle.ARCHIVED);
    }

    @Test
    void revisionReceiptSurvivesSubsequentCompositionChangeAndRejectsNewIfMatch() {
        Dataset dataset = createDataset();
        service.createItem(PROJECT, dataset.id(), UUID.randomUUID().toString(), itemRequest("first")).block();
        String ifMatch = "\"push-dataset-" + datasets.findDataset(PROJECT, dataset.id()).block().revision() + "\"";
        String key = UUID.randomUUID().toString();
        var first = service.createRevision(PROJECT, dataset.id(), key, ifMatch).block();
        service.createItem(PROJECT, dataset.id(), UUID.randomUUID().toString(), itemRequest("second")).block();
        assertThat(service.createRevision(PROJECT, dataset.id(), key, ifMatch).block()).isEqualTo(first);
        assertThat(revisions.listRevisions(PROJECT, dataset.id()).collectList().block()).hasSize(1);
        assertConflict(() -> service.createRevision(PROJECT, dataset.id(), key, "\"push-dataset-3\"").block());
    }

    @Test
    void changedWorkingHeadCannotReuseStaleSnapshotAndFreezesExactSuccessorRevision() {
        Dataset dataset = createDataset();
        DatasetItem original = service.createItem(
            PROJECT, dataset.id(), UUID.randomUUID().toString(), itemRequest("original")
        ).block();
        Dataset originalHead = datasets.findDataset(PROJECT, dataset.id()).block();
        var certified = service.createRevision(
            PROJECT, dataset.id(), UUID.randomUUID().toString(),
            "\"push-dataset-" + originalHead.revision() + "\""
        ).block();

        PushInput changedInput = new PushInput(
            "Changed title", "Changed body", "ru-RU", "ANDROID",
            "AI_HELD_OUT_CONTROL", "changed", null, null, null
        );
        DatasetItem changed = datasets.updateItem(new PushDatasetPort.UpdateItemCommand(
            PROJECT, dataset.id(), original.id(), original.revision(), "Changed item",
            changedInput, original.oracle(), LabelStatus.ADJUDICATED,
            ItemLifecycle.ACTIVE, "owner", Instant.now()
        )).block();
        Dataset changedHead = datasets.findDataset(PROJECT, dataset.id()).block();

        var staleFallback = revisions.createRevision(
            new PushDatasetTestRunPort.CreateRevisionCommand(
                UUID.randomUUID(), PROJECT, dataset.id(), originalHead.revision(),
                certified.contentSha256(), "owner", Instant.now()
            )
        ).block();
        assertThat(staleFallback).isNull();

        var successor = service.createRevision(
            PROJECT, dataset.id(), UUID.randomUUID().toString(),
            "\"push-dataset-" + changedHead.revision() + "\""
        ).block();
        assertThat(successor.id()).isNotEqualTo(certified.id());
        assertThat(successor.datasetRevision()).isEqualTo(changedHead.revision());
        assertThat(successor.contentSha256()).isNotEqualTo(certified.contentSha256());
        assertThat(revisions.listRevisions(PROJECT, dataset.id()).collectList().block()).hasSize(2);

        var certifiedItems = revisions.loadRevisionItems(certified.id()).collectList().block();
        var successorItems = revisions.loadRevisionItems(successor.id()).collectList().block();
        assertThat(certifiedItems).singleElement().satisfies(item -> {
            assertThat(item.itemRevision()).isEqualTo(original.revision());
            assertThat(item.name()).isEqualTo(original.name());
            assertThat(item.input()).isEqualTo(original.input());
        });
        assertThat(successorItems).singleElement().satisfies(item -> {
            assertThat(item.itemRevision()).isEqualTo(changed.revision());
            assertThat(item.name()).isEqualTo("Changed item");
            assertThat(item.input()).isEqualTo(changedInput);
        });
    }

    @Test
    void sameKeyWithDifferentPayloadActorProjectDatasetOrOperationConflicts() {
        Dataset dataset = createDataset();
        Dataset otherDataset = createDataset();
        String key = UUID.randomUUID().toString();
        var request = itemRequest("first");
        service.createItem(PROJECT, dataset.id(), key, request).block();
        assertConflict(() -> service.createItem(PROJECT, dataset.id(), key, itemRequest("second")).block());
        assertConflict(() -> service.createItem(PROJECT, otherDataset.id(), key, request).block());
        assertConflict(() -> service.createItem(OTHER_PROJECT, dataset.id(), key, request).block());
        assertConflict(() -> service.createDataset(PROJECT, key, datasetRequest()).block());
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(identity("different-actor")));
        assertConflict(() -> service.createItem(PROJECT, dataset.id(), key, request).block());
        assertThat(datasets.listItems(PROJECT, dataset.id()).collectList().block()).hasSize(1);
        assertThat(datasets.listItems(PROJECT, otherDataset.id()).collectList().block()).isEmpty();
    }

    @Test
    void revokedPermissionOrProjectAccessPreventsReceiptReplay() {
        String key = UUID.randomUUID().toString();
        var request = datasetRequest();
        service.createDataset(PROJECT, key, request).block();
        when(permissions.require(anyString())).thenReturn(Mono.error(new SecurityException("permission revoked")));
        assertThatThrownBy(() -> service.createDataset(PROJECT, key, request).block())
            .isInstanceOf(SecurityException.class).hasMessage("permission revoked");
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.error(new SecurityException("project revoked")));
        assertThatThrownBy(() -> service.createDataset(PROJECT, key, request).block())
            .isInstanceOf(SecurityException.class).hasMessage("project revoked");
    }

    @Test
    void receiptFailureRollsBackMutationAndRetryExecutesOnce() {
        UUID id = UUID.randomUUID();
        String keyHash = id.toString().replace("-", "").repeat(2);
        var command = new CreateDatasetCommand(id, PROJECT, "Rollback " + id, "", DatasetPurpose.REGRESSION,
            "owner", Instant.now());
        var invalid = new Identity(keyHash, "CREATE_DATASET", PROJECT, null, "owner", "invalid hash");
        assertThatThrownBy(() -> receipts.execute(invalid, Dataset.class, () -> datasets.createDataset(command)).block())
            .hasMessageContaining("ck_push_dataset_mutation_receipt_shape");
        assertThat(datasets.findDataset(PROJECT, id).block()).isNull();
        AtomicInteger executions = new AtomicInteger();
        var valid = new Identity(keyHash, "CREATE_DATASET", PROJECT, null, "owner", "a".repeat(64));
        var results = Flux.range(0, 6).flatMap(ignored -> receipts.execute(valid, Dataset.class, () -> {
            executions.incrementAndGet();
            return datasets.createDataset(command).delayElement(Duration.ofMillis(150));
        }), 6).collectList().block(Duration.ofSeconds(30));
        assertThat(executions).hasValue(1);
        assertThat(results).hasSize(6).allMatch(results.getFirst()::equals);
    }

    @Test
    void canonicalDatasetAuditOutboxAndRuntimeReceiptCommitExactlyOnceWithMutationReplay() {
        long outboxBefore = count("""
            SELECT count(*) AS total FROM audit_event_outbox
            WHERE event_type = 'pushquality.dataset.created'
            """);
        long runtimeReceiptBefore = count("""
            SELECT count(*) AS total FROM audit_runtime_source_receipts
            WHERE expected_event_type = 'pushquality.dataset.created'
            """);
        long expectationBefore = count("""
            SELECT count(*) AS total FROM audit_source_expectations
            WHERE expected_event_type = 'pushquality.dataset.created'
            """);
        PushDatasetMutationService audited = mutationService(canonicalAudit());
        String key = UUID.randomUUID().toString();
        CreateDatasetRequest originalRequest = datasetRequest();
        CreateDatasetRequest request = new CreateDatasetRequest(
            originalRequest.name(),
            originalRequest.description(),
            DatasetPurpose.REGRESSION
        );

        Dataset first = audited.createDataset(PROJECT, key, request).block();
        Dataset replay = audited.createDataset(PROJECT, key, request).block();

        assertThat(replay).isEqualTo(first);
        assertThat(count("""
            SELECT count(*) AS total FROM audit_event_outbox outbox
            JOIN audit_runtime_source_receipts receipt
              ON receipt.source_system = outbox.payload_json -> 'source' ->> 'system'
             AND receipt.source_record_type = outbox.payload_json -> 'source' ->> 'recordType'
             AND receipt.source_record_id = outbox.payload_json -> 'source' ->> 'recordId'
             AND receipt.source_sequence = (outbox.payload_json -> 'source' ->> 'sequence')::bigint
             AND receipt.expected_event_type = outbox.event_type
            WHERE outbox.event_type = 'pushquality.dataset.created'
              AND NOT ((outbox.payload_json -> 'metadata') ?| ARRAY[
                  'name', 'description', 'input', 'oracle', 'prompt', 'response'
              ])
            """)).isEqualTo(outboxBefore + 1L);
        assertThat(count("""
            SELECT count(*) AS total FROM audit_event_outbox
            WHERE event_type = 'pushquality.dataset.created'
            """)).isEqualTo(outboxBefore + 1L);
        assertThat(count("""
            SELECT count(*) AS total FROM audit_runtime_source_receipts
            WHERE expected_event_type = 'pushquality.dataset.created'
            """)).isEqualTo(runtimeReceiptBefore + 1L);
        assertThat(count("""
            SELECT count(*) AS total FROM audit_source_expectations
            WHERE expected_event_type = 'pushquality.dataset.created'
            """)).isEqualTo(expectationBefore + 1L);
    }

    @Test
    void failedCanonicalDatasetAuditRollsBackDatasetAndIdempotencyReceipt() {
        CreateDatasetRequest originalRequest = datasetRequest();
        CreateDatasetRequest request = new CreateDatasetRequest(
            originalRequest.name(),
            originalRequest.description(),
            DatasetPurpose.REGRESSION
        );
        long datasetsBefore = datasets.listDatasets(PROJECT).count().block();
        long mutationReceiptsBefore = count("""
            SELECT count(*) AS total FROM push_quality_dataset_mutation_receipts
            WHERE project_id = '%s'
            """.formatted(PROJECT));
        PushDatasetMutationService failing = mutationService(
            ignored -> Mono.error(new IllegalStateException("PUSH_DATASET_AUDIT_WRITE_FAILED"))
        );

        assertThatThrownBy(() -> failing.createDataset(
            PROJECT, UUID.randomUUID().toString(), request
        ).block())
            .hasMessageContaining("PUSH_DATASET_AUDIT_WRITE_FAILED");

        assertThat(datasets.listDatasets(PROJECT).count().block()).isEqualTo(datasetsBefore);
        assertThat(count("""
            SELECT count(*) AS total FROM push_quality_dataset_mutation_receipts
            WHERE project_id = '%s'
            """.formatted(PROJECT))).isEqualTo(mutationReceiptsBefore);
    }

    @Test
    void receiptSchemaRejectsMissingOrNullScopeAndHistoryMutation() throws Exception {
        Dataset dataset = createDataset();
        List<String> malformed = List.of(
            "{\"id\":\"" + UUID.randomUUID() + "\"}",
            "{\"id\":\"" + UUID.randomUUID() + "\",\"projectId\":null}",
            "{\"id\":null,\"projectId\":\"" + PROJECT + "\"}",
            "{\"id\":\"not-an-id\",\"projectId\":\"" + PROJECT + "\"}",
            "{\"id\":\"" + UUID.randomUUID() + "\",\"projectId\":\"" + PROJECT + "\"}",
            "{\"id\":\"" + UUID.randomUUID() + "\",\"projectId\":\"" + PROJECT + "\",\"datasetId\":null}"
        );
        try (var connection = jdbc(); var insert = connection.prepareStatement("""
            INSERT INTO push_quality_dataset_mutation_receipts
                (idempotency_key_hash, operation, project_id, dataset_id, actor_id, request_hash, response_json)
            VALUES (repeat('f', 64), ?, ?, ?, 'owner', repeat('a', 64), ?::jsonb)
            """)) {
            for (int index = 0; index < malformed.size(); index++) {
                insert.setString(1, index < 4 ? "CREATE_DATASET" : "CREATE_ITEM");
                insert.setObject(2, PROJECT);
                insert.setObject(3, index < 4 ? null : dataset.id());
                insert.setString(4, malformed.get(index));
                assertThatThrownBy(insert::executeUpdate)
                    .hasMessageContaining("ck_push_dataset_mutation_receipt_shape");
            }
        }
        try (var connection = jdbc(); var statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeUpdate("""
                UPDATE push_quality_dataset_mutation_receipts SET actor_id = 'changed'
                WHERE response_json ->> 'id' = '%s'
                """.formatted(dataset.id()))).hasMessageContaining("append-only");
            assertThatThrownBy(() -> statement.executeUpdate("""
                DELETE FROM push_quality_dataset_mutation_receipts WHERE response_json ->> 'id' = '%s'
                """.formatted(dataset.id()))).hasMessageContaining("append-only");
        }
    }

    @Test
    void nativeRepositoryReadsExactOracleValuesAndRejectsForeignScopes() throws Exception {
        Dataset dataset = createDataset();
        var request = new CreateItemRequest("Sealed control projection",
            new DatasetInput("Projection title", "Projection body", "Insight title", "Insight description"),
            new Oracle(Decision.PASS, Map.of("CONTROL_VALIDATION", new EvaluatorExpectation(
                Decision.PASS, 0.7, 1.0, List.of("MATCH")))), LabelStatus.ADJUDICATED);
        DatasetItem receipt = service.createItem(PROJECT, dataset.id(), UUID.randomUUID().toString(), request).block();
        assertThat(receipt.oracle()).isEqualTo(request.oracle());
        assertThat(receipt.oracleVisible()).isTrue();

        var own = datasets.findItem(PROJECT, dataset.id(), receipt.id()).block();
        assertThat(own).isNotNull();
        assertThat(own.input().title()).isEqualTo(request.input().title());
        assertThat(own.input().body()).isEqualTo(request.input().body());
        assertThat(own.input().insightTitle()).isEqualTo(request.input().insightTitle());
        assertThat(own.input().insightDescription()).isEqualTo(request.input().insightDescription());
        assertThat(own.input().id()).isNull();
        assertThat(own.input().subjectGroupKey()).isNull();
        assertThat(own.oracle()).isEqualTo(request.oracle());
        assertThat(own.labelStatus()).isEqualTo(LabelStatus.ADJUDICATED);
        assertThat(datasets.findItem(OTHER_PROJECT, dataset.id(), receipt.id()).block()).isNull();
        Dataset otherDataset = createDataset();
        DatasetItem otherItem = service.createItem(PROJECT, otherDataset.id(), UUID.randomUUID().toString(),
            itemRequest("other-scope")).block();
        assertThat(datasets.findItem(PROJECT, dataset.id(), otherItem.id()).block()).isNull();
        assertThat(datasets.findItem(PROJECT, otherDataset.id(), receipt.id()).block()).isNull();
    }

    @Test
    void databaseRejectsDirectMultiEvaluatorExpectationMutation() throws Exception {
        Dataset dataset = createDataset();
        DatasetItem item = service.createItem(PROJECT, dataset.id(), UUID.randomUUID().toString(),
            itemRequest("single-expectation")).block();
        try (var connection = jdbc(); var statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeUpdate("""
                UPDATE push_quality_dataset_items
                   SET evaluator_expectations = '{
                       \"TOV_ALPHA\": {\"decision\": \"PASS\"},
                       \"TOV_BETA\": {\"decision\": \"BLOCK\"}
                   }'::jsonb
                 WHERE id = '%s' AND project_id = '%s' AND dataset_id = '%s'
                """.formatted(item.id(), PROJECT, dataset.id())))
                .hasMessageContaining("PUSH_DATASET_EXPECTATION_CARDINALITY_INVALID");
        }
        assertThat(datasets.findItem(PROJECT, dataset.id(), item.id()).block().oracle().evaluatorExpectations())
            .hasSize(0);
    }

    private Dataset createDataset() {
        return service.createDataset(PROJECT, UUID.randomUUID().toString(), datasetRequest()).block();
    }

    private PushDatasetTemporalMutationService temporalService(PushDatasetAuditPort audit) {
        VersionedDatasetSubjectAdapterRegistry subjects = new VersionedDatasetSubjectAdapterRegistry(
            List.of(new PushMessageEvaluatorDatasetSubjectAdapter())
        );
        return new PushDatasetTemporalMutationService(
            projects,
            permissions,
            temporalDatasets,
            temporalRevisionAllocator,
            subjects,
            new PushDatasetItemCanonicalizationService(
                subjects, code -> Mono.just(true), MAPPER
            ),
            audit,
            Clock.systemUTC(),
            transactionManager
        );
    }

    private PushDatasetReviewCommandService reviewService(PushDatasetAuditPort audit) {
        VersionedDatasetSubjectAdapterRegistry subjects = new VersionedDatasetSubjectAdapterRegistry(
            List.of(new PushMessageEvaluatorDatasetSubjectAdapter())
        );
        return new PushDatasetReviewCommandService(
            projects,
            permissions,
            temporalDatasets,
            temporalRevisionAllocator,
            new PushDatasetItemCanonicalizationService(
                subjects, code -> Mono.just(true), MAPPER
            ),
            new PushDatasetReadinessPolicyCodec(),
            audit,
            Clock.systemUTC(),
            transactionManager
        );
    }

    private PushDatasetReadyPublicationService readyPublicationService(PushDatasetAuditPort audit) {
        return new PushDatasetReadyPublicationService(
            projects,
            permissions,
            temporalDatasets,
            reviewService(audit),
            new PushDatasetReadyManifestFactory(MAPPER),
            new PostgresPushDatasetReadyManifestRepository(
                database, MAPPER, transactionManager
            ),
            audit,
            Clock.systemUTC(),
            transactionManager
        );
    }

    private SnapshotIntegrity persistedTemporalSnapshotIntegrity(UUID revisionId) {
        return database.sql("""
                SELECT r.source_ready_manifest_id = manifest.id
                           AND r.source_ready_manifest_sha256 = manifest.manifest_sha256
                           AS manifest_lineage_matches,
                       count(item.item_id)::integer = r.item_count AS item_count_matches,
                       bool_and(item.source_oracle_snapshot = version.oracle_payload)
                           AS raw_oracle_matches_source_version,
                       bool_and(item.source_oracle_sha256 = version.oracle_sha256)
                           AS raw_oracle_hash_matches_source_version,
                       bool_and(
                           jsonb_typeof(item.source_oracle_snapshot ->
                               'evaluatorExpectations') = 'array'
                           AND jsonb_array_length(item.source_oracle_snapshot ->
                               'evaluatorExpectations') = 1
                           AND item.source_oracle_snapshot #>
                               '{evaluatorExpectations,0,rationale}' IS NOT NULL
                       ) AS raw_oracle_fields_preserved,
                       r.content_sha256 = push_quality_temporal_revision_digest_v920(
                           r.project_id,
                           r.dataset_id,
                           r.dataset_revision,
                           r.purpose,
                           r.source_ready_manifest_id,
                           r.source_ready_manifest_sha256,
                           jsonb_agg(
                               jsonb_build_object(
                                   'ordinal', item.ordinal,
                                   'itemId', item.item_id,
                                   'sourceItemVersionId', item.source_item_version_id,
                                   'itemRevision', item.item_revision,
                                   'itemName', item.item_name,
                                   'inputSnapshot', item.input_snapshot,
                                   'oracleSnapshot', item.oracle_snapshot,
                                   'sourceInputSnapshot', item.source_input_snapshot,
                                   'sourceOracleSnapshot', item.source_oracle_snapshot,
                                   'sourceInputSha256', item.source_input_sha256,
                                   'sourceOracleSha256', item.source_oracle_sha256,
                                   'labelStatus', item.label_status
                               ) ORDER BY item.ordinal
                           )
                       ) AS persisted_digest_matches
                  FROM push_quality_dataset_revisions r
                  JOIN push_quality_dataset_ready_manifests manifest
                    ON manifest.id = r.source_ready_manifest_id
                   AND manifest.project_id = r.project_id
                   AND manifest.dataset_id = r.dataset_id
                  JOIN push_quality_dataset_revision_items item
                    ON item.revision_id = r.id
                   AND item.project_id = r.project_id
                   AND item.dataset_id = r.dataset_id
                  JOIN push_quality_dataset_item_versions version
                    ON version.id = item.source_item_version_id
                   AND version.project_id = item.project_id
                   AND version.dataset_id = item.dataset_id
                   AND version.item_id = item.item_id
                 WHERE r.id = :revisionId
                 GROUP BY r.id, manifest.id
                """)
            .bind("revisionId", revisionId)
            .map((row, ignored) -> new SnapshotIntegrity(
                row.get("manifest_lineage_matches", Boolean.class),
                row.get("item_count_matches", Boolean.class),
                row.get("raw_oracle_matches_source_version", Boolean.class),
                row.get("raw_oracle_hash_matches_source_version", Boolean.class),
                row.get("raw_oracle_fields_preserved", Boolean.class),
                row.get("persisted_digest_matches", Boolean.class)
            ))
            .one()
            .block(Duration.ofSeconds(15));
    }

    private static ObjectNode temporalInput() {
        ObjectNode input = MAPPER.createObjectNode();
        input.put("title", "Synthetic temporal input");
        input.put("body", "Synthetic acceptance body");
        return input;
    }

    private static ObjectNode temporalOracle() {
        ObjectNode oracle = MAPPER.createObjectNode();
        oracle.put("overallVerdict", "PASS");
        ObjectNode expectation = oracle.putArray("evaluatorExpectations").addObject();
        expectation.put("evaluatorCode", "SYNTHETIC_EVALUATOR");
        expectation.put("expectedDecision", "PASS");
        expectation.putObject("expectedScore").put("min", 0.5).put("max", 1.0);
        expectation.putArray("expectedFindingCodes").add("SYNTHETIC_FINDING");
        expectation.put("rationale", "Synthetic immutable snapshot rationale");
        return oracle;
    }

    private record SnapshotIntegrity(
        boolean manifestLineageMatches,
        boolean itemCountMatches,
        boolean rawOracleMatchesSourceVersion,
        boolean rawOracleHashMatchesSourceVersion,
        boolean rawOracleFieldsPreserved,
        boolean persistedDigestMatches
    ) {
    }

    private PushDatasetMutationService mutationService(PushDatasetAuditPort audit) {
        var datasetService = new PushDatasetService(
            projects, permissions, datasets, audit, new PushDatasetQualityCalculator(),
            Clock.systemUTC(), MAPPER, transactionManager
        );
        var revisionService = new PushDatasetTestRunService(
            projects, permissions, datasets, revisions,
            mock(PushEvaluatorProfilePublicationPort.class), mock(PushGlobalEvaluatorPort.class),
            mock(PushEvaluatorPromptLineageCompiler.class), mock(PushEvaluationUploadService.class),
            mock(PushEvaluationStartService.class),
            mock(PushArtifactStorePort.class), Clock.systemUTC(), MAPPER,
            mock(PushEvaluatorControlDependencyCapture.class)
        );
        return new PushDatasetMutationService(
            projects, permissions, receipts, datasetService, revisionService,
            mock(com.svedentsov.qa.pushquality.dataset.application
                .PushDatasetReadyRevisionFreezeService.class),
            audit, MAPPER
        );
    }

    private static PushDatasetAuditPort canonicalAudit() {
        AuditEventFactory factory = new AuditEventFactory(MAPPER, "test");
        AuditTrustedContextResolver contexts = mock(AuditTrustedContextResolver.class);
        TrustedAuditContext context = new TrustedAuditContext(
            new AuditPrincipal(AuditActorType.HUMAN, "owner", null),
            null, null, null, "authenticated", null, null, null,
            new AuditResourceScope(AuditScopeType.PROJECT, PROJECT.toString(), null, PROJECT),
            AuditCorrelation.empty()
        );
        when(contexts.currentIdentity(
            any(AuditResourceScope.class), any(AuditCorrelation.class), isNull(), isNull()
        )).thenReturn(Mono.just(context));
        var writer = new DefaultAuditOutboxWriter(
            factory, new AuditOutboxRepository(database, factory)
        );
        var runtimeReceipts = new PostgresAuditRuntimeSourceReceiptWriter(
            database, new AuditRuntimeSourceReceiptOwnershipValidator()
        );
        return new CanonicalPushDatasetAuditAdapter(
            writer,
            contexts,
            new PushQualityAuditReceiptBoundary(
                new PlatformPushAuditReceiptAdapter(runtimeReceipts),
                transactionManager
            )
        );
    }

    private static CreateDatasetRequest datasetRequest() {
        return new CreateDatasetRequest("Recovery " + UUID.randomUUID(), "control", DatasetPurpose.REGRESSION);
    }

    private static CreateItemRequest itemRequest(String id) {
        return new CreateItemRequest("Control " + id,
            new DatasetInput("Title", "Body", null, null),
            new Oracle(Decision.PASS, Map.of()), LabelStatus.ADJUDICATED);
    }

    private static PushActor identity(String actor) {
        return new PushActor(actor, Optional.of(actor), PushActor.TrustLevel.AUTHENTICATED);
    }

    private static void assertConflict(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(PushQualityFailure.class, error -> {
            assertThat(error.kind()).isEqualTo(CONFLICT);
            assertThat(error.code()).isEqualTo("PUSH_DATASET_MUTATION_IDEMPOTENCY_CONFLICT");
        });
    }

    private static long count(String sql) {
        return database.sql(sql)
            .map((row, metadata) -> row.get("total", Number.class).longValue())
            .one()
            .block();
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
