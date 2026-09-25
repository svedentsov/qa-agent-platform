package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetIndependentControlIsolationService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetIndependentControlIsolationPort.Receipt;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory.HeldOutBinding;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.CreateReadyManifestRevisionCommand;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestPort.PublishedManifest;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.dataset.application.PushMessageEvaluatorDatasetSubjectAdapter;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.AdjudicationState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ItemState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewPolicy;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationStatus;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetCorpusService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidencePort;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenDatasetRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenProgramRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityCanonicalizer;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Mono;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushDatasetIndependentControlIsolationMigrationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper()
        .findAndRegisterModules();
    private static final PushEvaluatorQualityCanonicalizer CANONICALIZER =
        new PushEvaluatorQualityCanonicalizer(MAPPER);
    private static final VersionedSubjectSchema SUBJECT_SCHEMA =
        new PushMessageEvaluatorDatasetSubjectAdapter().subjectSchema();
    private static final Duration DB_TIMEOUT = Duration.ofSeconds(30);
    private static final int CONTROL_ITEM_COUNT = 120;
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("dataset_control_isolation_v922")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void migrateThroughV922() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword())
            .locations("classpath:db/migration")
            .target("922")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void v922UpgradesAppliedV921ReceiptValidator() throws Exception {
        try (Connection connection = jdbc();
             PreparedStatement statement = connection.prepareStatement("""
                 SELECT count(*)::INTEGER AS migration_count,
                        bool_and(success) AS all_successful,
                        min(installed_rank) FILTER (WHERE version = '921')
                            AS v921_rank,
                        min(installed_rank) FILTER (WHERE version = '922')
                            AS v922_rank
                   FROM flyway_schema_history
                  WHERE version IN ('921', '922')
                 """)) {
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getInt("migration_count")).isEqualTo(2);
                assertThat(rows.getBoolean("all_successful")).isTrue();
                assertThat(rows.getInt("v921_rank"))
                    .isLessThan(rows.getInt("v922_rank"));
                assertThat(rows.next()).isFalse();
            }
        }
    }

    @Test
    void postgresCanonicalHashMatchesJavaEvidenceContract() throws Exception {
        String json = "{\"z\":\"e\\u0301\",\"a\":0.8500,"
            + "\"n\":[true,null,1e3]}";
        JsonNode value = MAPPER.readTree(json);
        String expectedCanonical = CANONICALIZER.canonicalJson(value);
        String expectedHash = CANONICALIZER.sha256(value);
        try (Connection connection = jdbc();
             Statement role = connection.createStatement()) {
            role.execute("SET ROLE qa_runtime");
            try (PreparedStatement statement = connection.prepareStatement("""
                     SELECT push_quality_dataset_control_canonical_json_v921(
                                CAST(? AS JSONB)
                            ),
                            encode(digest(convert_to(
                                push_quality_dataset_control_canonical_json_v921(
                                    CAST(? AS JSONB)
                                ), 'UTF8'), 'sha256'), 'hex')
                     """)) {
                statement.setString(1, json);
                statement.setString(2, json);
                try (ResultSet rows = statement.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo(expectedCanonical);
                    assertThat(rows.getString(2)).isEqualTo(expectedHash);
                    assertThat(rows.next()).isFalse();
                }
            }
        }
    }

    @Test
    void databaseRejectsReceiptWithoutExactTemporalLineage() {
        String hash = "a".repeat(64);
        assertThatThrownBy(() -> {
            try (Connection connection = jdbc();
                 Statement role = connection.createStatement()) {
                role.execute("SET ROLE qa_runtime");
                try (PreparedStatement statement = connection.prepareStatement("""
                         INSERT INTO
                           push_quality_dataset_control_isolation_receipts_v919 (
                             id, project_id, dataset_id, revision_id,
                             content_sha256, source_ready_manifest_id,
                             source_ready_manifest_sha256,
                             profile_publication_id, evaluator_code,
                             evaluator_version_id, evaluator_version_number,
                             binding_canonical_json, binding_sha256,
                             source_cutoff_at, reference_scope_sha256,
                             reference_count, comparable_reference_count,
                             reviewed_item_count, actor_separation_sha256,
                             evidence_sha256, audit_evidence,
                             audit_evidence_canonical_json, status,
                             idempotency_key_hash, request_fingerprint,
                             issued_by, issued_at
                           ) VALUES (
                             ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                             ?, ?, ?, ?, CAST(? AS JSONB), ?, 'CLEAN', ?, ?,
                             ?, ?
                           )
                         """)) {
                    UUID projectId = UUID.randomUUID();
                    statement.setObject(1, UUID.randomUUID());
                    statement.setObject(2, projectId);
                    statement.setObject(3, UUID.randomUUID());
                    statement.setObject(4, UUID.randomUUID());
                    statement.setString(5, hash);
                    statement.setObject(6, UUID.randomUUID());
                    statement.setString(7, hash);
                    statement.setObject(8, UUID.randomUUID());
                    statement.setString(9, "TEST_EVALUATOR");
                    statement.setObject(10, UUID.randomUUID());
                    statement.setInt(11, 1);
                    statement.setString(12, "{}");
                    statement.setString(13, hash);
                    statement.setObject(14, OffsetDateTime.now(ZoneOffset.UTC));
                    statement.setString(15, hash);
                    statement.setInt(16, 0);
                    statement.setInt(17, 0);
                    statement.setInt(18, 120);
                    statement.setString(19, hash);
                    statement.setString(20, hash);
                    statement.setString(21, "{}");
                    statement.setString(22, "{}");
                    statement.setString(23, hash);
                    statement.setString(24, hash);
                    statement.setString(25, "test-issuer");
                    statement.setObject(26, OffsetDateTime.now(ZoneOffset.UTC));
                    statement.executeUpdate();
                }
            }
        }).isInstanceOf(SQLException.class)
            .hasMessageContaining(
                "PUSH_DATASET_CONTROL_ISOLATION_TEMPORAL_LINEAGE_INVALID"
            );
    }

    @Test
    void issuesAndAdmitsServerDerivedCleanReceiptForTemporalControl()
            throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID descriptorVersionId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        UUID manifestId = UUID.randomUUID();
        Instant seededAt = Instant.now().minusSeconds(90);
        EvaluatorVersion evaluator;
        List<ItemState> itemStates;
        try (Connection connection = jdbc()) {
            insertProject(connection, projectId);
            evaluator = selectEvaluatorVersion(connection);
            seedPublishedProfile(connection, projectId, profileId,
                publicationId, evaluator);
            itemStates = seedHeldOutDataset(connection, projectId, datasetId,
                descriptorVersionId, evaluator, seededAt);
        }

        var connectionFactory = ConnectionFactories.get(
            "r2dbc:postgresql://qa:qa@" + POSTGRES.getHost()
                + ":" + POSTGRES.getMappedPort(5432)
                + "/" + POSTGRES.getDatabaseName()
        );
        DatabaseClient database = DatabaseClient.create(connectionFactory);
        R2dbcTransactionManager transactions =
            new R2dbcTransactionManager(connectionFactory);
        var readyRepository = new PostgresPushDatasetReadyManifestRepository(
            database, MAPPER, transactions);
        var runs = new PostgresPushDatasetTestRunRepository(
            database, MAPPER, transactions);
        var receipts = new PostgresPushDatasetIndependentControlIsolationRepository(
            database, MAPPER, transactions);
        var programs = new PostgresPushGoldenProgramRepository(
            database, MAPPER, transactions);
        var corpus = new PushGoldenDatasetCorpusService(
            mock(PushProjectScopeAuthorizer.class),
            mock(PermissionDecisionService.class),
            new PostgresPushGoldenDatasetRepository(
                database, MAPPER, transactions),
            mock(PushArtifactStorePort.class),
            mock(PushCsvParserPort.class),
            MAPPER,
            mock(PushGoldenIsolationEvidencePort.class)
        );

        var factory = new PushDatasetReadyManifestFactory(MAPPER);
        var heldOutBinding = new HeldOutBinding(
            evaluator.code(), evaluator.versionId(),
            Map.of("binding", "fixture"), Map.of("manifest", "fixture")
        );
        Instant publishedAt = seededAt.plusSeconds(15);
        var ready = factory.prepare(new PushDatasetReadyManifestFactory
            .PublishRequest(
                manifestId, projectId, datasetId, descriptorVersionId, 1,
                DatasetPurpose.HELD_OUT, SUBJECT_SCHEMA.subjectType(),
                SUBJECT_SCHEMA.adapterVersion(), SUBJECT_SCHEMA.inputSchema(),
                SUBJECT_SCHEMA.expectedOutputSchema(),
                SUBJECT_SCHEMA.oracleSchema(), SUBJECT_SCHEMA.metricSet(),
                "review-policy-v1", "coverage-policy-v1", heldOutBinding,
                Map.of(), Map.of(), new ReviewPolicy(false, Set.of(), Map.of()),
                itemStates, "independent-reviewer", publishedAt
            ));
        PublishedManifest published = readyRepository.publish(ready)
            .block(DB_TIMEOUT);
        assertThat(published).isNotNull();
        assertThat(published.created()).isTrue();

        Instant revisionCreatedAt = publishedAt.plusSeconds(10);
        var revision = runs.createReadyManifestRevision(
            new CreateReadyManifestRevisionCommand(
                UUID.randomUUID(), projectId, datasetId, 1,
                "independent-reviewer", revisionCreatedAt
            )
        ).block(DB_TIMEOUT);
        assertThat(revision).isNotNull();
        assertThat(revision.itemCount()).isEqualTo(CONTROL_ITEM_COUNT);
        assertThat(revision.sourceReadyManifestId()).isEqualTo(manifestId);
        assertThat(revision.sourceReadyManifestSha256())
            .isEqualTo(ready.manifestSha256());

        PushActor reviewer = new PushActor(
            "control-issuer-id", Optional.of("control-issuer"),
            PushActor.TrustLevel.AUTHENTICATED
        );
        PushProjectScopeAuthorizer projectScope =
            mock(PushProjectScopeAuthorizer.class);
        when(projectScope.requireProjectAccess(projectId))
            .thenReturn(Mono.just(reviewer));
        PermissionDecisionService permissions =
            mock(PermissionDecisionService.class);
        when(permissions.require(anyString())).thenReturn(Mono.empty());

        var testRunService = new PushDatasetTestRunService(
            projectScope, permissions, mock(com.svedentsov.qa.pushquality
                .dataset.application.PushDatasetPort.class), runs,
            mock(com.svedentsov.qa.pushquality.application
                .PushEvaluatorProfilePublicationPort.class),
            mock(com.svedentsov.qa.pushquality.application
                .PushGlobalEvaluatorPort.class),
            mock(com.svedentsov.qa.pushquality.application
                .PushEvaluatorPromptLineageCompiler.class),
            mock(com.svedentsov.qa.pushquality.application
                .run.PushEvaluationUploadService.class),
            mock(com.svedentsov.qa.pushquality.application
                .run.PushEvaluationStartService.class),
            mock(PushArtifactStorePort.class), Clock.systemUTC(), MAPPER,
            mock(com.svedentsov.qa.pushquality.application
                .PushEvaluatorControlDependencyCapture.class)
        );
        var cleanRevision = testRunService.attestContamination(
            projectId, datasetId, revision.id(), "clean-attestation-key-001",
            new com.svedentsov.qa.pushquality.dataset.domain
                .PushDatasetTestRunContracts.ContaminationAttestationRequest(
                    ContaminationStatus.CLEAN, null,
                    "Synthetic isolated PostgreSQL receipt fixture."
                )
        ).block(DB_TIMEOUT);
        assertThat(cleanRevision).isNotNull();
        assertThat(cleanRevision.contaminationStatus())
            .isEqualTo(ContaminationStatus.CLEAN);

        PushDatasetIndependentControlIsolationService issuer =
            new PushDatasetIndependentControlIsolationService(
                projectScope, permissions, receipts, runs, programs, corpus,
                MAPPER, Clock.systemUTC()
            );
        Receipt receipt = issuer.attest(projectId, datasetId, revision.id(),
                publicationId, "positive-receipt-key-0001")
            .block(DB_TIMEOUT);

        assertThat(receipt).isNotNull();
        assertThat(receipt.status()).isEqualTo("CLEAN");
        assertThat(receipt.reviewedItemCount()).isEqualTo(CONTROL_ITEM_COUNT);
        assertThat(receipt.auditEvidence().path("sourceCount").asInt())
            .isEqualTo(CONTROL_ITEM_COUNT);
        assertThat(receipt.auditEvidence().path("containsSourceContent")
            .asBoolean(true)).isFalse();
        assertThat(receipt.auditEvidence().path("checks")).hasSize(5);
        assertThat(receipt.referenceCount()).isZero();
        assertThat(runs.hasIndependentControlIsolation(
            projectId, datasetId, revision.id(), revision.contentSha256(),
            publicationId, evaluator.code(), evaluator.versionId(),
            evaluator.versionNumber(), receipt.bindingSha256()
        ).block(DB_TIMEOUT)).isTrue();
    }

    @Test
    void isolationCensusRetainsPriorTemporalInputAfterIdentityEdit()
            throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID sourceDatasetId = UUID.randomUUID();
        UUID controlDatasetId = UUID.randomUUID();
        UUID controlRevisionId = UUID.randomUUID();
        EvaluatorVersion evaluator;
        try (Connection connection = jdbc()) {
            insertProject(connection, projectId);
            evaluator = selectEvaluatorVersion(connection);
            seedHeldOutDataset(connection, projectId, sourceDatasetId,
                UUID.randomUUID(), evaluator,
                Instant.now().minusSeconds(90));
            try (PreparedStatement edit = connection.prepareStatement("""
                    UPDATE push_quality_dataset_items
                       SET push_title = 'revised title',
                           push_body = 'revised body',
                           updated_by = 'receipt-pg-test',
                           updated_at = now()
                     WHERE project_id = ? AND dataset_id = ?
                       AND item_name = ?
                    """)) {
                edit.setObject(1, projectId);
                edit.setObject(2, sourceDatasetId);
                edit.setString(3, "synthetic-item-" + letters(1));
                assertThat(edit.executeUpdate()).isEqualTo(1);
            }
        }

        var connectionFactory = ConnectionFactories.get(
            "r2dbc:postgresql://qa:qa@" + POSTGRES.getHost()
                + ":" + POSTGRES.getMappedPort(5432)
                + "/" + POSTGRES.getDatabaseName()
        );
        DatabaseClient database = DatabaseClient.create(connectionFactory);
        R2dbcTransactionManager transactions =
            new R2dbcTransactionManager(connectionFactory);
        var corpus = new PushGoldenDatasetCorpusService(
            mock(PushProjectScopeAuthorizer.class),
            mock(PermissionDecisionService.class),
            new PostgresPushGoldenDatasetRepository(
                database, MAPPER, transactions),
            mock(PushArtifactStorePort.class),
            mock(PushCsvParserPort.class), MAPPER,
            mock(PushGoldenIsolationEvidencePort.class)
        );
        List<NormalizedContent> controls = new ArrayList<>(
            CONTROL_ITEM_COUNT);
        controls.add(new NormalizedContent(
            "subject " + letters(1),
            "message " + reverseLetters(1), null, null
        ));
        for (int index = 1; index < CONTROL_ITEM_COUNT; index++) {
            controls.add(new NormalizedContent(
                "independent " + letters(index + 1),
                "control " + reverseLetters(index + 1), null, null
            ));
        }
        assertThatThrownBy(() -> corpus.auditStandaloneIndependentControl(
                projectId, UUID.randomUUID(), binding(evaluator),
                controlDatasetId, controlRevisionId, controls,
                Instant.now()
            ).block(DB_TIMEOUT))
            .hasMessageContaining("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP");
    }

    private static void insertProject(Connection connection, UUID projectId)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES (?, ?, 'receipt-pg-test')
                """)) {
            statement.setObject(1, projectId);
            statement.setString(2, "control-receipt-" + projectId);
            statement.executeUpdate();
        }
    }

    private static EvaluatorVersion selectEvaluatorVersion(
            Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT definition.evaluator_code, version.id,
                       version.version_number, version.content_digest
                  FROM push_evaluator_template_definitions definition
                  JOIN push_evaluator_template_versions version
                    ON version.id = definition.current_version_id
                   AND version.evaluator_code = definition.evaluator_code
                 WHERE definition.lifecycle_state = 'ACTIVE'
                 ORDER BY definition.evaluator_code
                 LIMIT 1
                """); ResultSet rows = statement.executeQuery()) {
            if (!rows.next()) {
                throw new IllegalStateException(
                    "PUSH_DATASET_CONTROL_TEST_EVALUATOR_UNAVAILABLE");
            }
            return new EvaluatorVersion(rows.getString(1), rows.getObject(2,
                UUID.class), rows.getInt(3), rows.getString(4));
        }
    }

    private static void seedPublishedProfile(
            Connection connection,
            UUID projectId,
            UUID profileId,
            UUID publicationId,
            EvaluatorVersion evaluator
    ) throws Exception {
        ObjectNode binding = binding(evaluator);
        ArrayNode bindings = MAPPER.createArrayNode();
        bindings.add(binding);
        for (int index = 1; index < 97; index++) {
            ObjectNode other = binding.deepCopy();
            other.put("evaluatorCode", "TEST_OTHER_" + letters(index));
            other.put("evaluatorVersionId", UUID.randomUUID().toString());
            other.put("evaluatorVersion", index + 1);
            bindings.add(other);
        }
        try (PreparedStatement profile = connection.prepareStatement("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (?, ?, 'receipt integration fixture', 1,
                    'PUBLISHED', 'push-evaluation-profile-v1', '{}'::jsonb,
                    '{}'::jsonb, '{}'::jsonb, '{}'::jsonb, '{}'::jsonb,
                    repeat('e', 64), 'receipt-pg-test')
                """);
             PreparedStatement publication = connection.prepareStatement("""
                INSERT INTO push_evaluator_profile_publications (
                    id, project_id, profile_id, profile_version,
                    publication_version, evaluator_bindings_json,
                    execution_plan_digest, published_by, published_at
                ) VALUES (?, ?, ?, 1,
                    'push-evaluator-profile-v1-publication-v1',
                    CAST(? AS jsonb), repeat('f', 64), 'receipt-pg-test', ?)
                """)) {
            profile.setObject(1, profileId);
            profile.setObject(2, projectId);
            profile.executeUpdate();
            publication.setObject(1, publicationId);
            publication.setObject(2, projectId);
            publication.setObject(3, profileId);
            publication.setString(4, MAPPER.writeValueAsString(bindings));
            publication.setObject(5, OffsetDateTime.now(ZoneOffset.UTC));
            publication.executeUpdate();
        }
    }

    private static ObjectNode binding(EvaluatorVersion evaluator) {
        ObjectNode binding = MAPPER.createObjectNode();
        binding.put("evaluatorCode", evaluator.code());
        binding.put("evaluatorVersionId", evaluator.versionId().toString());
        binding.put("evaluatorVersion", evaluator.versionNumber());
        binding.put("definitionDigest", evaluator.contentDigest());
        ObjectNode execution = binding.putObject("executionConfiguration");
        ArrayNode inputs = execution.putArray("inputs");
        inputs.addObject().put("source", "TITLE");
        inputs.addObject().put("source", "DESCRIPTION");
        return binding;
    }

    private static List<ItemState> seedHeldOutDataset(
            Connection connection,
            UUID projectId,
            UUID datasetId,
            UUID descriptorVersionId,
            EvaluatorVersion evaluator,
            Instant createdAt
    ) throws Exception {
        String datasetKey = "held-out-" + datasetId;
        try (PreparedStatement dataset = connection.prepareStatement("""
                INSERT INTO push_quality_datasets (
                    id, project_id, name, description, purpose, status,
                    revision, dataset_key, current_revision,
                    target_evaluator_code, anchor_evaluator_version_id,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (?, ?, ?, '', 'HELD_OUT', 'ACTIVE', 1, ?, 1,
                    ?, ?, 'receipt-pg-test', ?, 'receipt-pg-test', ?)
                """)) {
            dataset.setObject(1, datasetId);
            dataset.setObject(2, projectId);
            dataset.setString(3, datasetKey);
            dataset.setString(4, datasetKey);
            dataset.setString(5, evaluator.code());
            dataset.setObject(6, evaluator.versionId());
            dataset.setObject(7, OffsetDateTime.ofInstant(createdAt,
                ZoneOffset.UTC));
            dataset.setObject(8, OffsetDateTime.ofInstant(createdAt,
                ZoneOffset.UTC));
            dataset.executeUpdate();
        }
        seedDescriptor(connection, projectId, datasetId,
            descriptorVersionId, createdAt);

        List<ItemState> states = new ArrayList<>(CONTROL_ITEM_COUNT);
        try (PreparedStatement item = connection.prepareStatement("""
                INSERT INTO push_quality_dataset_items (
                    id, project_id, dataset_id, item_name, push_title,
                    push_body, locale, platform, campaign_type,
                    overall_verdict, evaluator_expectations, label_status,
                    lifecycle, revision, created_by, created_at, updated_by,
                    updated_at, item_key
                ) VALUES (?, ?, ?, ?, ?, ?, 'und', 'TEST', 'TEST', 'PASS',
                    '{}'::jsonb, 'REVIEWED', 'ACTIVE', 1,
                    'receipt-pg-test', ?, 'receipt-pg-test', ?, ?)
                """);
             PreparedStatement version = connection.prepareStatement("""
                INSERT INTO push_quality_dataset_item_versions (
                    id, project_id, dataset_id, item_id, revision,
                    valid_from_revision, valid_to_revision, input_payload,
                    oracle_payload, metadata, label_status, review_state,
                    adjudication_state, lifecycle, source_type, input_sha256,
                    oracle_sha256, normalized_search_text, change_type,
                    change_summary, created_by, created_at, labeled_by,
                    labeled_at, reviewed_by, reviewed_at, adjudicated_by,
                    adjudicated_at
                ) VALUES (?, ?, ?, ?, 1, 1, NULL, CAST(? AS jsonb),
                    CAST(? AS jsonb), '{}'::jsonb, 'REVIEWED', 'APPROVED',
                    'NOT_REQUIRED', 'ACTIVE', 'MANUAL', ?, ?, ?, 'CREATE',
                    '', 'receipt-pg-test', ?, 'labeler', ?, 'reviewer', ?,
                    NULL, NULL)
                """)) {
            for (int index = 1; index <= CONTROL_ITEM_COUNT; index++) {
                UUID itemId = UUID.randomUUID();
                UUID itemVersionId = UUID.randomUUID();
                String key = letters(index);
                String title = "subject " + key;
                String body = "message " + reverseLetters(index);
                ObjectNode input = MAPPER.createObjectNode()
                    .put("title", title)
                    .put("body", body)
                    .put("locale", "und")
                    .put("platform", "TEST")
                    .put("campaignType", "TEST");
                ObjectNode expectation = MAPPER.createObjectNode()
                    .put("evaluatorCode", evaluator.code())
                    .put("expectedDecision", "PASS");
                expectation.set("expectedFindingCodes",
                    MAPPER.createArrayNode());
                ObjectNode oracle = MAPPER.createObjectNode()
                    .put("overallVerdict", "PASS");
                ArrayNode expectations = MAPPER.createArrayNode();
                expectations.add(expectation);
                oracle.set("evaluatorExpectations", expectations);
                String inputJson = MAPPER.writeValueAsString(input);
                String oracleJson = MAPPER.writeValueAsString(oracle);
                String inputHash = CANONICALIZER.sha256(input);
                String oracleHash = CANONICALIZER.sha256(oracle);
                OffsetDateTime timestamp = OffsetDateTime.ofInstant(
                    createdAt, ZoneOffset.UTC);

                item.setObject(1, itemId);
                item.setObject(2, projectId);
                item.setObject(3, datasetId);
                item.setString(4, "synthetic-item-" + key);
                item.setString(5, title);
                item.setString(6, body);
                item.setObject(7, timestamp);
                item.setObject(8, timestamp);
                item.setString(9, "synthetic-key-" + key);
                item.executeUpdate();

                version.setObject(1, itemVersionId);
                version.setObject(2, projectId);
                version.setObject(3, datasetId);
                version.setObject(4, itemId);
                version.setString(5, inputJson);
                version.setString(6, oracleJson);
                version.setString(7, inputHash);
                version.setString(8, oracleHash);
                version.setString(9, title + " " + body);
                version.setObject(10, timestamp);
                version.setObject(11, timestamp);
                version.setObject(12, timestamp);
                version.executeUpdate();

                states.add(new ItemState(
                    itemId, itemVersionId, 1, ItemLifecycle.ACTIVE,
                    LabelStatus.REVIEWED, ReviewState.APPROVED,
                    AdjudicationState.NOT_REQUIRED, "labeler", "reviewer",
                    null, true, true, true, true, Set.of("CONTROL"),
                    inputHash, oracleHash, CANONICALIZER.sha256("slice-" + key)
                ));
            }
        }
        return List.copyOf(states);
    }

    private static void seedDescriptor(
            Connection connection,
            UUID projectId,
            UUID datasetId,
            UUID descriptorVersionId,
            Instant createdAt
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO push_quality_dataset_versions (
                    id, project_id, dataset_id, revision,
                    valid_from_revision, valid_to_revision, name,
                    description, purpose, status, subject_type,
                    adapter_version, input_schema_id, input_schema_version,
                    input_schema_fingerprint, expected_output_schema_id,
                    expected_output_schema_version,
                    expected_output_schema_fingerprint, oracle_schema_id,
                    oracle_schema_version, oracle_schema_fingerprint,
                    metric_set_id, metric_set_version, metric_set_fingerprint,
                    review_policy, coverage_policy, metadata, change_type,
                    change_summary, created_by, created_at
                ) VALUES (?, ?, ?, 1, 1, NULL, 'held-out test descriptor',
                    '', 'HELD_OUT', 'DRAFT', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, '{}'::jsonb, '{}'::jsonb, '{}'::jsonb,
                    'CREATE', '', 'receipt-pg-test', ?)
                """)) {
            statement.setObject(1, descriptorVersionId);
            statement.setObject(2, projectId);
            statement.setObject(3, datasetId);
            statement.setString(4, SUBJECT_SCHEMA.subjectType());
            statement.setInt(5, SUBJECT_SCHEMA.adapterVersion());
            statement.setString(6, SUBJECT_SCHEMA.inputSchema().schemaId());
            statement.setInt(7, SUBJECT_SCHEMA.inputSchema().version());
            statement.setString(8,
                SUBJECT_SCHEMA.inputSchema().fingerprint());
            statement.setString(9,
                SUBJECT_SCHEMA.expectedOutputSchema().schemaId());
            statement.setInt(10,
                SUBJECT_SCHEMA.expectedOutputSchema().version());
            statement.setString(11,
                SUBJECT_SCHEMA.expectedOutputSchema().fingerprint());
            statement.setString(12,
                SUBJECT_SCHEMA.oracleSchema().schemaId());
            statement.setInt(13,
                SUBJECT_SCHEMA.oracleSchema().version());
            statement.setString(14,
                SUBJECT_SCHEMA.oracleSchema().fingerprint());
            statement.setString(15,
                SUBJECT_SCHEMA.metricSet().schemaId());
            statement.setInt(16,
                SUBJECT_SCHEMA.metricSet().version());
            statement.setString(17,
                SUBJECT_SCHEMA.metricSet().fingerprint());
            statement.setObject(18, OffsetDateTime.ofInstant(createdAt,
                ZoneOffset.UTC));
            statement.executeUpdate();
        }
    }

    private static String letters(int value) {
        StringBuilder result = new StringBuilder();
        int remaining = value;
        do {
            result.append((char) ('a' + remaining % 26));
            remaining = remaining / 26;
        } while (remaining > 0);
        return result.reverse().toString();
    }

    private static String reverseLetters(int value) {
        return new StringBuilder(letters(value)).reverse().append("q").toString();
    }

    private record EvaluatorVersion(
        String code,
        UUID versionId,
        int versionNumber,
        String contentDigest
    ) { }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
