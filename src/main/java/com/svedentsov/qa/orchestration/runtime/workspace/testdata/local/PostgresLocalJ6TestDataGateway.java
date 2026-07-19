package com.svedentsov.qa.orchestration.runtime.workspace.testdata.local;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DataField;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DataSchemaContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.FieldType;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataBinder;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataEvidenceVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataFailureCode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataJourneyException;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataMaterializer;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataStorage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataValidator;
import io.r2dbc.spi.R2dbcException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;

/**
 * Явно включаемый локальный контур J6 для синтетики.
 *
 * <p>Строки живут только в зашифрованном PostgreSQL-объекте. Каждый внешний эффект и
 * его квитанция завершаются одной транзакцией; повтор читает точный сохранённый claim.
 * Реальные источники намеренно отклоняются, пока не подключён отдельный проверенный шлюз.</p>
 */
public final class PostgresLocalJ6TestDataGateway implements
        TestDataEvidenceVerifier,
        TestDataMaterializer,
        TestDataValidator,
        TestDataStorage,
        TestDataBinder,
        J6LocalTestDataControl {

    private static final String PRODUCER_ID = "postgres-local-j6-synthetic-v1";
    private static final String VALIDATOR_ID = "postgres-local-j6-validator-v1";
    private static final String BINDER_ID = "postgres-local-j6-binder-v1";
    private static final String CLEANER_ID = "postgres-local-j6-cleaner-v1";
    private static final String VERIFIER_ID = "postgres-local-j6-evidence-v1";
    private static final String CLEANUP_AUTHORITY = "j6-retention-policy";
    private static final int MAX_LOCAL_ROWS = 10_000;
    private static final int MAX_PAYLOAD_BYTES = 4_194_304;
    private static final Set<String> PAYLOAD_FIELDS = Set.of(
            "schemaVersion", "datasetId", "schemaHash", "rows");

    private final DatabaseClient databaseClient;
    private final TransactionalOperator transactions;
    private final ObjectMapper mapper;
    private final TestDataHashing hashing;
    private final LocalJ6TestDataProperties properties;

    public PostgresLocalJ6TestDataGateway(
            DatabaseClient databaseClient,
            ReactiveTransactionManager transactionManager,
            ObjectMapper objectMapper,
            LocalJ6TestDataProperties properties
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.transactions = TransactionalOperator.create(
                Objects.requireNonNull(transactionManager, "transactionManager"));
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        this.mapper = source.copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.hashing = new TestDataHashing(this.mapper);
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    @Override
    public Mono<Scope> resolveScope(
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId
    ) {
        UUID workspace = Objects.requireNonNull(workspaceId, "workspaceId");
        String tenant = required(tenantId, "tenantId", 120);
        UUID project = Objects.requireNonNull(projectId, "projectId");
        UUID session = Objects.requireNonNull(sessionId, "sessionId");
        return databaseClient.sql("""
                SELECT workspace.id AS workspace_id, workspace.task_board_id, workspace.task_id,
                       board.tenant_id, board.project_id, board.session_id
                FROM agent_task_workspaces workspace
                JOIN agent_runtime_task_boards board
                  ON board.id = workspace.task_board_id
                JOIN agent_runtime_tasks task
                  ON task.id = workspace.task_id AND task.board_id = board.id
                WHERE workspace.id = :workspaceId
                  AND board.tenant_id = :tenantId
                  AND board.project_id = :projectId
                  AND board.session_id = :sessionId
                """)
                .bind("workspaceId", workspace)
                .bind("tenantId", tenant)
                .bind("projectId", project)
                .bind("sessionId", session)
                .map((row, metadata) -> new Scope(
                        Objects.requireNonNull(row.get("workspace_id", UUID.class)),
                        Objects.requireNonNull(row.get("task_board_id", UUID.class)),
                        Objects.requireNonNull(row.get("task_id", UUID.class)),
                        required(row.get("tenant_id", String.class), "storedTenantId", 120),
                        Objects.requireNonNull(row.get("project_id", UUID.class)),
                        Objects.requireNonNull(row.get("session_id", UUID.class))))
                .one()
                .switchIfEmpty(Mono.error(failure(
                        TestDataFailureCode.APPROVAL_SCOPE_MISMATCH,
                        "J6_WORKSPACE_SCOPE_NOT_VERIFIED")))
                .onErrorMap(this::mapDatabaseFailure);
    }

    @Override
    public Mono<Instant> stableRequestedAt(UUID stepId, Scope scope) {
        UUID step = Objects.requireNonNull(stepId, "stepId");
        Scope expected = Objects.requireNonNull(scope, "scope");
        return databaseClient.sql("""
                INSERT INTO agent_j6_step_clocks(
                    step_id, workspace_id, tenant_id, project_id, session_id
                ) VALUES (:stepId, :workspaceId, :tenantId, :projectId, :sessionId)
                ON CONFLICT (step_id) DO NOTHING
                """)
                .bind("stepId", step)
                .bind("workspaceId", expected.workspaceId())
                .bind("tenantId", expected.tenantId())
                .bind("projectId", expected.projectId())
                .bind("sessionId", expected.sessionId())
                .fetch().rowsUpdated()
                .then(databaseClient.sql("""
                        SELECT workspace_id, tenant_id, project_id, session_id, requested_at
                        FROM agent_j6_step_clocks WHERE step_id = :stepId
                        """)
                        .bind("stepId", step)
                        .map((row, metadata) -> new StableTime(
                                row.get("workspace_id", UUID.class),
                                row.get("tenant_id", String.class),
                                row.get("project_id", UUID.class),
                                row.get("session_id", UUID.class),
                                row.get("requested_at", Instant.class)))
                        .one())
                .map(stored -> {
                    if (!expected.workspaceId().equals(stored.workspaceId())
                            || !expected.tenantId().equals(stored.tenantId())
                            || !expected.projectId().equals(stored.projectId())
                            || !expected.sessionId().equals(stored.sessionId())
                            || stored.requestedAt() == null) {
                        throw failure(TestDataFailureCode.IDEMPOTENCY_CONFLICT,
                                "J6_STEP_TIME_SCOPE_CONFLICT");
                    }
                    return stored.requestedAt();
                })
                .switchIfEmpty(Mono.error(failure(TestDataFailureCode.STORAGE_UNAVAILABLE,
                        "J6_STEP_TIME_NOT_STORED")))
                .onErrorMap(this::mapDatabaseFailure);
    }

    @Override
    public Mono<Void> registerSpecification(VerifiedSpecification specification) {
        VerifiedSpecification value = Objects.requireNonNull(specification, "specification");
        requireSupportedSpecification(value);
        String schemaJson = json(value.dataSchema());
        String policyJson = json(value.privacyPolicy());
        String environmentJson = json(value.allowedEnvironment());
        return databaseClient.sql("""
                INSERT INTO agent_j6_verified_test_data_specs(
                    plan_id, workspace_id, task_board_id, task_id, tenant_id, project_id, session_id,
                    schema_hash, constraints_hash, source_snapshot_hash, policy_hash,
                    policy_action_hash, policy_claim_hash, policy_receipt_digest,
                    schema_artifact_hash, policy_artifact_hash, environment_artifact_hash,
                    authority_hash, data_schema_json, privacy_policy_json,
                    allowed_environment_json, requested_at
                ) VALUES (
                    :planId, :workspaceId, :taskBoardId, :taskId, :tenantId, :projectId, :sessionId,
                    :schemaHash, :constraintsHash, :sourceSnapshotHash, :policyHash,
                    :policyActionHash, :policyClaimHash, :policyReceiptDigest,
                    :schemaArtifactHash, :policyArtifactHash, :environmentArtifactHash,
                    :authorityHash, :schemaJson, :policyJson, :environmentJson, :requestedAt
                ) ON CONFLICT (plan_id) DO NOTHING
                """)
                .bind("planId", value.planId())
                .bind("workspaceId", value.scope().workspaceId())
                .bind("taskBoardId", value.scope().taskBoardId())
                .bind("taskId", value.scope().taskId())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("schemaHash", value.dataSchema().schemaHash())
                .bind("constraintsHash", value.dataSchema().constraintsHash())
                .bind("sourceSnapshotHash", value.dataSchema().sourceSnapshotHash())
                .bind("policyHash", value.privacyPolicy().policy().policyHash())
                .bind("policyActionHash", value.policyActionHash())
                .bind("policyClaimHash", value.policyClaimHash())
                .bind("policyReceiptDigest", value.privacyPolicy().policy().receiptDigest())
                .bind("schemaArtifactHash", value.schemaArtifactHash())
                .bind("policyArtifactHash", value.policyArtifactHash())
                .bind("environmentArtifactHash", value.environmentArtifactHash())
                .bind("authorityHash", value.authorityHash())
                .bind("schemaJson", schemaJson)
                .bind("policyJson", policyJson)
                .bind("environmentJson", environmentJson)
                .bind("requestedAt", value.requestedAt())
                .fetch().rowsUpdated()
                .then(findSpecification(value.planId()))
                .switchIfEmpty(Mono.error(failure(TestDataFailureCode.STORAGE_UNAVAILABLE,
                        "J6_VERIFIED_SPECIFICATION_NOT_STORED")))
                .flatMap(stored -> stored.matches(value, schemaJson, policyJson, environmentJson)
                        ? Mono.<Void>empty()
                        : Mono.error(failure(TestDataFailureCode.IDEMPOTENCY_CONFLICT,
                        "J6_VERIFIED_SPECIFICATION_CONFLICT")))
                .onErrorMap(this::mapDatabaseFailure);
    }

    @Override
    public Mono<MaterializationClaim> materialize(MaterializationRequest request) {
        MaterializationRequest value = Objects.requireNonNull(request, "request");
        if (value.strategy() != TestDataStrategy.SYNTHETIC
                || value.sourceClass() != DataSourceClass.NONE
                && value.sourceClass() != DataSourceClass.GENERATED
                || value.mutationMode().dangerous()) {
            return Mono.error(failure(TestDataFailureCode.SOURCE_FORBIDDEN,
                    "J6_LOCAL_GATEWAY_SUPPORTS_VERIFIED_SYNTHETIC_DATA_ONLY"));
        }
        if (value.requestedRows() > MAX_LOCAL_ROWS) {
            return Mono.error(failure(TestDataFailureCode.INVALID_PLAN,
                    "J6_LOCAL_DATASET_ROW_LIMIT_EXCEEDED"));
        }
        return exactOperation(OperationKind.MATERIALIZATION, value.requestId(), value.datasetId(),
                value.planId(), value.scope(), value, MaterializationClaim.class,
                () -> createSyntheticDataset(value));
    }

    @Override
    public Mono<ValidationClaim> validate(ValidationRequest request) {
        ValidationRequest value = Objects.requireNonNull(request, "request");
        return exactOperation(OperationKind.VALIDATION, value.requestId(), value.datasetId(),
                value.planId(), value.scope(), value, ValidationClaim.class,
                () -> validateSyntheticDataset(value));
    }

    @Override
    public Mono<StorageClaim> store(StoreRequest request) {
        StoreRequest value = Objects.requireNonNull(request, "request");
        return exactOperation(OperationKind.STORAGE, value.requestId(), value.datasetId(),
                value.planId(), value.scope(), value, StorageClaim.class,
                () -> storeSyntheticDataset(value));
    }

    @Override
    public Mono<BindingClaim> bind(BindingRequest request) {
        BindingRequest value = Objects.requireNonNull(request, "request");
        return exactOperation(OperationKind.BINDING, value.requestId(), value.datasetId(),
                value.planId(), value.scope(), value, BindingClaim.class,
                () -> bindSyntheticDataset(value));
    }

    @Override
    public Mono<IssuanceClaim> issue(IssuanceRequest request) {
        IssuanceRequest value = Objects.requireNonNull(request, "request");
        return exactOperation(OperationKind.ISSUANCE, value.requestId(), value.datasetId(),
                value.planId(), value.scope(), value, IssuanceClaim.class,
                () -> issueSyntheticDataset(value));
    }

    @Override
    public Mono<CleanupClaim> cleanup(CleanupRequest request) {
        CleanupRequest value = Objects.requireNonNull(request, "request");
        return exactOperation(OperationKind.CLEANUP, value.requestId(), value.datasetId(),
                value.planId(), value.scope(), value, CleanupClaim.class,
                () -> cleanupSyntheticDataset(value));
    }

    @Override
    public Mono<ReceiptVerification> verify(ReceiptVerificationRequest request) {
        ReceiptVerificationRequest value = Objects.requireNonNull(request, "request");
        String requestHash = hashing.hashCanonical(value);
        Mono<ReceiptVerification> work = lock("verification:" + value.requestId())
                .then(findVerification(value.requestId()))
                .flatMap(existing -> existing
                        .<Mono<ReceiptVerification>>map(stored -> Mono.just(
                                requireVerificationReplay(value, requestHash, stored)))
                        .orElseGet(() -> findVerificationSource(value)
                                .flatMap(source -> appendVerification(value, requestHash, source))));
        return transactions.transactional(work)
                .onErrorMap(this::mapDatabaseFailure);
    }

    @Override
    public Mono<ApprovalClaim> authorizeCleanup(CleanupAuthorization command) {
        CleanupAuthorization value = Objects.requireNonNull(command, "command");
        TestDataPlan plan = value.plan();
        IssuedDataset issued = value.issued();
        String actionHash = hashing.cleanupActionHash(issued);
        String scopeHash = hashing.scopeHash(plan.envelope().scope());
        Instant expiresAt = minimum(
                value.requestedAt().plus(Duration.ofMinutes(15)),
                plan.policyClaim().expiresAt());
        if (!expiresAt.isAfter(value.requestedAt())) {
            return Mono.error(failure(TestDataFailureCode.APPROVAL_UNKNOWN,
                    "J6_CLEANUP_POLICY_EXPIRED"));
        }
        UUID approvalId = stableUuid("j6-cleanup-approval", issued.datasetId(), actionHash);
        String receiptDigest = hashing.hashCanonical(Map.of(
                "schemaVersion", "j6-cleanup-authorization-v1",
                "approvalId", approvalId,
                "datasetId", issued.datasetId(),
                "actionHash", actionHash,
                "scopeHash", scopeHash,
                "policyHash", plan.policyClaim().policyHash(),
                "authorityHash", value.authorityHash(),
                "requestedAt", value.requestedAt(),
                "expiresAt", expiresAt));
        ApprovalClaim claim = new ApprovalClaim(
                approvalId, ApprovalOperation.CLEANUP_DATASET, actionHash, scopeHash,
                plan.policyClaim().policyHash(), value.requestedBy(), CLEANUP_AUTHORITY,
                value.authorityHash(), value.requestedAt(), expiresAt, receiptDigest);
        return databaseClient.sql("""
                INSERT INTO agent_j6_cleanup_authorizations(
                    approval_id, dataset_id, plan_id, workspace_id, tenant_id, project_id,
                    session_id, action_hash, scope_hash, policy_hash, requested_by,
                    approved_by, authority_snapshot_hash, approved_at, expires_at, receipt_digest
                ) VALUES (
                    :approvalId, :datasetId, :planId, :workspaceId, :tenantId, :projectId,
                    :sessionId, :actionHash, :scopeHash, :policyHash, :requestedBy,
                    :approvedBy, :authorityHash, :approvedAt, :expiresAt, :receiptDigest
                ) ON CONFLICT (approval_id) DO NOTHING
                """)
                .bind("approvalId", claim.approvalId())
                .bind("datasetId", issued.datasetId())
                .bind("planId", plan.envelope().planId())
                .bind("workspaceId", plan.envelope().scope().workspaceId())
                .bind("tenantId", plan.envelope().scope().tenantId())
                .bind("projectId", plan.envelope().scope().projectId())
                .bind("sessionId", plan.envelope().scope().sessionId())
                .bind("actionHash", claim.actionHash())
                .bind("scopeHash", claim.scopeHash())
                .bind("policyHash", claim.policyHash())
                .bind("requestedBy", claim.requestedBy())
                .bind("approvedBy", claim.approvedBy())
                .bind("authorityHash", claim.authoritySnapshotHash())
                .bind("approvedAt", claim.approvedAt())
                .bind("expiresAt", claim.expiresAt())
                .bind("receiptDigest", claim.receiptDigest())
                .fetch().rowsUpdated()
                .then(findCleanupAuthorization(claim.approvalId()))
                .map(stored -> requireApprovalReplay(claim, stored))
                .switchIfEmpty(Mono.error(failure(TestDataFailureCode.APPROVAL_UNKNOWN,
                        "J6_CLEANUP_AUTHORIZATION_NOT_STORED")))
                .onErrorMap(this::mapDatabaseFailure);
    }

    @Override
    public Mono<Integer> cleanupExpired(int limit) {
        int bounded = Math.max(1, Math.min(limit, 100));
        return databaseClient.sql("""
                SELECT dataset_id
                FROM agent_j6_cleanup_queue
                WHERE state IN ('PENDING', 'RETRY')
                  AND due_at <= clock_timestamp()
                  AND next_attempt_at <= clock_timestamp()
                ORDER BY due_at, dataset_id
                LIMIT :limit
                """)
                .bind("limit", bounded)
                .map((row, metadata) -> Objects.requireNonNull(
                        row.get("dataset_id", UUID.class)))
                .all()
                .concatMap(this::expireDataset)
                .reduce(0, Integer::sum)
                .onErrorMap(this::mapDatabaseFailure);
    }

    private Mono<MaterializationClaim> createSyntheticDataset(MaterializationRequest request) {
        return readRuntimeSpecification(request.planId())
                .flatMap(specification -> {
                    requireMaterializationSpecification(request, specification);
                    ObjectNode payload = syntheticPayload(request.datasetId(), specification.schema());
                    String payloadJson = json(payload);
                    if (payloadJson.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
                        return Mono.error(failure(TestDataFailureCode.INVALID_PLAN,
                                "J6_LOCAL_ENCRYPTED_PAYLOAD_LIMIT_EXCEEDED"));
                    }
                    String contentHash = hashing.hashCanonical(payload);
                    String manifestHash = hashing.hashCanonical(Map.of(
                            "schemaVersion", "j6-synthetic-manifest-v1",
                            "datasetId", request.datasetId(),
                            "schemaHash", request.schemaHash(),
                            "constraintsHash", request.constraintsHash(),
                            "contentHash", contentHash,
                            "rowCount", request.requestedRows(),
                            "seedHash", hashing.sha256(request.deterministicSeed())));
                    String handleHash = hashing.hashCanonical(Map.of(
                            "schemaVersion", "j6-quarantine-handle-v1",
                            "datasetId", request.datasetId(),
                            "planId", request.planId(),
                            "manifestHash", manifestHash));
                    return databaseNow().flatMap(producedAt -> {
                        String requestHash = hashing.hashCanonical(request);
                        String receipt = operationReceipt(
                                OperationKind.MATERIALIZATION, requestHash, request.datasetId(),
                                manifestHash, producedAt);
                        MaterializationClaim claim = new MaterializationClaim(
                                request.datasetId(), request.planId(), request.scope(), request.strategy(),
                                request.sourceSnapshotHash(), request.schemaHash(), request.constraintsHash(),
                                contentHash, manifestHash, request.requestedRows(),
                                request.deterministicSeed(), request.maskingPolicyHash(), handleHash,
                                PRODUCER_ID, producedAt, receipt);
                        return databaseClient.sql("""
                                INSERT INTO agent_j6_local_datasets(
                                    dataset_id, plan_id, workspace_id, tenant_id, project_id, session_id,
                                    schema_hash, constraints_hash, source_snapshot_hash, content_hash,
                                    manifest_hash, row_count, deterministic_seed_hash,
                                    quarantine_handle_hash, encryption_key_version, encrypted_payload,
                                    state, created_at
                                ) SELECT
                                    :datasetId, :planId, :workspaceId, :tenantId, :projectId, :sessionId,
                                    :schemaHash, :constraintsHash, :sourceSnapshotHash, :contentHash,
                                    :manifestHash, :rowCount, :seedHash, :handleHash, key.key_version,
                                    pgp_sym_encrypt(:payloadJson, :encryptionKey,
                                        'cipher-algo=aes256, compress-algo=1'),
                                    'QUARANTINED', :createdAt
                                FROM agent_j6_local_encryption_keys key
                                WHERE key.key_version = :keyVersion
                                  AND key.key_id = :keyId
                                  AND key.active
                                """)
                                .bind("datasetId", request.datasetId())
                                .bind("planId", request.planId())
                                .bind("workspaceId", request.scope().workspaceId())
                                .bind("tenantId", request.scope().tenantId())
                                .bind("projectId", request.scope().projectId())
                                .bind("sessionId", request.scope().sessionId())
                                .bind("schemaHash", request.schemaHash())
                                .bind("constraintsHash", request.constraintsHash())
                                .bind("sourceSnapshotHash", request.sourceSnapshotHash())
                                .bind("contentHash", contentHash)
                                .bind("manifestHash", manifestHash)
                                .bind("rowCount", request.requestedRows())
                                .bind("seedHash", hashing.sha256(request.deterministicSeed()))
                                .bind("handleHash", handleHash)
                                .bind("payloadJson", payloadJson)
                                .bind("encryptionKey", properties.encryptionKey())
                                .bind("keyVersion", properties.encryptionKeyVersion())
                                .bind("keyId", properties.encryptionKeyId())
                                .bind("createdAt", producedAt)
                                .fetch().rowsUpdated()
                                .flatMap(inserted -> inserted == 1
                                        ? Mono.just(claim)
                                        : Mono.error(failure(TestDataFailureCode.STORAGE_UNAVAILABLE,
                                        "J6_EXTERNAL_ENCRYPTION_KEY_NOT_REGISTERED")));
                    });
                });
    }

    private Mono<ValidationClaim> validateSyntheticDataset(ValidationRequest request) {
        return Mono.zip(
                        readRuntimeSpecification(request.planId()),
                        readDatasetWithPayload(request.datasetId(), request.planId(), request.scope()),
                        findMaterializationClaimHash(request.datasetId()))
                .flatMap(tuple -> {
                    RuntimeSpecification spec = tuple.getT1();
                    DatasetPayload stored = tuple.getT2();
                    String materializationClaimHash = tuple.getT3();
                    requireValidationBinding(request, spec, stored, materializationClaimHash);
                    validatePayload(stored.payload(), request.datasetId(), spec.schema());
                    return databaseNow().map(validatedAt -> {
                        String evidenceHash = hashing.hashCanonical(Map.of(
                                "schemaVersion", "j6-local-validation-evidence-v1",
                                "datasetId", request.datasetId(),
                                "manifestHash", request.manifestHash(),
                                "schemaHash", request.schemaHash(),
                                "constraintsHash", request.constraintsHash(),
                                "rows", stored.rowCount(),
                                "contentHash", stored.contentHash()));
                        String receipt = operationReceipt(OperationKind.VALIDATION,
                                hashing.hashCanonical(request), request.datasetId(), evidenceHash, validatedAt);
                        return new ValidationClaim(
                                request.datasetId(), request.manifestHash(), request.schemaHash(),
                                request.constraintsHash(), stored.rowCount(), CheckStatus.PASSED,
                                CheckStatus.PASSED, CheckStatus.PASSED, CheckStatus.PASSED,
                                CheckStatus.PASSED, CheckStatus.NOT_EVALUATED,
                                0, 0, 0, 1.0, VALIDATOR_ID, evidenceHash, validatedAt, receipt);
                    });
                });
    }

    private Mono<StorageClaim> storeSyntheticDataset(StoreRequest request) {
        return Mono.zip(
                        readRuntimeSpecification(request.planId()),
                        readDataset(request.datasetId(), true),
                        requireVerificationHash(request.validationReceiptHash()).thenReturn(Boolean.TRUE))
                .flatMap(tuple -> {
                    RuntimeSpecification spec = tuple.getT1();
                    StoredDataset dataset = tuple.getT2();
                    requireStoreBinding(request, spec, dataset);
                    return databaseNow().flatMap(storedAt -> {
                        if (!request.retentionExpiresAt().isAfter(storedAt)) {
                            return Mono.error(failure(TestDataFailureCode.STORAGE_MISMATCH,
                                    "J6_RETENTION_EXPIRED_BEFORE_STORAGE"));
                        }
                        String handleHash = hashing.hashCanonical(Map.of(
                                "schemaVersion", "j6-storage-handle-v1",
                                "datasetId", request.datasetId(),
                                "planId", request.planId(),
                                "manifestHash", request.manifestHash(),
                                "storageClass", request.storageClass().name()));
                        String retentionJobId = "j6-retention-" + stableUuid(
                                "retention", request.datasetId(), request.retentionExpiresAt());
                        String receipt = operationReceipt(OperationKind.STORAGE,
                                hashing.hashCanonical(request), request.datasetId(), handleHash, storedAt);
                        StorageClaim claim = new StorageClaim(
                                request.datasetId(), request.manifestHash(), request.contentHash(),
                                request.storageClass(), handleHash, CheckStatus.PASSED,
                                CheckStatus.PASSED, retentionJobId, request.retentionExpiresAt(),
                                storedAt, receipt);
                        return databaseClient.sql("""
                                UPDATE agent_j6_local_datasets
                                SET state = 'STORED', storage_handle_hash = :handleHash,
                                    storage_class = :storageClass, retention_job_id = :retentionJobId,
                                    retention_expires_at = :retentionExpiresAt, stored_at = :storedAt
                                WHERE dataset_id = :datasetId AND state = 'QUARANTINED'
                                """)
                                .bind("handleHash", handleHash)
                                .bind("storageClass", request.storageClass().name())
                                .bind("retentionJobId", retentionJobId)
                                .bind("retentionExpiresAt", request.retentionExpiresAt())
                                .bind("storedAt", storedAt)
                                .bind("datasetId", request.datasetId())
                                .fetch().rowsUpdated()
                                .flatMap(updated -> updated == 1
                                        ? Mono.just(claim)
                                        : Mono.error(failure(TestDataFailureCode.STORAGE_MISMATCH,
                                        "J6_DATASET_STORAGE_TRANSITION_REJECTED")))
                                .flatMap(result -> databaseClient.sql("""
                                        INSERT INTO agent_j6_cleanup_queue(
                                            retention_job_id, dataset_id, due_at, next_attempt_at
                                        ) VALUES (:jobId, :datasetId, :dueAt, :dueAt)
                                        """)
                                        .bind("jobId", retentionJobId)
                                        .bind("datasetId", request.datasetId())
                                        .bind("dueAt", request.retentionExpiresAt())
                                        .fetch().rowsUpdated().thenReturn(result));
                    });
                });
    }

    private Mono<BindingClaim> bindSyntheticDataset(BindingRequest request) {
        return Mono.zip(
                        readRuntimeSpecification(request.planId()),
                        readDataset(request.datasetId(), true),
                        requireLifecycleDocument(
                                request.planId(), request.provisionHash(), "PROVISION")
                                .thenReturn(Boolean.TRUE))
                .flatMap(tuple -> {
                    RuntimeSpecification spec = tuple.getT1();
                    StoredDataset dataset = tuple.getT2();
                    requireBindingRequest(request, spec, dataset);
                    return databaseNow().flatMap(boundAt -> {
                        UUID receiptId = stableUuid("j6-binding-receipt", request.requestId(),
                                request.datasetId(), request.bindingsHash());
                        String receipt = operationReceipt(OperationKind.BINDING,
                                hashing.hashCanonical(request), request.datasetId(),
                                request.bindingsHash(), boundAt);
                        BindingClaim claim = new BindingClaim(
                                receiptId, request.datasetId(), request.manifestHash(),
                                request.bindingsHash(), request.bindings().size(), CheckStatus.PASSED,
                                BINDER_ID, boundAt, receipt);
                        return Flux.fromIterable(request.bindings())
                                .concatMap(binding -> databaseClient.sql("""
                                        INSERT INTO agent_j6_local_dataset_bindings(
                                            binding_id, binding_receipt_id, dataset_id, test_id,
                                            environment_id, data_alias, required_schema_hash,
                                            bindings_hash, created_at
                                        ) VALUES (
                                            :bindingId, :receiptId, :datasetId, :testId,
                                            :environmentId, :dataAlias, :schemaHash,
                                            :bindingsHash, :createdAt
                                        )
                                        """)
                                        .bind("bindingId", stableUuid("j6-binding", request.datasetId(),
                                                binding.stableKey()))
                                        .bind("receiptId", receiptId)
                                        .bind("datasetId", request.datasetId())
                                        .bind("testId", binding.testId())
                                        .bind("environmentId", binding.environmentId())
                                        .bind("dataAlias", binding.dataAlias())
                                        .bind("schemaHash", binding.requiredSchemaHash())
                                        .bind("bindingsHash", request.bindingsHash())
                                        .bind("createdAt", boundAt)
                                        .fetch().rowsUpdated())
                                .then(Mono.just(claim));
                    });
                });
    }

    private Mono<IssuanceClaim> issueSyntheticDataset(IssuanceRequest request) {
        return Mono.zip(
                        readDataset(request.datasetId(), true),
                        readBindingOperation(request.datasetId(), request.bindingReceiptId()))
                .flatMap(tuple -> {
                    StoredDataset dataset = tuple.getT1();
                    StoredOperation binding = tuple.getT2();
                    requireIssuanceRequest(request, dataset, binding);
                    return databaseNow().flatMap(issuedAt -> {
                        Instant expiresAt = minimum(request.retentionExpiresAt(),
                                issuedAt.plus(Duration.ofHours(1)));
                        if (!expiresAt.isAfter(issuedAt)) {
                            return Mono.error(failure(TestDataFailureCode.ISSUANCE_MISMATCH,
                                    "J6_ACCESS_WINDOW_ALREADY_EXPIRED"));
                        }
                        UUID issuanceId = stableUuid("j6-issuance-receipt",
                                request.requestId(), request.datasetId(), request.audienceHash());
                        String grantHash = hashing.hashCanonical(Map.of(
                                "schemaVersion", "j6-local-access-grant-v1",
                                "issuanceReceiptId", issuanceId,
                                "datasetId", request.datasetId(),
                                "bindingReceiptId", request.bindingReceiptId(),
                                "audienceHash", request.audienceHash(),
                                "expiresAt", expiresAt));
                        String receipt = operationReceipt(OperationKind.ISSUANCE,
                                hashing.hashCanonical(request), request.datasetId(), grantHash, issuedAt);
                        IssuanceClaim claim = new IssuanceClaim(
                                issuanceId, request.datasetId(), request.bindingReceiptId(),
                                request.storageHandleHash(), request.audienceHash(), grantHash,
                                CheckStatus.PASSED, issuedAt, expiresAt, receipt);
                        return databaseClient.sql("""
                                INSERT INTO agent_j6_local_access_grants(
                                    grant_id, issuance_receipt_id, dataset_id, binding_receipt_id,
                                    audience_hash, access_grant_hash, issued_at, expires_at
                                ) VALUES (
                                    :grantId, :issuanceId, :datasetId, :bindingReceiptId,
                                    :audienceHash, :grantHash, :issuedAt, :expiresAt
                                )
                                """)
                                .bind("grantId", stableUuid("j6-access-grant", issuanceId))
                                .bind("issuanceId", issuanceId)
                                .bind("datasetId", request.datasetId())
                                .bind("bindingReceiptId", request.bindingReceiptId())
                                .bind("audienceHash", request.audienceHash())
                                .bind("grantHash", grantHash)
                                .bind("issuedAt", issuedAt)
                                .bind("expiresAt", expiresAt)
                                .fetch().rowsUpdated()
                                .then(databaseClient.sql("""
                                        UPDATE agent_j6_local_datasets
                                        SET state = 'ISSUED', issued_at = :issuedAt
                                        WHERE dataset_id = :datasetId AND state = 'STORED'
                                        """)
                                        .bind("issuedAt", issuedAt)
                                        .bind("datasetId", request.datasetId())
                                        .fetch().rowsUpdated())
                                .flatMap(updated -> updated == 1
                                        ? Mono.just(claim)
                                        : Mono.error(failure(TestDataFailureCode.ISSUANCE_MISMATCH,
                                        "J6_DATASET_ISSUANCE_TRANSITION_REJECTED")));
                    });
                });
    }

    private Mono<CleanupClaim> cleanupSyntheticDataset(CleanupRequest request) {
        return requireCleanupAuthorization(request)
                .then(databaseClient.sql("""
                        SELECT deleted_object_count, residual_object_count, cleaned_at, resulting_state
                        FROM purge_agent_j6_local_dataset(
                            :datasetId, 'JOURNEY', :actionHash, :requestedAt
                        )
                        """)
                        .bind("datasetId", request.datasetId())
                        .bind("actionHash", request.actionHash())
                        .bind("requestedAt", request.requestedAt())
                        .map((row, metadata) -> new PurgeResult(
                                number(row.get("deleted_object_count")),
                                number(row.get("residual_object_count")),
                                Objects.requireNonNull(row.get("cleaned_at", Instant.class)),
                                required(row.get("resulting_state", String.class),
                                        "resultingState", 32)))
                        .one())
                .flatMap(purged -> {
                    if (purged.deletedCount() < 1 || purged.residualCount() != 0
                            || !"CLEANED".equals(purged.state())) {
                        return Mono.error(failure(TestDataFailureCode.CLEANUP_FAILED,
                                "J6_PHYSICAL_CLEANUP_NOT_CONFIRMED"));
                    }
                    String receipt = operationReceipt(OperationKind.CLEANUP,
                            hashing.hashCanonical(request), request.datasetId(),
                            request.storageHandleHash(), purged.cleanedAt());
                    CleanupClaim claim = new CleanupClaim(
                            stableUuid("j6-cleanup-receipt", request.requestId(), request.datasetId()),
                            request.datasetId(), request.manifestHash(), request.contentHash(),
                            request.storageHandleHash(), CleanupStatus.DELETED, CheckStatus.PASSED,
                            purged.deletedCount(), CLEANER_ID, purged.cleanedAt(), receipt);
                    return databaseClient.sql("""
                            UPDATE agent_j6_cleanup_queue
                            SET cleanup_receipt_hash = :receiptHash
                            WHERE dataset_id = :datasetId AND state = 'JOURNEY_CLEANED'
                            """)
                            .bind("receiptHash", receipt)
                            .bind("datasetId", request.datasetId())
                            .fetch().rowsUpdated()
                            .flatMap(updated -> updated == 1
                                    ? Mono.just(claim)
                                    : Mono.error(failure(TestDataFailureCode.CLEANUP_FAILED,
                                    "J6_CLEANUP_QUEUE_CONFIRMATION_MISSING")));
                });
    }

    private <T> Mono<T> exactOperation(
            OperationKind kind,
            UUID operationId,
            UUID datasetId,
            UUID planId,
            Scope scope,
            Object request,
            Class<T> claimType,
            Supplier<Mono<T>> action
    ) {
        String requestHash = hashing.hashCanonical(request);
        String requestJson = json(request);
        Mono<T> work = lock("operation:" + operationId)
                .then(findOperation(operationId))
                .flatMap(existing -> existing
                        .<Mono<T>>map(stored -> Mono.just(requireOperationReplay(
                                kind, datasetId, planId, scope, requestHash, stored, claimType)))
                        .orElseGet(() -> Objects.requireNonNull(action.get(), "operation action")
                                .switchIfEmpty(Mono.error(failure(
                                        TestDataFailureCode.STORAGE_UNAVAILABLE,
                                        "J6_LOCAL_OPERATION_EMPTY")))
                                .flatMap(claim -> appendOperation(
                                        kind, operationId, datasetId, planId, scope,
                                        requestHash, requestJson, claim))));
        return transactions.transactional(work)
                .onErrorMap(this::mapDatabaseFailure);
    }

    private <T> Mono<T> appendOperation(
            OperationKind kind,
            UUID operationId,
            UUID datasetId,
            UUID planId,
            Scope scope,
            String requestHash,
            String requestJson,
            T claim
    ) {
        String claimJson = json(claim);
        String claimHash = hashing.claimHash(claim);
        String receiptDigest = claimReceipt(claim);
        Instant completedAt = claimTime(claim);
        UUID ownerToken = stableUuid("j6-operation-owner", operationId, requestHash);
        return databaseClient.sql("""
                INSERT INTO agent_j6_local_operation_reservations(
                    operation_id, operation_kind, dataset_id, plan_id, workspace_id,
                    tenant_id, project_id, session_id, request_hash, request_json,
                    status, owner_token, reserved_at, claim_hash, receipt_digest,
                    claim_json, completed_at
                ) VALUES (
                    :operationId, :kind, :datasetId, :planId, :workspaceId,
                    :tenantId, :projectId, :sessionId, :requestHash, :requestJson,
                    'COMPLETED', :ownerToken, :reservedAt, :claimHash, :receiptDigest,
                    :claimJson, :completedAt
                )
                """)
                .bind("operationId", operationId)
                .bind("kind", kind.name())
                .bind("datasetId", datasetId)
                .bind("planId", planId)
                .bind("workspaceId", scope.workspaceId())
                .bind("tenantId", scope.tenantId())
                .bind("projectId", scope.projectId())
                .bind("sessionId", scope.sessionId())
                .bind("requestHash", requestHash)
                .bind("requestJson", requestJson)
                .bind("ownerToken", ownerToken)
                .bind("reservedAt", completedAt)
                .bind("claimHash", claimHash)
                .bind("receiptDigest", receiptDigest)
                .bind("claimJson", claimJson)
                .bind("completedAt", completedAt)
                .fetch().rowsUpdated()
                .flatMap(inserted -> inserted == 1
                        ? Mono.just(claim)
                        : Mono.error(failure(TestDataFailureCode.STORAGE_UNAVAILABLE,
                        "J6_OPERATION_RECEIPT_NOT_STORED")));
    }

    private Mono<Optional<StoredOperation>> findOperation(UUID operationId) {
        return databaseClient.sql("""
                SELECT operation_kind, dataset_id, plan_id, workspace_id, tenant_id,
                       project_id, session_id, request_hash, claim_hash, receipt_digest,
                       claim_json, completed_at
                FROM agent_j6_local_operation_reservations
                WHERE operation_id = :operationId
                """)
                .bind("operationId", operationId)
                .map((row, metadata) -> new StoredOperation(
                        required(row.get("operation_kind", String.class), "operationKind", 32),
                        row.get("dataset_id", UUID.class), row.get("plan_id", UUID.class),
                        row.get("workspace_id", UUID.class), row.get("tenant_id", String.class),
                        row.get("project_id", UUID.class), row.get("session_id", UUID.class),
                        row.get("request_hash", String.class), row.get("claim_hash", String.class),
                        row.get("receipt_digest", String.class), row.get("claim_json", String.class),
                        row.get("completed_at", Instant.class)))
                .one().map(Optional::of).defaultIfEmpty(Optional.empty());
    }

    private <T> T requireOperationReplay(
            OperationKind kind,
            UUID datasetId,
            UUID planId,
            Scope scope,
            String requestHash,
            StoredOperation stored,
            Class<T> claimType
    ) {
        if (!kind.name().equals(stored.kind())
                || !datasetId.equals(stored.datasetId())
                || !planId.equals(stored.planId())
                || !scope.workspaceId().equals(stored.workspaceId())
                || !scope.tenantId().equals(stored.tenantId())
                || !scope.projectId().equals(stored.projectId())
                || !scope.sessionId().equals(stored.sessionId())
                || !requestHash.equals(stored.requestHash())) {
            throw failure(TestDataFailureCode.IDEMPOTENCY_CONFLICT,
                    "J6_OPERATION_REPLAY_BINDING_MISMATCH");
        }
        T claim = decode(stored.claimJson(), claimType, "J6_OPERATION_CLAIM_INVALID");
        if (!stored.claimHash().equals(hashing.claimHash(claim))
                || !stored.receiptDigest().equals(claimReceipt(claim))
                || !stored.completedAt().equals(claimTime(claim))) {
            throw failure(TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED,
                    "J6_OPERATION_REPLAY_CLAIM_CORRUPT");
        }
        return claim;
    }

    private Mono<VerificationSource> findVerificationSource(ReceiptVerificationRequest request) {
        return switch (request.kind()) {
            case PRIVACY_POLICY -> findPolicyVerificationSource(request);
            case APPROVAL -> findApprovalVerificationSource(request);
            case MATERIALIZATION, VALIDATION, STORAGE, BINDING, ISSUANCE, CLEANUP ->
                    findOperationVerificationSource(request);
        };
    }

    private Mono<VerificationSource> findPolicyVerificationSource(
            ReceiptVerificationRequest request
    ) {
        return databaseClient.sql("""
                SELECT authority_hash, privacy_policy_json, requested_at
                FROM agent_j6_verified_test_data_specs
                WHERE workspace_id = :workspaceId AND tenant_id = :tenantId
                  AND project_id = :projectId AND session_id = :sessionId
                  AND policy_action_hash = :actionHash
                  AND policy_claim_hash = :claimHash
                  AND policy_receipt_digest = :receiptDigest
                """)
                .bind("workspaceId", request.scope().workspaceId())
                .bind("tenantId", request.scope().tenantId())
                .bind("projectId", request.scope().projectId())
                .bind("sessionId", request.scope().sessionId())
                .bind("actionHash", request.actionHash())
                .bind("claimHash", request.claimHash())
                .bind("receiptDigest", request.externalReceiptDigest())
                .map((row, metadata) -> {
                    String policyJson = row.get("privacy_policy_json", String.class);
                    var context = decode(policyJson,
                            com.svedentsov.qa.orchestration.runtime.workspace
                                    .WorkspaceJourneyTestDataContexts.PrivacyPolicyContext.class,
                            "J6_STORED_POLICY_CONTEXT_INVALID");
                    return new VerificationSource(
                            required(row.get("authority_hash", String.class), "authorityHash", 64),
                            Objects.requireNonNull(row.get("requested_at", Instant.class)),
                            context.policy().expiresAt());
                }).one();
    }

    private Mono<VerificationSource> findApprovalVerificationSource(
            ReceiptVerificationRequest request
    ) {
        return databaseClient.sql("""
                SELECT authority_snapshot_hash, approved_at, expires_at
                FROM agent_j6_cleanup_authorizations
                WHERE workspace_id = :workspaceId AND tenant_id = :tenantId
                  AND project_id = :projectId AND session_id = :sessionId
                  AND action_hash = :actionHash
                  AND receipt_digest = :receiptDigest
                """)
                .bind("workspaceId", request.scope().workspaceId())
                .bind("tenantId", request.scope().tenantId())
                .bind("projectId", request.scope().projectId())
                .bind("sessionId", request.scope().sessionId())
                .bind("actionHash", request.actionHash())
                .bind("receiptDigest", request.externalReceiptDigest())
                .map((row, metadata) -> new ApprovalSource(
                        required(row.get("authority_snapshot_hash", String.class),
                                "authoritySnapshotHash", 64),
                        Objects.requireNonNull(row.get("approved_at", Instant.class)),
                        Objects.requireNonNull(row.get("expires_at", Instant.class))))
                .one()
                .flatMap(source -> findCleanupAuthorizationByReceipt(
                                request.externalReceiptDigest())
                        .filter(claim -> hashing.claimHash(claim).equals(request.claimHash()))
                        .map(ignored -> new VerificationSource(
                                source.evidenceHash(), source.verifiedAt(), source.expiresAt())));
    }

    private Mono<VerificationSource> findOperationVerificationSource(
            ReceiptVerificationRequest request
    ) {
        String kind = request.kind().name();
        return databaseClient.sql("""
                SELECT operation_id, request_hash, claim_hash, completed_at
                FROM agent_j6_local_operation_reservations
                WHERE operation_kind = :kind
                  AND workspace_id = :workspaceId AND tenant_id = :tenantId
                  AND project_id = :projectId AND session_id = :sessionId
                  AND request_hash = :actionHash AND claim_hash = :claimHash
                  AND receipt_digest = :receiptDigest
                """)
                .bind("kind", kind)
                .bind("workspaceId", request.scope().workspaceId())
                .bind("tenantId", request.scope().tenantId())
                .bind("projectId", request.scope().projectId())
                .bind("sessionId", request.scope().sessionId())
                .bind("actionHash", request.actionHash())
                .bind("claimHash", request.claimHash())
                .bind("receiptDigest", request.externalReceiptDigest())
                .map((row, metadata) -> {
                    UUID operationId = Objects.requireNonNull(row.get("operation_id", UUID.class));
                    Instant completedAt = Objects.requireNonNull(
                            row.get("completed_at", Instant.class));
                    return new VerificationSource(
                            hashing.hashCanonical(Map.of(
                                    "schemaVersion", "j6-operation-verification-source-v1",
                                    "operationId", operationId,
                                    "requestHash", request.actionHash(),
                                    "claimHash", request.claimHash(),
                                    "receiptDigest", request.externalReceiptDigest())),
                            completedAt, completedAt.plus(Duration.ofDays(1)));
                }).one();
    }

    private Mono<ReceiptVerification> appendVerification(
            ReceiptVerificationRequest request,
            String requestHash,
            VerificationSource source
    ) {
        if (source.verifiedAt().isBefore(request.requestedAt())
                || !source.expiresAt().isAfter(source.verifiedAt())) {
            return Mono.error(failure(TestDataFailureCode.RECEIPT_EXPIRED,
                    "J6_VERIFICATION_SOURCE_TIME_INVALID"));
        }
        String evidenceHash = hashing.hashCanonical(Map.of(
                "schemaVersion", "j6-receipt-verification-evidence-v1",
                "sourceEvidenceHash", source.evidenceHash(),
                "verificationRequestHash", requestHash,
                "verifiedAt", source.verifiedAt()));
        ReceiptVerification draft = new ReceiptVerification(
                request.requestId(), request.kind(), request.actionHash(), request.claimHash(),
                request.externalReceiptDigest(), VerificationVerdict.VERIFIED, VERIFIER_ID,
                evidenceHash, source.verifiedAt(), source.expiresAt(), ZERO_SHA256);
        ReceiptVerification verification = new ReceiptVerification(
                draft.requestId(), draft.kind(), draft.actionHash(), draft.claimHash(),
                draft.externalReceiptDigest(), draft.verdict(), draft.verifierId(),
                draft.verificationEvidenceHash(), draft.verifiedAt(), draft.expiresAt(),
                hashing.verificationHash(draft));
        String json = json(verification);
        return databaseClient.sql("""
                INSERT INTO agent_j6_receipt_verifications(
                    verification_request_id, verification_kind, workspace_id, tenant_id,
                    project_id, session_id, request_hash, source_receipt_digest,
                    verification_json, verification_hash, verified_at, expires_at
                ) VALUES (
                    :requestId, :kind, :workspaceId, :tenantId,
                    :projectId, :sessionId, :requestHash, :receiptDigest,
                    :verificationJson, :verificationHash, :verifiedAt, :expiresAt
                )
                """)
                .bind("requestId", request.requestId())
                .bind("kind", request.kind().name())
                .bind("workspaceId", request.scope().workspaceId())
                .bind("tenantId", request.scope().tenantId())
                .bind("projectId", request.scope().projectId())
                .bind("sessionId", request.scope().sessionId())
                .bind("requestHash", requestHash)
                .bind("receiptDigest", request.externalReceiptDigest())
                .bind("verificationJson", json)
                .bind("verificationHash", verification.receiptHash())
                .bind("verifiedAt", verification.verifiedAt())
                .bind("expiresAt", verification.expiresAt())
                .fetch().rowsUpdated().thenReturn(verification);
    }

    private Mono<Optional<StoredVerification>> findVerification(UUID requestId) {
        return databaseClient.sql("""
                SELECT verification_kind, workspace_id, tenant_id, project_id, session_id,
                       request_hash, source_receipt_digest, verification_json,
                       verification_hash, verified_at, expires_at
                FROM agent_j6_receipt_verifications
                WHERE verification_request_id = :requestId
                """)
                .bind("requestId", requestId)
                .map((row, metadata) -> new StoredVerification(
                        row.get("verification_kind", String.class),
                        row.get("workspace_id", UUID.class), row.get("tenant_id", String.class),
                        row.get("project_id", UUID.class), row.get("session_id", UUID.class),
                        row.get("request_hash", String.class),
                        row.get("source_receipt_digest", String.class),
                        row.get("verification_json", String.class),
                        row.get("verification_hash", String.class),
                        row.get("verified_at", Instant.class), row.get("expires_at", Instant.class)))
                .one().map(Optional::of).defaultIfEmpty(Optional.empty());
    }

    private ReceiptVerification requireVerificationReplay(
            ReceiptVerificationRequest request,
            String requestHash,
            StoredVerification stored
    ) {
        ReceiptVerification verification = decode(stored.json(), ReceiptVerification.class,
                "J6_STORED_VERIFICATION_INVALID");
        if (!request.kind().name().equals(stored.kind())
                || !request.scope().workspaceId().equals(stored.workspaceId())
                || !request.scope().tenantId().equals(stored.tenantId())
                || !request.scope().projectId().equals(stored.projectId())
                || !request.scope().sessionId().equals(stored.sessionId())
                || !requestHash.equals(stored.requestHash())
                || !request.externalReceiptDigest().equals(stored.sourceReceiptDigest())
                || !stored.verificationHash().equals(verification.receiptHash())
                || !verification.receiptHash().equals(hashing.verificationHash(verification))
                || !stored.verifiedAt().equals(verification.verifiedAt())
                || !stored.expiresAt().equals(verification.expiresAt())) {
            throw failure(TestDataFailureCode.IDEMPOTENCY_CONFLICT,
                    "J6_VERIFICATION_REPLAY_CONFLICT");
        }
        return verification;
    }

    private Mono<Integer> expireDataset(UUID datasetId) {
        Mono<Integer> work = lock("retention:" + datasetId)
                .then(databaseClient.sql("""
                        SELECT deleted_object_count, residual_object_count, cleaned_at, resulting_state
                        FROM purge_agent_j6_local_dataset(
                            :datasetId, 'RETENTION', NULL, clock_timestamp()
                        )
                        """)
                        .bind("datasetId", datasetId)
                        .map((row, metadata) -> new PurgeResult(
                                number(row.get("deleted_object_count")),
                                number(row.get("residual_object_count")),
                                Objects.requireNonNull(row.get("cleaned_at", Instant.class)),
                                required(row.get("resulting_state", String.class),
                                        "resultingState", 32)))
                        .one())
                .flatMap(result -> {
                    if (result.deletedCount() < 1 || result.residualCount() != 0
                            || !"RETENTION_CLEANED".equals(result.state())) {
                        return Mono.error(failure(TestDataFailureCode.CLEANUP_FAILED,
                                "J6_RETENTION_CLEANUP_NOT_CONFIRMED"));
                    }
                    String receipt = hashing.hashCanonical(Map.of(
                            "schemaVersion", "j6-retention-cleanup-receipt-v1",
                            "datasetId", datasetId,
                            "deletedObjectCount", result.deletedCount(),
                            "cleanedAt", result.cleanedAt()));
                    return databaseClient.sql("""
                            UPDATE agent_j6_cleanup_queue
                            SET cleanup_receipt_hash = :receipt
                            WHERE dataset_id = :datasetId AND state = 'CLEANED'
                            """)
                            .bind("receipt", receipt)
                            .bind("datasetId", datasetId)
                            .fetch().rowsUpdated()
                            .map(updated -> updated == 1 ? 1 : 0);
                });
        return transactions.transactional(work)
                .onErrorResume(error -> recordRetentionFailure(datasetId, error).thenReturn(0));
    }

    private Mono<Void> recordRetentionFailure(UUID datasetId, Throwable error) {
        String code = sanitizeError(error);
        return databaseClient.sql("""
                UPDATE agent_j6_cleanup_queue
                SET state = 'RETRY', attempt_count = attempt_count + 1,
                    next_attempt_at = clock_timestamp()
                        + make_interval(secs => LEAST(3600, 30 * (attempt_count + 1))),
                    last_error_code = :errorCode
                WHERE dataset_id = :datasetId AND state IN ('PENDING', 'RETRY')
                """)
                .bind("errorCode", code)
                .bind("datasetId", datasetId)
                .fetch().rowsUpdated().then();
    }

    private Mono<Void> requireCleanupAuthorization(CleanupRequest request) {
        return databaseClient.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM agent_j6_cleanup_authorizations cleanup_auth
                    WHERE cleanup_auth.dataset_id = :datasetId
                      AND cleanup_auth.plan_id = :planId
                      AND cleanup_auth.workspace_id = :workspaceId
                      AND cleanup_auth.tenant_id = :tenantId
                      AND cleanup_auth.project_id = :projectId
                      AND cleanup_auth.session_id = :sessionId
                      AND cleanup_auth.action_hash = :actionHash
                      AND cleanup_auth.used_at IS NULL
                      AND :requestedAt >= cleanup_auth.approved_at
                      AND :requestedAt < cleanup_auth.expires_at
                ) AS allowed
                """)
                .bind("datasetId", request.datasetId())
                .bind("planId", request.planId())
                .bind("workspaceId", request.scope().workspaceId())
                .bind("tenantId", request.scope().tenantId())
                .bind("projectId", request.scope().projectId())
                .bind("sessionId", request.scope().sessionId())
                .bind("actionHash", request.actionHash())
                .bind("requestedAt", request.requestedAt())
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("allowed", Boolean.class)))
                .one()
                .flatMap(allowed -> allowed ? Mono.<Void>empty()
                        : Mono.error(failure(TestDataFailureCode.APPROVAL_REJECTED,
                        "J6_CLEANUP_AUTHORIZATION_NOT_VERIFIED")));
    }

    private void requireSupportedSpecification(VerifiedSpecification value) {
        DataSchemaContext schema = value.dataSchema();
        PrivacyPolicyClaim policy = value.privacyPolicy().policy();
        if (schema.strategy() != TestDataStrategy.SYNTHETIC
                || schema.sourceClass() != DataSourceClass.NONE
                && schema.sourceClass() != DataSourceClass.GENERATED
                || schema.mutationMode().dangerous()) {
            throw failure(TestDataFailureCode.SOURCE_FORBIDDEN,
                    "J6_LOCAL_GATEWAY_HAS_NO_VERIFIED_REAL_DATA_SOURCE");
        }
        if (schema.requestedRows() > MAX_LOCAL_ROWS
                || !value.allowedEnvironment().allows(
                schema, value.scope().projectId(), value.requestedAt())
                || !policy.allowedStrategies().contains(schema.strategy())
                || !policy.allowedSources().contains(schema.sourceClass())
                || !policy.allowedSensitivities().contains(schema.sensitivity())
                || !policy.allowedStorageClasses().contains(schema.storageClass())
                || schema.requestedRows() > policy.maxRows()
                || schema.retentionSeconds() > policy.maxRetentionSeconds()
                || value.requestedAt().isBefore(policy.validFrom())
                || !value.requestedAt().isBefore(policy.expiresAt())) {
            throw failure(TestDataFailureCode.POLICY_REJECTED,
                    "J6_VERIFIED_CONTEXT_POLICY_MISMATCH");
        }
    }

    private void requireMaterializationSpecification(
            MaterializationRequest request,
            RuntimeSpecification specification
    ) {
        DataSchemaContext schema = specification.schema();
        if (!request.scope().equals(specification.scope())
                || request.strategy() != schema.strategy()
                || request.sourceClass() != schema.sourceClass()
                || !request.sourceSnapshotHash().equals(schema.sourceSnapshotHash())
                || !request.schemaHash().equals(schema.schemaHash())
                || !request.constraintsHash().equals(schema.constraintsHash())
                || request.requestedRows() != schema.requestedRows()
                || !request.deterministicSeed().equals(schema.deterministicSeed())
                || request.mutationMode() != schema.mutationMode()) {
            throw failure(TestDataFailureCode.MATERIALIZATION_MISMATCH,
                    "J6_MATERIALIZATION_SPECIFICATION_MISMATCH");
        }
    }

    private void requireValidationBinding(
            ValidationRequest request,
            RuntimeSpecification spec,
            DatasetPayload dataset,
            String materializationClaimHash
    ) {
        if (!request.scope().equals(spec.scope())
                || !request.materializationClaimHash().equals(materializationClaimHash)
                || !request.manifestHash().equals(dataset.manifestHash())
                || !request.schemaHash().equals(spec.schema().schemaHash())
                || !request.constraintsHash().equals(spec.schema().constraintsHash())
                || !request.policyHash().equals(spec.policy().policyHash())
                || request.strategy() != TestDataStrategy.SYNTHETIC
                || request.expectedRows() != dataset.rowCount()
                || !request.datasetId().equals(dataset.datasetId())) {
            throw failure(TestDataFailureCode.VALIDATION_FAILED,
                    "J6_VALIDATION_TARGET_MISMATCH");
        }
    }

    private void requireStoreBinding(
            StoreRequest request,
            RuntimeSpecification spec,
            StoredDataset dataset
    ) {
        if (!request.scope().equals(spec.scope())
                || !request.datasetId().equals(dataset.datasetId())
                || !request.planId().equals(dataset.planId())
                || !request.manifestHash().equals(dataset.manifestHash())
                || !request.contentHash().equals(dataset.contentHash())
                || request.storageClass() != spec.schema().storageClass()
                || !"QUARANTINED".equals(dataset.state())) {
            throw failure(TestDataFailureCode.STORAGE_MISMATCH,
                    "J6_STORAGE_TARGET_MISMATCH");
        }
    }

    private void requireBindingRequest(
            BindingRequest request,
            RuntimeSpecification spec,
            StoredDataset dataset
    ) {
        if (!request.scope().equals(spec.scope())
                || !request.datasetId().equals(dataset.datasetId())
                || !request.manifestHash().equals(dataset.manifestHash())
                || !request.storageHandleHash().equals(dataset.storageHandleHash())
                || !"STORED".equals(dataset.state())
                || !hashing.bindingsHash(request.bindings()).equals(request.bindingsHash())
                || request.bindings().stream().anyMatch(binding ->
                !binding.requiredSchemaHash().equals(spec.schema().schemaHash())
                        || !binding.environmentId().equals(
                        spec.environment().environmentId()))) {
            throw failure(TestDataFailureCode.BINDING_MISMATCH,
                    "J6_BINDING_TARGET_OR_ENVIRONMENT_MISMATCH");
        }
    }

    private void requireIssuanceRequest(
            IssuanceRequest request,
            StoredDataset dataset,
            StoredOperation binding
    ) {
        BindingClaim bindingClaim = decode(binding.claimJson(), BindingClaim.class,
                "J6_STORED_BINDING_CLAIM_INVALID");
        if (!request.datasetId().equals(dataset.datasetId())
                || !request.planId().equals(dataset.planId())
                || !request.storageHandleHash().equals(dataset.storageHandleHash())
                || !"STORED".equals(dataset.state())
                || !request.bindingReceiptId().equals(bindingClaim.bindingReceiptId())
                || !request.bindingClaimHash().equals(binding.claimHash())
                || !request.retentionExpiresAt().equals(dataset.retentionExpiresAt())) {
            throw failure(TestDataFailureCode.ISSUANCE_MISMATCH,
                    "J6_ISSUANCE_TARGET_MISMATCH");
        }
    }

    private ObjectNode syntheticPayload(UUID datasetId, DataSchemaContext schema) {
        ObjectNode root = mapper.createObjectNode();
        root.put("schemaVersion", "j6-synthetic-dataset-v1");
        root.put("datasetId", datasetId.toString());
        root.put("schemaHash", schema.schemaHash());
        ArrayNode rows = root.putArray("rows");
        for (long index = 0; index < schema.requestedRows(); index++) {
            ObjectNode row = rows.addObject();
            for (DataField field : schema.fields()) {
                putSyntheticValue(row, field, index, schema.deterministicSeed());
            }
        }
        return root;
    }

    private void putSyntheticValue(
            ObjectNode row,
            DataField field,
            long index,
            String seed
    ) {
        String coordinate = seed + '\u0000' + field.name() + '\u0000' + index;
        String token = hashing.sha256(coordinate).substring(0, 16);
        switch (field.type()) {
            case STRING -> {
                String value;
                if (field.sensitive()) {
                    value = field.name().toLowerCase(Locale.ROOT).contains("email")
                            ? "synthetic-" + token + "@example.test"
                            : "synthetic-secret-" + token;
                } else {
                    value = "sample-" + field.name() + "-" + token;
                }
                row.put(field.name(), value.substring(0, Math.min(value.length(), field.maxLength())));
            }
            case INTEGER -> row.put(field.name(), index + 1);
            case DECIMAL -> row.put(field.name(), BigDecimal.valueOf(index + 1, 2));
            case BOOLEAN -> row.put(field.name(), index % 2 == 0);
            case DATE -> row.put(field.name(), LocalDate.of(2020, 1, 1)
                    .plusDays(index % 3_650).toString());
            case TIMESTAMP -> row.put(field.name(), Instant.parse("2020-01-01T00:00:00Z")
                    .plus(index, ChronoUnit.MINUTES).toString());
            case UUID -> row.put(field.name(), stableUuid("j6-value", coordinate).toString());
        }
    }

    private void validatePayload(JsonNode payload, UUID datasetId, DataSchemaContext schema) {
        if (payload == null || !payload.isObject() || !fields(payload).equals(PAYLOAD_FIELDS)
                || !"j6-synthetic-dataset-v1".equals(payload.path("schemaVersion").asText())
                || !datasetId.toString().equals(payload.path("datasetId").asText())
                || !schema.schemaHash().equals(payload.path("schemaHash").asText())
                || !payload.path("rows").isArray()
                || payload.path("rows").size() != schema.requestedRows()) {
            throw failure(TestDataFailureCode.VALIDATION_FAILED,
                    "J6_SYNTHETIC_PAYLOAD_ENVELOPE_INVALID");
        }
        Set<String> expectedFields = schema.fields().stream()
                .map(DataField::name).collect(java.util.stream.Collectors.toUnmodifiableSet());
        for (JsonNode row : payload.path("rows")) {
            if (!row.isObject() || !fields(row).equals(expectedFields)) {
                throw failure(TestDataFailureCode.VALIDATION_FAILED,
                        "J6_SYNTHETIC_ROW_SHAPE_INVALID");
            }
            for (DataField field : schema.fields()) {
                JsonNode value = row.path(field.name());
                if (!validType(value, field)
                        || field.sensitive() && value.isTextual()
                        && !value.asText().startsWith("synthetic-")) {
                    throw failure(TestDataFailureCode.VALIDATION_FAILED,
                            "J6_SYNTHETIC_FIELD_VALUE_INVALID:" + field.name());
                }
            }
        }
    }

    private boolean validType(JsonNode value, DataField field) {
        return switch (field.type()) {
            case STRING -> value.isTextual() && !value.asText().isBlank()
                    && value.asText().length() <= field.maxLength();
            case INTEGER -> value.isIntegralNumber();
            case DECIMAL -> value.isNumber();
            case BOOLEAN -> value.isBoolean();
            case DATE -> value.isTextual() && parseDate(value.asText());
            case TIMESTAMP -> value.isTextual() && parseInstant(value.asText());
            case UUID -> value.isTextual() && parseUuid(value.asText());
        };
    }

    private Mono<RuntimeSpecification> readRuntimeSpecification(UUID planId) {
        return databaseClient.sql("""
                SELECT workspace_id, task_board_id, task_id, tenant_id, project_id, session_id,
                       data_schema_json, privacy_policy_json, allowed_environment_json
                FROM agent_j6_verified_test_data_specs WHERE plan_id = :planId
                """)
                .bind("planId", planId)
                .map((row, metadata) -> new RuntimeSpecification(
                        new Scope(
                                Objects.requireNonNull(row.get("workspace_id", UUID.class)),
                                Objects.requireNonNull(row.get("task_board_id", UUID.class)),
                                Objects.requireNonNull(row.get("task_id", UUID.class)),
                                required(row.get("tenant_id", String.class), "tenantId", 120),
                                Objects.requireNonNull(row.get("project_id", UUID.class)),
                                Objects.requireNonNull(row.get("session_id", UUID.class))),
                        decode(row.get("data_schema_json", String.class), DataSchemaContext.class,
                                "J6_STORED_DATA_SCHEMA_INVALID"),
                        decode(row.get("privacy_policy_json", String.class),
                                com.svedentsov.qa.orchestration.runtime.workspace
                                        .WorkspaceJourneyTestDataContexts.PrivacyPolicyContext.class,
                                "J6_STORED_PRIVACY_POLICY_INVALID").policy(),
                        decode(row.get("allowed_environment_json", String.class),
                                com.svedentsov.qa.orchestration.runtime.workspace
                                        .WorkspaceJourneyTestDataContexts.AllowedEnvironmentContext.class,
                                "J6_STORED_ALLOWED_ENVIRONMENT_INVALID")))
                .one()
                .switchIfEmpty(Mono.error(failure(TestDataFailureCode.STORAGE_UNAVAILABLE,
                        "J6_VERIFIED_SPECIFICATION_MISSING")));
    }

    private Mono<StoredSpecification> findSpecification(UUID planId) {
        return databaseClient.sql("""
                SELECT workspace_id, task_board_id, task_id, tenant_id, project_id, session_id,
                       schema_hash, constraints_hash, source_snapshot_hash, policy_hash,
                       policy_action_hash, policy_claim_hash, policy_receipt_digest,
                       schema_artifact_hash, policy_artifact_hash, environment_artifact_hash,
                       authority_hash, data_schema_json, privacy_policy_json,
                       allowed_environment_json, requested_at
                FROM agent_j6_verified_test_data_specs WHERE plan_id = :planId
                """)
                .bind("planId", planId)
                .map((row, metadata) -> new StoredSpecification(
                        row.get("workspace_id", UUID.class), row.get("task_board_id", UUID.class),
                        row.get("task_id", UUID.class), row.get("tenant_id", String.class),
                        row.get("project_id", UUID.class), row.get("session_id", UUID.class),
                        row.get("schema_hash", String.class), row.get("constraints_hash", String.class),
                        row.get("source_snapshot_hash", String.class), row.get("policy_hash", String.class),
                        row.get("policy_action_hash", String.class), row.get("policy_claim_hash", String.class),
                        row.get("policy_receipt_digest", String.class),
                        row.get("schema_artifact_hash", String.class),
                        row.get("policy_artifact_hash", String.class),
                        row.get("environment_artifact_hash", String.class),
                        row.get("authority_hash", String.class), row.get("data_schema_json", String.class),
                        row.get("privacy_policy_json", String.class),
                        row.get("allowed_environment_json", String.class),
                        row.get("requested_at", Instant.class)))
                .one();
    }

    private Mono<DatasetPayload> readDatasetWithPayload(
            UUID datasetId,
            UUID planId,
            Scope scope
    ) {
        return databaseClient.sql("""
                SELECT dataset.dataset_id, dataset.manifest_hash, dataset.content_hash,
                       dataset.row_count,
                       pgp_sym_decrypt(dataset.encrypted_payload, :encryptionKey) AS payload_json
                FROM agent_j6_local_datasets dataset
                JOIN agent_j6_local_encryption_keys key
                  ON key.key_version = dataset.encryption_key_version
                 AND key.key_id = :keyId AND key.active
                WHERE dataset.dataset_id = :datasetId
                  AND dataset.plan_id = :planId
                  AND dataset.workspace_id = :workspaceId
                  AND dataset.tenant_id = :tenantId
                  AND dataset.project_id = :projectId
                  AND dataset.session_id = :sessionId
                  AND dataset.state IN ('QUARANTINED', 'STORED', 'ISSUED')
                  AND dataset.encrypted_payload IS NOT NULL
                """)
                .bind("datasetId", datasetId)
                .bind("planId", planId)
                .bind("workspaceId", scope.workspaceId())
                .bind("tenantId", scope.tenantId())
                .bind("projectId", scope.projectId())
                .bind("sessionId", scope.sessionId())
                .bind("encryptionKey", properties.encryptionKey())
                .bind("keyId", properties.encryptionKeyId())
                .map((row, metadata) -> {
                    String payloadJson = row.get("payload_json", String.class);
                    JsonNode payload = readTree(payloadJson, "J6_ENCRYPTED_PAYLOAD_INVALID");
                    return new DatasetPayload(
                            Objects.requireNonNull(row.get("dataset_id", UUID.class)),
                            required(row.get("manifest_hash", String.class), "manifestHash", 64),
                            required(row.get("content_hash", String.class), "contentHash", 64),
                            number(row.get("row_count")), payload);
                }).one()
                .switchIfEmpty(Mono.error(failure(TestDataFailureCode.STORAGE_UNAVAILABLE,
                        "J6_ENCRYPTED_DATASET_MISSING")));
    }

    private Mono<StoredDataset> readDataset(UUID datasetId, boolean forUpdate) {
        String suffix = forUpdate ? " FOR UPDATE" : "";
        return databaseClient.sql("""
                SELECT dataset_id, plan_id, workspace_id, tenant_id, project_id, session_id,
                       schema_hash, constraints_hash, source_snapshot_hash, content_hash,
                       manifest_hash, row_count, quarantine_handle_hash, storage_handle_hash,
                       storage_class, state, retention_job_id, retention_expires_at
                FROM agent_j6_local_datasets WHERE dataset_id = :datasetId
                """ + suffix)
                .bind("datasetId", datasetId)
                .map((row, metadata) -> new StoredDataset(
                        row.get("dataset_id", UUID.class), row.get("plan_id", UUID.class),
                        row.get("workspace_id", UUID.class), row.get("tenant_id", String.class),
                        row.get("project_id", UUID.class), row.get("session_id", UUID.class),
                        row.get("schema_hash", String.class), row.get("constraints_hash", String.class),
                        row.get("source_snapshot_hash", String.class),
                        row.get("content_hash", String.class), row.get("manifest_hash", String.class),
                        number(row.get("row_count")), row.get("quarantine_handle_hash", String.class),
                        row.get("storage_handle_hash", String.class), row.get("storage_class", String.class),
                        row.get("state", String.class), row.get("retention_job_id", String.class),
                        row.get("retention_expires_at", Instant.class)))
                .one()
                .switchIfEmpty(Mono.error(failure(TestDataFailureCode.STORAGE_UNAVAILABLE,
                        "J6_DATASET_MISSING")));
    }

    private Mono<String> findMaterializationClaimHash(UUID datasetId) {
        return databaseClient.sql("""
                SELECT claim_hash FROM agent_j6_local_operation_reservations
                WHERE dataset_id = :datasetId AND operation_kind = 'MATERIALIZATION'
                """)
                .bind("datasetId", datasetId)
                .map((row, metadata) -> required(
                        row.get("claim_hash", String.class), "claimHash", 64))
                .one()
                .switchIfEmpty(Mono.error(failure(TestDataFailureCode.MATERIALIZATION_MISSING,
                        "J6_MATERIALIZATION_RECEIPT_MISSING")));
    }

    private Mono<StoredOperation> readBindingOperation(UUID datasetId, UUID bindingReceiptId) {
        return databaseClient.sql("""
                SELECT operation_kind, dataset_id, plan_id, workspace_id, tenant_id,
                       project_id, session_id, request_hash, claim_hash, receipt_digest,
                       claim_json, completed_at
                FROM agent_j6_local_operation_reservations
                WHERE dataset_id = :datasetId AND operation_kind = 'BINDING'
                  AND claim_json::JSONB #>> '{bindingReceiptId}' = :bindingReceiptId
                """)
                .bind("datasetId", datasetId)
                .bind("bindingReceiptId", bindingReceiptId.toString())
                .map((row, metadata) -> new StoredOperation(
                        row.get("operation_kind", String.class), row.get("dataset_id", UUID.class),
                        row.get("plan_id", UUID.class), row.get("workspace_id", UUID.class),
                        row.get("tenant_id", String.class), row.get("project_id", UUID.class),
                        row.get("session_id", UUID.class), row.get("request_hash", String.class),
                        row.get("claim_hash", String.class), row.get("receipt_digest", String.class),
                        row.get("claim_json", String.class), row.get("completed_at", Instant.class)))
                .one()
                .switchIfEmpty(Mono.error(failure(TestDataFailureCode.BINDING_MISSING,
                        "J6_BINDING_RECEIPT_MISSING")));
    }

    private Mono<Void> requireVerificationHash(String verificationHash) {
        return databaseClient.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM agent_j6_receipt_verifications
                    WHERE verification_hash = :verificationHash
                      AND verification_kind = 'VALIDATION'
                ) AS present
                """)
                .bind("verificationHash", verificationHash)
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("present", Boolean.class)))
                .one()
                .flatMap(present -> present ? Mono.<Void>empty()
                        : Mono.error(failure(TestDataFailureCode.VALIDATION_UNKNOWN,
                        "J6_VALIDATION_VERIFICATION_NOT_STORED")));
    }

    private Mono<Void> requireLifecycleDocument(UUID planId, String lifecycleHash, String kind) {
        return databaseClient.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM agent_test_data_lifecycle_documents
                    WHERE plan_id = :planId AND lifecycle_hash = :lifecycleHash
                      AND document_kind = :kind
                ) AS present
                """)
                .bind("planId", planId)
                .bind("lifecycleHash", lifecycleHash)
                .bind("kind", kind)
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("present", Boolean.class)))
                .one()
                .flatMap(present -> present ? Mono.<Void>empty()
                        : Mono.error(failure(TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED,
                        "J6_PARENT_LIFECYCLE_DOCUMENT_MISSING")));
    }

    private Mono<StoredCleanupAuthorization> findCleanupAuthorization(UUID approvalId) {
        return databaseClient.sql("""
                SELECT approval_id, dataset_id, plan_id, workspace_id, tenant_id, project_id,
                       session_id, action_hash, scope_hash, policy_hash, requested_by,
                       approved_by, authority_snapshot_hash, approved_at, expires_at,
                       receipt_digest, used_at
                FROM agent_j6_cleanup_authorizations WHERE approval_id = :approvalId
                """)
                .bind("approvalId", approvalId)
                .map((row, metadata) -> cleanupAuthorization(row))
                .one();
    }

    private Mono<ApprovalClaim> findCleanupAuthorizationByReceipt(String receiptDigest) {
        return databaseClient.sql("""
                SELECT approval_id, dataset_id, plan_id, workspace_id, tenant_id, project_id,
                       session_id, action_hash, scope_hash, policy_hash, requested_by,
                       approved_by, authority_snapshot_hash, approved_at, expires_at,
                       receipt_digest, used_at
                FROM agent_j6_cleanup_authorizations WHERE receipt_digest = :receiptDigest
                """)
                .bind("receiptDigest", receiptDigest)
                .map((row, metadata) -> cleanupAuthorization(row).claim())
                .one();
    }

    private StoredCleanupAuthorization cleanupAuthorization(io.r2dbc.spi.Row row) {
        ApprovalClaim claim = new ApprovalClaim(
                Objects.requireNonNull(row.get("approval_id", UUID.class)),
                ApprovalOperation.CLEANUP_DATASET,
                required(row.get("action_hash", String.class), "actionHash", 64),
                required(row.get("scope_hash", String.class), "scopeHash", 64),
                required(row.get("policy_hash", String.class), "policyHash", 64),
                required(row.get("requested_by", String.class), "requestedBy", 160),
                required(row.get("approved_by", String.class), "approvedBy", 160),
                required(row.get("authority_snapshot_hash", String.class),
                        "authoritySnapshotHash", 64),
                Objects.requireNonNull(row.get("approved_at", Instant.class)),
                Objects.requireNonNull(row.get("expires_at", Instant.class)),
                required(row.get("receipt_digest", String.class), "receiptDigest", 64));
        return new StoredCleanupAuthorization(
                claim, row.get("dataset_id", UUID.class), row.get("plan_id", UUID.class),
                row.get("workspace_id", UUID.class), row.get("tenant_id", String.class),
                row.get("project_id", UUID.class), row.get("session_id", UUID.class),
                row.get("used_at", Instant.class));
    }

    private ApprovalClaim requireApprovalReplay(
            ApprovalClaim expected,
            StoredCleanupAuthorization stored
    ) {
        if (!expected.equals(stored.claim())) {
            throw failure(TestDataFailureCode.IDEMPOTENCY_CONFLICT,
                    "J6_CLEANUP_AUTHORIZATION_REPLAY_CONFLICT");
        }
        return stored.claim();
    }

    private Mono<Instant> databaseNow() {
        return databaseClient.sql("SELECT clock_timestamp() AS current_time")
                .map((row, metadata) -> Objects.requireNonNull(
                        row.get("current_time", Instant.class)))
                .one();
    }

    private Mono<Void> lock(String coordinate) {
        return databaseClient.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(:coordinate, 395)) AS locked
                """)
                .bind("coordinate", coordinate)
                .fetch().all().then();
    }

    private String operationReceipt(
            OperationKind kind,
            String requestHash,
            UUID datasetId,
            String evidenceHash,
            Instant completedAt
    ) {
        return hashing.hashCanonical(Map.of(
                "schemaVersion", "j6-local-operation-receipt-v1",
                "kind", kind.name(),
                "requestHash", requestHash,
                "datasetId", datasetId,
                "evidenceHash", evidenceHash,
                "completedAt", completedAt));
    }

    private String claimReceipt(Object claim) {
        if (claim instanceof MaterializationClaim value) return value.receiptDigest();
        if (claim instanceof ValidationClaim value) return value.receiptDigest();
        if (claim instanceof StorageClaim value) return value.receiptDigest();
        if (claim instanceof BindingClaim value) return value.receiptDigest();
        if (claim instanceof IssuanceClaim value) return value.receiptDigest();
        if (claim instanceof CleanupClaim value) return value.receiptDigest();
        throw new IllegalArgumentException("J6_OPERATION_CLAIM_TYPE_INVALID");
    }

    private Instant claimTime(Object claim) {
        if (claim instanceof MaterializationClaim value) return value.producedAt();
        if (claim instanceof ValidationClaim value) return value.validatedAt();
        if (claim instanceof StorageClaim value) return value.storedAt();
        if (claim instanceof BindingClaim value) return value.boundAt();
        if (claim instanceof IssuanceClaim value) return value.issuedAt();
        if (claim instanceof CleanupClaim value) return value.cleanedAt();
        throw new IllegalArgumentException("J6_OPERATION_CLAIM_TYPE_INVALID");
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        node.fieldNames().forEachRemaining(result::add);
        return Set.copyOf(result);
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(Objects.requireNonNull(value, "value"));
        } catch (Exception error) {
            throw failure(TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED,
                    "J6_JSON_ENCODING_FAILED", error);
        }
    }

    private JsonNode readTree(String json, String code) {
        try {
            return mapper.readTree(Objects.requireNonNull(json, "json"));
        } catch (Exception error) {
            throw failure(TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED, code, error);
        }
    }

    private <T> T decode(String json, Class<T> type, String code) {
        try {
            return mapper.readValue(Objects.requireNonNull(json, "json"), type);
        } catch (Exception error) {
            throw failure(TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED, code, error);
        }
    }

    private UUID stableUuid(Object... coordinates) {
        String canonical = "j6-stable-id-v1\n" + Arrays.stream(coordinates)
                .map(value -> Objects.toString(value, "<null>"))
                .reduce("", (left, right) -> left + right + '\u0000');
        return UUID.nameUUIDFromBytes(canonical.getBytes(StandardCharsets.UTF_8));
    }

    private Instant minimum(Instant first, Instant second) {
        return first.isBefore(second) ? first : second;
    }

    private boolean parseDate(String value) {
        try {
            LocalDate.parse(value);
            return true;
        } catch (RuntimeException error) {
            return false;
        }
    }

    private boolean parseInstant(String value) {
        try {
            Instant.parse(value);
            return true;
        } catch (RuntimeException error) {
            return false;
        }
    }

    private boolean parseUuid(String value) {
        try {
            UUID.fromString(value);
            return true;
        } catch (RuntimeException error) {
            return false;
        }
    }

    private long number(Object value) {
        if (value instanceof Number number) return number.longValue();
        throw failure(TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED,
                "J6_DATABASE_NUMBER_MISSING");
    }

    private String sanitizeError(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String value = current instanceof TestDataJourneyException journey
                ? journey.code().name() : current.getClass().getSimpleName();
        return value.replaceAll("[^A-Za-z0-9_.:-]", "_").substring(
                0, Math.min(value.length(), 160));
    }

    private Throwable mapDatabaseFailure(Throwable error) {
        if (error instanceof TestDataJourneyException) return error;
        R2dbcException databaseError = databaseCause(error);
        if (databaseError == null) return error;
        TestDataFailureCode code = switch (Objects.toString(databaseError.getSqlState(), "")) {
            case "23505" -> TestDataFailureCode.IDEMPOTENCY_CONFLICT;
            case "42501" -> TestDataFailureCode.APPROVAL_SCOPE_MISMATCH;
            case "23514", "22023" -> TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED;
            default -> TestDataFailureCode.STORAGE_UNAVAILABLE;
        };
        return failure(code, "J6_POSTGRES_LOCAL_GATEWAY_REJECTED", databaseError);
    }

    private R2dbcException databaseCause(Throwable error) {
        Throwable current = error;
        while (current != null && current.getCause() != current) {
            if (current instanceof R2dbcException databaseError) return databaseError;
            current = current.getCause();
        }
        return current instanceof R2dbcException databaseError ? databaseError : null;
    }

    private TestDataJourneyException failure(TestDataFailureCode code, String message) {
        return new TestDataJourneyException(code, message);
    }

    private TestDataJourneyException failure(
            TestDataFailureCode code,
            String message,
            Throwable cause
    ) {
        return new TestDataJourneyException(code, message, cause);
    }

    private static String required(String value, String field, int limit) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > limit) {
            throw new IllegalArgumentException("J6_DATABASE_TEXT_INVALID:" + field);
        }
        return result;
    }

    private enum OperationKind {
        MATERIALIZATION,
        VALIDATION,
        STORAGE,
        BINDING,
        ISSUANCE,
        CLEANUP
    }

    private record StableTime(
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId,
            Instant requestedAt
    ) {
    }

    private record RuntimeSpecification(
            Scope scope,
            DataSchemaContext schema,
            PrivacyPolicyClaim policy,
            com.svedentsov.qa.orchestration.runtime.workspace
                    .WorkspaceJourneyTestDataContexts.AllowedEnvironmentContext environment
    ) {
    }

    private record StoredSpecification(
            UUID workspaceId,
            UUID taskBoardId,
            UUID taskId,
            String tenantId,
            UUID projectId,
            UUID sessionId,
            String schemaHash,
            String constraintsHash,
            String sourceSnapshotHash,
            String policyHash,
            String policyActionHash,
            String policyClaimHash,
            String policyReceiptDigest,
            String schemaArtifactHash,
            String policyArtifactHash,
            String environmentArtifactHash,
            String authorityHash,
            String schemaJson,
            String policyJson,
            String environmentJson,
            Instant requestedAt
    ) {
        boolean matches(
                VerifiedSpecification value,
                String expectedSchemaJson,
                String expectedPolicyJson,
                String expectedEnvironmentJson
        ) {
            return value.scope().workspaceId().equals(workspaceId)
                    && value.scope().taskBoardId().equals(taskBoardId)
                    && value.scope().taskId().equals(taskId)
                    && value.scope().tenantId().equals(tenantId)
                    && value.scope().projectId().equals(projectId)
                    && value.scope().sessionId().equals(sessionId)
                    && value.dataSchema().schemaHash().equals(schemaHash)
                    && value.dataSchema().constraintsHash().equals(constraintsHash)
                    && value.dataSchema().sourceSnapshotHash().equals(sourceSnapshotHash)
                    && value.privacyPolicy().policy().policyHash().equals(policyHash)
                    && value.policyActionHash().equals(policyActionHash)
                    && value.policyClaimHash().equals(policyClaimHash)
                    && value.privacyPolicy().policy().receiptDigest().equals(policyReceiptDigest)
                    && value.schemaArtifactHash().equals(schemaArtifactHash)
                    && value.policyArtifactHash().equals(policyArtifactHash)
                    && value.environmentArtifactHash().equals(environmentArtifactHash)
                    && value.authorityHash().equals(authorityHash)
                    && expectedSchemaJson.equals(schemaJson)
                    && expectedPolicyJson.equals(policyJson)
                    && expectedEnvironmentJson.equals(environmentJson)
                    && value.requestedAt().equals(requestedAt);
        }
    }

    private record DatasetPayload(
            UUID datasetId,
            String manifestHash,
            String contentHash,
            long rowCount,
            JsonNode payload
    ) {
    }

    private record StoredDataset(
            UUID datasetId,
            UUID planId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId,
            String schemaHash,
            String constraintsHash,
            String sourceSnapshotHash,
            String contentHash,
            String manifestHash,
            long rowCount,
            String quarantineHandleHash,
            String storageHandleHash,
            String storageClass,
            String state,
            String retentionJobId,
            Instant retentionExpiresAt
    ) {
    }

    private record StoredOperation(
            String kind,
            UUID datasetId,
            UUID planId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId,
            String requestHash,
            String claimHash,
            String receiptDigest,
            String claimJson,
            Instant completedAt
    ) {
    }

    private record StoredVerification(
            String kind,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId,
            String requestHash,
            String sourceReceiptDigest,
            String json,
            String verificationHash,
            Instant verifiedAt,
            Instant expiresAt
    ) {
    }

    private record VerificationSource(
            String evidenceHash,
            Instant verifiedAt,
            Instant expiresAt
    ) {
    }

    private record ApprovalSource(
            String evidenceHash,
            Instant verifiedAt,
            Instant expiresAt
    ) {
    }

    private record PurgeResult(
            long deletedCount,
            long residualCount,
            Instant cleanedAt,
            String state
    ) {
    }

    private record StoredCleanupAuthorization(
            ApprovalClaim claim,
            UUID datasetId,
            UUID planId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId,
            Instant usedAt
    ) {
    }
}
