package com.svedentsov.qa.orchestration.runtime.workspace.testdata.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.AllowedEnvironmentContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DataField;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DataSchemaContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.FieldType;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.PrivacyPolicyContext;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.PostgresTestDataJourneyRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataFailureCode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataJourneyException;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataJourneyService;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.ALLOWED_ENVIRONMENT_VERSION;
import static com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DATA_SCHEMA_VERSION;
import static com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.PRIVACY_POLICY_VERSION;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * PostgreSQL-проверка J6: базовая схема V413 и актуальная контурная миграция V826.
 * Последующие миграции каталога push-проверок требуют данных конкретной установки
 * и не являются частью схемы J6; полный rollout проверяется отдельно на 8080.
 * Данные проходят тот же сервис, шлюз, проверку целостности, квитанции и удаление,
 * которые использует приложение; вручную создаётся только отдельный просроченный
 * набор для детерминированной проверки фонового удаления без ожидания по часам.
 */
@Testcontainers(disabledWithoutDocker = true)
class PostgresLocalJ6TestDataGatewayPostgresTest {

    private static final DockerImageName PGVECTOR_IMAGE = DockerImageName
        .parse("pgvector/pgvector:pg16")
        .asCompatibleSubstituteFor("postgres");

    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final String TENANT = "tenant-j6-local";
    private static final String REQUESTER = "qa-user";
    private static final String ENVIRONMENT_ID = "j6-local-isolated";

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(PGVECTOR_IMAGE)
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa")
        .withCommand("postgres", "-c", "log_min_messages=panic", "-c", "log_min_error_statement=panic")
        .waitingFor(org.testcontainers.containers.wait.strategy.Wait.forListeningPort());

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final TestDataHashing hashing = new TestDataHashing(mapper);

    @Test
    void fullLifecycleSurvivesRestartAndRejectsConflictTamperAndResidualData() throws Exception {
        migrate();
        Scope scope = new Scope(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), TENANT,
            UUID.randomUUID(), UUID.randomUUID());
        try (Connection connection = connection()) {
            seedWorkspace(connection, scope);
        }

        Instant requestedAt = Instant.now().minusSeconds(5).truncatedTo(ChronoUnit.MICROS);
        LifecycleInput input = lifecycleInput(scope, requestedAt, "j6-local-plan");
        GatewayRuntime firstRuntime = runtime();

        assertThat(firstRuntime.gateway().resolveScope(
            scope.workspaceId(), scope.tenantId(), scope.projectId(), scope.sessionId())
            .block(WAIT)).isEqualTo(scope);
        UUID clockStepId = UUID.randomUUID();
        Instant stableTime = firstRuntime.gateway().stableRequestedAt(clockStepId, scope).block(WAIT);
        assertThat(stableTime).isNotNull();
        Scope wrongScope = new Scope(
            scope.workspaceId(), scope.taskBoardId(), scope.taskId(), "another-tenant",
            scope.projectId(), scope.sessionId());
        assertFailure(catchThrowable(() -> firstRuntime.gateway().resolveScope(
            scope.workspaceId(), wrongScope.tenantId(), scope.projectId(), scope.sessionId())
            .block(WAIT)), TestDataFailureCode.APPROVAL_SCOPE_MISMATCH);
        assertFailure(catchThrowable(() -> firstRuntime.gateway()
            .stableRequestedAt(clockStepId, wrongScope).block(WAIT)),
            TestDataFailureCode.IDEMPOTENCY_CONFLICT);

        firstRuntime.gateway().registerSpecification(input.specification()).block(WAIT);
        firstRuntime.gateway().registerSpecification(input.specification()).block(WAIT);
        assertFailure(catchThrowable(() -> firstRuntime.gateway().registerSpecification(
            changedAuthority(input.specification())).block(WAIT)),
            TestDataFailureCode.IDEMPOTENCY_CONFLICT);

        TestDataPlan plan = firstRuntime.service().prepare(input.planCommand()).block(WAIT);
        assertThat(plan).isNotNull();
        ProvisionCommand provisionCommand = new ProvisionCommand(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), UUID.randomUUID(), plan, Optional.empty(), REQUESTER,
            "j6-local-provision", requestedAt.plusSeconds(1));
        ProvisionedDataset provision = firstRuntime.service()
            .provision(provisionCommand).block(WAIT);
        assertThat(provision).isNotNull();
        assertThat(provision.validation().schemaStatus()).isEqualTo(CheckStatus.PASSED);
        assertThat(provision.storage().integrityStatus()).isEqualTo(CheckStatus.PASSED);
        try (Connection connection = connection()) {
            assertPlaintextDataset(connection, provision);
        }

        GatewayRuntime afterProvisionRestart = runtime();
        assertThat(afterProvisionRestart.gateway().stableRequestedAt(clockStepId, scope).block(WAIT))
            .isEqualTo(stableTime);
        assertThat(afterProvisionRestart.service().prepare(input.planCommand()).block(WAIT))
            .isEqualTo(plan);
        assertThat(afterProvisionRestart.service().provision(provisionCommand).block(WAIT))
            .isEqualTo(provision);

        IssueCommand issueCommand = new IssueCommand(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), plan, provision,
            input.bindings(), REQUESTER, "j6-local-issue", requestedAt.plusSeconds(2));
        IssuedDataset issued = afterProvisionRestart.service().issue(issueCommand).block(WAIT);
        assertThat(issued).isNotNull();
        assertThat(issued.issuance().status()).isEqualTo(CheckStatus.PASSED);

        GatewayRuntime afterIssueRestart = runtime();
        assertThat(afterIssueRestart.service().issue(issueCommand).block(WAIT)).isEqualTo(issued);
        IssueCommand conflictingIssue = new IssueCommand(
            issueCommand.documentId(), issueCommand.bindingVerificationRequestId(),
            issueCommand.issuanceVerificationRequestId(), plan, provision,
            List.of(new BindingSpec(
                "TC-OTHER", ENVIRONMENT_ID, "other-data", plan.schemaHash())),
            REQUESTER, "j6-local-issue-conflict", issueCommand.requestedAt());
        assertFailure(catchThrowable(() ->
            afterIssueRestart.service().issue(conflictingIssue).block(WAIT)),
            TestDataFailureCode.IDEMPOTENCY_CONFLICT);

        Instant cleanupAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        ApprovalClaim cleanupApproval = afterIssueRestart.gateway().authorizeCleanup(
            new J6LocalTestDataControl.CleanupAuthorization(
                plan, issued, REQUESTER, hash("cleanup-authority"), cleanupAt))
            .block(WAIT);
        assertThat(cleanupApproval).isNotNull();
        assertThat(cleanupApproval.requestedBy()).isEqualTo(REQUESTER);
        assertThat(cleanupApproval.approvedBy()).isNotEqualTo(REQUESTER);

        CleanupCommand cleanupCommand = new CleanupCommand(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), plan, provision, issued,
            cleanupApproval, provision.storage().retentionJobId(), REQUESTER,
            "j6-local-cleanup", cleanupAt);
        CleanupRecord cleanup = afterIssueRestart.service().cleanup(cleanupCommand).block(WAIT);
        assertThat(cleanup).isNotNull();
        assertThat(cleanup.cleanup().status()).isEqualTo(CleanupStatus.DELETED);
        assertThat(cleanup.cleanup().residualScanStatus()).isEqualTo(CheckStatus.PASSED);
        assertThat(cleanup.cleanup().deletedObjectCount()).isGreaterThanOrEqualTo(4);

        GatewayRuntime afterCleanupRestart = runtime();
        assertThat(afterCleanupRestart.service().cleanup(cleanupCommand).block(WAIT))
            .isEqualTo(cleanup);
        AssessCommand assessCommand = new AssessCommand(
            UUID.randomUUID(), plan, Optional.of(provision), Optional.of(issued),
            Optional.of(cleanup), REQUESTER, "j6-local-decision",
            Instant.now().truncatedTo(ChronoUnit.MICROS));
        LifecycleDecision decision = afterCleanupRestart.service().assess(assessCommand).block(WAIT);
        assertThat(decision).isNotNull();
        assertThat(decision.status()).isEqualTo(DecisionStatus.SUCCEEDED);
        assertThat(runtime().service().assess(assessCommand).block(WAIT)).isEqualTo(decision);

        try (Connection connection = connection()) {
            assertJourneyCleanup(
                connection, plan, provision, issued, cleanupApproval, cleanup, decision);
            assertImmutableEvidence(connection, plan, provision);
        }

        Instant retentionRequestedAt = Instant.now()
            .minusSeconds(5).truncatedTo(ChronoUnit.MICROS);
        LifecycleInput retentionInput = lifecycleInput(
            scope, retentionRequestedAt, "j6-local-retention-plan");
        afterCleanupRestart.gateway().registerSpecification(
            retentionInput.specification()).block(WAIT);
        TestDataPlan retentionPlan = afterCleanupRestart.service()
            .prepare(retentionInput.planCommand()).block(WAIT);
        assertThat(retentionPlan).isNotNull();
        UUID retentionDatasetId;
        try (Connection connection = connection()) {
            retentionDatasetId = seedExpiredDataset(connection, retentionPlan);
        }
        assertThat(afterCleanupRestart.gateway().cleanupExpired(10).block(WAIT)).isEqualTo(1);
        assertThat(runtime().gateway().cleanupExpired(10).block(WAIT)).isZero();
        try (Connection connection = connection()) {
            assertRetentionCleanup(connection, retentionDatasetId);
            assertThat(columnExists(connection,
                "agent_j6_local_encryption_keys", "key_material")).isFalse();
            assertThat(columnExists(connection,
                "agent_j6_local_encryption_keys", "key_id")).isFalse();
            assertThat(columnExists(connection,
                "agent_j6_local_datasets", "payload_utf8")).isTrue();
            assertThat(columnExists(connection,
                "agent_j6_local_datasets", "encryption_key_version")).isFalse();
        }
    }

    private LifecycleInput lifecycleInput(
        Scope scope,
        Instant requestedAt,
        String planIdempotencyKey
    ) {
        String schemaHash = hash("local-schema");
        String constraintsHash = hash("local-constraints");
        List<BindingSpec> bindings = List.of(
            new BindingSpec("TC-101", ENVIRONMENT_ID, "payment-data", schemaHash),
            new BindingSpec("TC-102", ENVIRONMENT_ID, "refund-data", schemaHash));
        PrivacyPolicyClaim policy = new PrivacyPolicyClaim(
            "privacy.j6.local", 1, hash("privacy-policy"),
            List.of(TestDataStrategy.SYNTHETIC), List.of(DataSourceClass.NONE),
            List.of(DataSensitivity.INTERNAL), List.of(StorageClass.DATABASE_TEST),
            10_000, 7_200, 0.80, false, false, true, "",
            requestedAt.minusSeconds(60), requestedAt.plusSeconds(7_200),
            hash("privacy-policy-receipt"));
        PreparePlanCommand planCommand = new PreparePlanCommand(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), scope,
            "Синтетические данные для проверки оплаты",
            TestDataStrategy.SYNTHETIC, DataSourceClass.NONE, DataSensitivity.INTERNAL,
            ZERO_SHA256, schemaHash, constraintsHash, 3, "seed-416",
            StorageClass.DATABASE_TEST, MutationMode.CREATE_ISOLATED, 3_600,
            policy, REQUESTER, planIdempotencyKey, requestedAt);
        DataSchemaContext schema = new DataSchemaContext(
            DATA_SCHEMA_VERSION, "checkout-test-data", 1, schemaHash, constraintsHash,
            ZERO_SHA256,
            List.of(
                new DataField("record_id", FieldType.UUID, true, false, 0),
                new DataField("display_name", FieldType.STRING, true, false, 80)),
            planCommand.purpose(), planCommand.strategy(), planCommand.sourceClass(),
            planCommand.sensitivity(), planCommand.requestedRows(),
            planCommand.deterministicSeed(), planCommand.storageClass(),
            planCommand.mutationMode(), planCommand.retentionSeconds(), bindings, requestedAt);
        PrivacyPolicyContext policyContext = new PrivacyPolicyContext(
            PRIVACY_POLICY_VERSION, policy, requestedAt);
        AllowedEnvironmentContext environment = new AllowedEnvironmentContext(
            ALLOWED_ENVIRONMENT_VERSION, ENVIRONMENT_ID, "LOCAL_ISOLATED", scope.projectId(),
            Set.of(DataSensitivity.INTERNAL.name()), hash("environment-access-policy"),
            requestedAt.minusSeconds(60), requestedAt.plusSeconds(7_200),
            hash("environment-receipt"));
        J6LocalTestDataControl.VerifiedSpecification specification =
            new J6LocalTestDataControl.VerifiedSpecification(
                planCommand.planId(), scope, schema, policyContext, environment,
                hash("schema-artifact"), hash("policy-artifact"),
                hash("environment-artifact"), hash("authority"),
                hashing.policyActionHash(planCommand), hashing.claimHash(policy), requestedAt);
        return new LifecycleInput(planCommand, bindings, specification);
    }

    private J6LocalTestDataControl.VerifiedSpecification changedAuthority(
        J6LocalTestDataControl.VerifiedSpecification value
    ) {
        return new J6LocalTestDataControl.VerifiedSpecification(
            value.planId(), value.scope(), value.dataSchema(), value.privacyPolicy(),
            value.allowedEnvironment(), value.schemaArtifactHash(), value.policyArtifactHash(),
            value.environmentArtifactHash(), hash("different-authority"),
            value.policyActionHash(), value.policyClaimHash(), value.requestedAt());
    }

    private GatewayRuntime runtime() {
        ConnectionFactory connectionFactory = ConnectionFactories.get(
            "r2dbc:postgresql://" + postgres.getUsername() + ":" + postgres.getPassword()
                + "@" + postgres.getHost() + ":"
                + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
                + "/" + postgres.getDatabaseName());
        DatabaseClient database = DatabaseClient.create(connectionFactory);
        PostgresLocalJ6TestDataGateway gateway = new PostgresLocalJ6TestDataGateway(
            database, new R2dbcTransactionManager(connectionFactory), mapper, properties());
        TestDataJourneyService service = new TestDataJourneyService(
            gateway, gateway, gateway, gateway, gateway,
            new PostgresTestDataJourneyRepository(database, mapper), hashing);
        return new GatewayRuntime(gateway, service);
    }

    private LocalJ6TestDataProperties properties() {
        return new LocalJ6TestDataProperties(
            true, 10_000,
            Duration.ofDays(7), Duration.ofHours(6), ENVIRONMENT_ID,
            "Локальное изолированное хранилище синтетических данных");
    }

    private void assertJourneyCleanup(
        Connection connection,
        TestDataPlan plan,
        ProvisionedDataset provision,
        IssuedDataset issued,
        ApprovalClaim approval,
        CleanupRecord cleanup,
        LifecycleDecision decision
    ) throws SQLException {
        assertThat(scalar(connection,
            "SELECT state FROM agent_j6_local_datasets WHERE dataset_id = ?",
            provision.datasetId())).isEqualTo("CLEANED");
        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_j6_local_datasets
            WHERE dataset_id = ? AND payload_utf8 IS NULL
              AND cleanup_reason = 'JOURNEY' AND cleaned_at IS NOT NULL
            """, provision.datasetId())).isEqualTo(1);
        assertThat(count(connection,
            "SELECT COUNT(*) FROM agent_j6_local_dataset_bindings WHERE dataset_id = ?",
            provision.datasetId())).isZero();
        assertThat(count(connection,
            "SELECT COUNT(*) FROM agent_j6_local_access_grants WHERE dataset_id = ?",
            provision.datasetId())).isZero();
        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_j6_cleanup_queue
            WHERE dataset_id = ? AND state = 'JOURNEY_CLEANED'
              AND cleanup_receipt_hash IS NOT NULL
            """, provision.datasetId())).isEqualTo(1);
        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_j6_cleanup_authorizations
            WHERE approval_id = ? AND used_at IS NOT NULL
            """, approval.approvalId())).isEqualTo(1);
        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_j6_local_operation_reservations
            WHERE dataset_id = ? AND operation_kind IN (
                'MATERIALIZATION', 'VALIDATION', 'STORAGE',
                'BINDING', 'ISSUANCE', 'CLEANUP')
            """, provision.datasetId())).isEqualTo(6);
        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_j6_receipt_verifications
            WHERE workspace_id = ? AND verification_kind IN (
                'PRIVACY_POLICY', 'MATERIALIZATION', 'VALIDATION', 'STORAGE',
                'BINDING', 'ISSUANCE', 'APPROVAL', 'CLEANUP')
            """, plan.envelope().scope().workspaceId())).isEqualTo(8);
        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_test_data_lifecycle_documents
            WHERE plan_id = ? AND document_kind IN (
                'PLAN', 'PROVISION', 'ISSUANCE', 'CLEANUP', 'DECISION')
            """, plan.envelope().planId())).isEqualTo(5);
        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_test_data_lifecycle_documents
            WHERE document_id = ? AND document_kind = 'DECISION'
              AND lifecycle_state = 'SUCCEEDED' AND parent_document_id = ?
            """, decision.envelope().documentId(), cleanup.envelope().documentId()))
            .isEqualTo(1);
        assertThat(issued.issuance().expiresAt())
            .isBeforeOrEqualTo(plan.envelope().retentionExpiresAt());
    }

    private void assertPlaintextDataset(
        Connection connection,
        ProvisionedDataset provision
    ) throws SQLException {
        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_j6_local_datasets
            WHERE dataset_id = ? AND state = 'STORED' AND payload_utf8 IS NOT NULL
              AND position('synthetic' IN convert_from(payload_utf8, 'UTF8')) > 0
            """, provision.datasetId())).isEqualTo(1);
        assertThat(count(connection, """
            SELECT jsonb_array_length(
                convert_from(payload_utf8, 'UTF8')::jsonb -> 'rows')
            FROM agent_j6_local_datasets WHERE dataset_id = ?
            """, provision.datasetId())).isEqualTo(3);
        assertSqlState(() -> execute(connection, """
            UPDATE agent_j6_local_datasets
            SET state = 'ISSUED', issued_at = clock_timestamp(),
                payload_utf8 = convert_to('{"tampered":true}', 'UTF8')
            WHERE dataset_id = '%s'
            """.formatted(provision.datasetId())), "23514");
    }

    private void assertImmutableEvidence(
        Connection connection,
        TestDataPlan plan,
        ProvisionedDataset provision
    ) {
        assertSqlState(() -> execute(connection,
            "UPDATE agent_j6_verified_test_data_specs SET authority_hash = repeat('a', 64) "
                + "WHERE plan_id = '" + plan.envelope().planId() + "'"), "23514");
        assertSqlState(() -> execute(connection,
            "UPDATE agent_j6_local_operation_reservations SET claim_hash = repeat('b', 64) "
                + "WHERE dataset_id = '" + provision.datasetId() + "'"), "23514");
        assertSqlState(() -> execute(connection,
            "DELETE FROM agent_j6_receipt_verifications WHERE workspace_id = '"
                + plan.envelope().scope().workspaceId() + "'"), "23514");
        assertSqlState(() -> execute(connection,
            "UPDATE agent_test_data_lifecycle_documents SET idempotency_key = 'attacker' "
                + "WHERE plan_id = '" + plan.envelope().planId() + "'"), "23514");
        assertSqlState(() -> execute(connection, """
            SELECT * FROM purge_agent_j6_local_dataset(
                '%s', 'RETENTION', NULL, clock_timestamp())
            """.formatted(provision.datasetId())), "23514");
    }

    private UUID seedExpiredDataset(Connection connection, TestDataPlan plan) throws SQLException {
        UUID datasetId = UUID.randomUUID();
        String manifestHash = hash("expired-manifest-" + datasetId);
        String contentHash = hash("expired-content-" + datasetId);
        String storageHandle = hash("expired-storage-" + datasetId);
        String quarantineHandle = hash("expired-quarantine-" + datasetId);
        String retentionJobId = "j6-retention-expired-" + datasetId;
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_j6_local_datasets(
                    dataset_id, plan_id, workspace_id, tenant_id, project_id, session_id,
                    schema_hash, constraints_hash, source_snapshot_hash, content_hash,
                    manifest_hash, row_count, deterministic_seed_hash,
                    quarantine_handle_hash, storage_handle_hash, storage_class,
                    payload_utf8, state, retention_job_id,
                    retention_expires_at, created_at, stored_at, issued_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, 'DATABASE_TEST',
                        convert_to(?, 'UTF8'), 'ISSUED', ?, ?, ?, ?, ?)
                """)) {
            int index = 1;
            statement.setObject(index++, datasetId);
            statement.setObject(index++, plan.envelope().planId());
            statement.setObject(index++, plan.envelope().scope().workspaceId());
            statement.setString(index++, plan.envelope().scope().tenantId());
            statement.setObject(index++, plan.envelope().scope().projectId());
            statement.setObject(index++, plan.envelope().scope().sessionId());
            statement.setString(index++, plan.schemaHash());
            statement.setString(index++, plan.constraintsHash());
            statement.setString(index++, plan.sourceSnapshotHash());
            statement.setString(index++, contentHash);
            statement.setString(index++, manifestHash);
            statement.setString(index++, hash("expired-seed"));
            statement.setString(index++, quarantineHandle);
            statement.setString(index++, storageHandle);
            statement.setString(index++, "{\"schemaVersion\":\"retention-fixture-v1\"}");
            statement.setString(index++, retentionJobId);
            statement.setTimestamp(index++, Timestamp.from(now.minusSeconds(60)));
            statement.setTimestamp(index++, Timestamp.from(now.minusSeconds(120)));
            statement.setTimestamp(index++, Timestamp.from(now.minusSeconds(110)));
            statement.setTimestamp(index, Timestamp.from(now.minusSeconds(100)));
            statement.executeUpdate();
        }
        UUID bindingReceiptId = UUID.randomUUID();
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_j6_local_dataset_bindings(
                    binding_id, binding_receipt_id, dataset_id, test_id,
                    environment_id, data_alias, required_schema_hash,
                    bindings_hash, created_at)
                VALUES (?, ?, ?, 'TC-RETENTION', ?, 'expired-data', ?, ?, ?)
                """)) {
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, bindingReceiptId);
            statement.setObject(3, datasetId);
            statement.setString(4, ENVIRONMENT_ID);
            statement.setString(5, plan.schemaHash());
            statement.setString(6, hash("expired-bindings"));
            statement.setTimestamp(7, Timestamp.from(now.minusSeconds(100)));
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_j6_local_access_grants(
                    grant_id, issuance_receipt_id, dataset_id, binding_receipt_id,
                    audience_hash, access_grant_hash, issued_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, UUID.randomUUID());
            statement.setObject(3, datasetId);
            statement.setObject(4, bindingReceiptId);
            statement.setString(5, hash("expired-audience"));
            statement.setString(6, hash("expired-grant-" + datasetId));
            statement.setTimestamp(7, Timestamp.from(now.minusSeconds(100)));
            statement.setTimestamp(8, Timestamp.from(now.plusSeconds(300)));
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_j6_cleanup_queue(
                    retention_job_id, dataset_id, due_at, next_attempt_at)
                VALUES (?, ?, ?, ?)
                """)) {
            statement.setString(1, retentionJobId);
            statement.setObject(2, datasetId);
            statement.setTimestamp(3, Timestamp.from(now.minusSeconds(60)));
            statement.setTimestamp(4, Timestamp.from(now.minusSeconds(60)));
            statement.executeUpdate();
        }
        return datasetId;
    }

    private void assertRetentionCleanup(Connection connection, UUID datasetId) throws SQLException {
        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_j6_local_datasets
            WHERE dataset_id = ? AND state = 'RETENTION_CLEANED'
              AND payload_utf8 IS NULL AND cleanup_reason = 'RETENTION'
            """, datasetId)).isEqualTo(1);
        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_j6_cleanup_queue
            WHERE dataset_id = ? AND state = 'CLEANED'
              AND cleanup_receipt_hash IS NOT NULL AND attempt_count = 1
            """, datasetId)).isEqualTo(1);
        assertThat(count(connection,
            "SELECT COUNT(*) FROM agent_j6_local_dataset_bindings WHERE dataset_id = ?",
            datasetId)).isZero();
        assertThat(count(connection,
            "SELECT COUNT(*) FROM agent_j6_local_access_grants WHERE dataset_id = ?",
            datasetId)).isZero();
    }

    private void seedWorkspace(Connection connection, Scope scope) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(
                    id, tenant_id, project_id, workspace_id, session_id, name)
                VALUES (?, ?, ?, ?, ?, 'J6 local lifecycle PostgreSQL test')
                """)) {
            statement.setObject(1, scope.taskBoardId());
            statement.setString(2, scope.tenantId());
            statement.setObject(3, scope.projectId());
            statement.setString(4, scope.workspaceId().toString());
            statement.setObject(5, scope.sessionId());
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_tasks(
                    id, board_id, status, assigned_agent, capability_profile)
                VALUES (?, ?, 'QUEUED', 'test-data-ops-orchestrator', 'TASK_WORKER')
                """)) {
            statement.setObject(1, scope.taskId());
            statement.setObject(2, scope.taskBoardId());
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_id, task_title, status,
                    repo_root, worktree_path, base_ref, branch_name,
                    runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json, created_by)
                VALUES (?, ?, ?, 'J6 local lifecycle', 'READY', '/repo', '/worktree',
                        'main', 'local-operator/j6-local-lifecycle', 'DETERMINISTIC',
                        'postgres-j6-local-v1', 'FROZEN', '{}', 'qa-user')
                """)) {
            statement.setObject(1, scope.workspaceId());
            statement.setObject(2, scope.taskBoardId());
            statement.setObject(3, scope.taskId());
            statement.executeUpdate();
        }
    }

    private void migrate() throws SQLException {
        org.awaitility.Awaitility.await().atMost(WAIT).ignoreExceptions().until(() -> {
            try (Connection connection = connection(); Statement statement = connection.createStatement()) {
                return statement.execute("SELECT 1");
            }
        });
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.execute("""
                DO $$ BEGIN
                    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
                        CREATE ROLE qa_runtime NOLOGIN;
                    END IF;
                    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_migrator') THEN
                        CREATE ROLE qa_migrator NOLOGIN;
                    END IF;
                END $$
                """);
        }
        Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .locations("classpath:db/migration")
            .target("413")
            .load()
            .migrate();
        try (Connection connection = connection(); Statement statement = connection.createStatement();
             var migration = getClass().getResourceAsStream(
                 "/db/migration/V826__Store_j6_test_data_without_application_encryption.sql")) {
            connection.setAutoCommit(false);
            statement.execute(new String(migration.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            connection.commit();
        } catch (java.io.IOException error) {
            throw new IllegalStateException("J6_TEST_MIGRATION_RESOURCE_UNAVAILABLE", error);
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private long count(Connection connection, String sql, Object... parameters)
        throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            setParameters(statement, parameters);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getLong(1);
            }
        }
    }

    private String scalar(Connection connection, String sql, Object... parameters)
        throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            setParameters(statement, parameters);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1);
            }
        }
    }

    private void setParameters(PreparedStatement statement, Object... parameters)
        throws SQLException {
        for (int index = 0; index < parameters.length; index++) {
            statement.setObject(index + 1, parameters[index]);
        }
    }

    private boolean columnExists(Connection connection, String table, String column)
        throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT EXISTS (
                    SELECT 1 FROM information_schema.columns
                    WHERE table_schema = 'public' AND table_name = ? AND column_name = ?)
                """)) {
            statement.setString(1, table);
            statement.setString(2, column);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getBoolean(1);
            }
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void assertSqlState(SqlCall action, String expected) {
        SQLException error = assertThrows(SQLException.class, action::run);
        assertThat(error.getSQLState()).isEqualTo(expected);
    }

    private void assertFailure(Throwable error, TestDataFailureCode expected) {
        assertThat(error).isInstanceOf(TestDataJourneyException.class);
        assertThat(((TestDataJourneyException) error).code()).isEqualTo(expected);
    }

    private String hash(String value) {
        return hashing.sha256(value);
    }

    private record LifecycleInput(
        PreparePlanCommand planCommand,
        List<BindingSpec> bindings,
        J6LocalTestDataControl.VerifiedSpecification specification
    ) {
    }

    private record GatewayRuntime(
        PostgresLocalJ6TestDataGateway gateway,
        TestDataJourneyService service
    ) {
    }

    @FunctionalInterface
    private interface SqlCall {
        void run() throws Exception;
    }
}
