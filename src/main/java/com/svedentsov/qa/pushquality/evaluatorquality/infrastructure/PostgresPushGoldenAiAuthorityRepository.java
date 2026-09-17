package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenAiAuthorityPort;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import io.r2dbc.spi.Row;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;

@Repository
public class PostgresPushGoldenAiAuthorityRepository
    implements PushGoldenAiAuthorityPort {

    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final PushR2dbcJsonCodec json;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenAiAuthorityRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.json = new PushR2dbcJsonCodec(this.mapper);
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<ConfiguredAuthority> configure(ConfigureAuthority command) {
        Objects.requireNonNull(command, "command");
        if (command.instructions().size()!=command.principals().size()
            || command.principals().stream().anyMatch(principal -> {
                String text=command.instructions().get(principal.principalGrantId());
                return text==null || text.isBlank() || !principal.instructionHash().equals(
                    com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService.sha256Text(text));
            })) {
            return Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_AI_INSTRUCTION_MANIFEST_INVALID"));
        }
        return transactions.transactional(Mono.defer(() ->
            lockCommand(command)
                .then(findReceipt(command))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(existing -> existing.isPresent()
                    ? replay(command, existing.get())
                    : configureOnce(command))
        )).onErrorMap(
            DataIntegrityViolationException.class,
            ignored -> new PushQualityFailure(
                CONFLICT, "GOLDEN_AI_AUTHORITY_CONSTRAINT_CONFLICT"
            )
        );
    }

    private Mono<ConfiguredAuthority> configureOnce(
        ConfigureAuthority command
    ) {
        return lockDataset(command)
            .filter(dataset -> "DRAFT".equals(dataset.status())
                && "HUMAN_INDEPENDENT".equals(dataset.authorityModel())
                && dataset.aggregateRevision()
                    == command.expectedDatasetRevision()
                && dataset.participantCount() == 0)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_AI_AUTHORITY_DATASET_NOT_CONFIGURABLE"
            )))
            .flatMap(dataset -> Flux.fromIterable(command.principals())
                .concatMap(principal -> ensurePrincipal(
                    command, principal
                ).then(ensureGrant(command, principal)))
                .reduce(0L, Long::sum)
                .filter(count -> count == command.principals().size())
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    CONFLICT, "GOLDEN_AI_PRINCIPAL_PROVISIONING_CONFLICT"
                )))
                .then(databaseAuthorityHash(command))
                .flatMap(authorityHash -> updateDataset(
                    command, dataset.evaluatorCode(), authorityHash
                ))
                .flatMap(result -> insertEvent(command, result)
                    .then(insertReceipt(command, result))
                    .thenReturn(result))
            );
    }

    private record LockedDataset(
        String evaluatorCode,
        String status,
        String authorityModel,
        long aggregateRevision,
        int participantCount
    ) {
    }

    private Mono<LockedDataset> lockDataset(ConfigureAuthority command) {
        return database.sql("""
                SELECT dataset.evaluator_code, dataset.status,
                       dataset.authority_model, dataset.aggregate_revision,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_dataset_participants value
                         WHERE value.golden_dataset_id = dataset.id
                           AND value.project_id = dataset.project_id
                           AND value.revoked_at IS NULL) AS participant_count
                  FROM push_quality_golden_datasets dataset
                 WHERE dataset.id = :goldenDatasetId
                   AND dataset.project_id = :projectId
                 FOR UPDATE
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .map((row, ignored) -> new LockedDataset(
                required(row, "evaluator_code", String.class),
                required(row, "status", String.class),
                required(row, "authority_model", String.class),
                required(row, "aggregate_revision", Long.class),
                number(row, "participant_count")
            )).one();
    }

    private Mono<Void> ensurePrincipal(
        ConfigureAuthority command,
        Principal principal
    ) {
        String username = username(command.projectId(),
            principal.workflowRole());
        return database.sql("""
                INSERT INTO iam_users (
                    id, account_type, identity_source, username,
                    normalized_username, display_name, status,
                    interactive_login_allowed, must_change_password,
                    created_at, updated_at, created_by, updated_by
                ) VALUES (
                    :id, 'SERVICE', 'SERVICE', :username, :username,
                    :displayName, 'ACTIVE', FALSE, FALSE,
                    :occurredAt, :occurredAt, :actorUserId, :actorUserId
                )
                ON CONFLICT (id) DO NOTHING
                """)
            .bind("id", principal.principalUserId())
            .bind("username", username)
            .bind("displayName", displayName(principal.workflowRole()))
            .bind("occurredAt", at(command.occurredAt()))
            .bind("actorUserId", command.actorUserId())
            .fetch().rowsUpdated()
            .then(database.sql("""
                SELECT count(*)::INTEGER AS matching
                  FROM iam_users
                 WHERE id = :id
                   AND username = :username
                   AND normalized_username = :username
                   AND account_type = 'SERVICE'
                   AND identity_source = 'SERVICE'
                   AND status = 'ACTIVE'
                   AND NOT interactive_login_allowed
                   AND password_hash IS NULL
                """)
                .bind("id", principal.principalUserId())
                .bind("username", username)
                .map((row, ignored) -> number(row, "matching"))
                .one())
            .filter(matching -> matching == 1)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_AI_SERVICE_PRINCIPAL_CONFLICT"
            )))
            .then();
    }

    private Mono<Long> ensureGrant(
        ConfigureAuthority command,
        Principal principal
    ) {
        return database.sql("""
                INSERT INTO push_quality_golden_ai_principal_grants (
                    id, project_id, principal_user_id, workflow_role,
                    provider, model, agent_profile_hash, instruction_hash,
                    granted_by_user_id, grant_reason, granted_at
                )
                SELECT :id, :projectId, :principalUserId, :workflowRole,
                       :provider, :model, :agentProfileHash,
                       :instructionHash, :actorUserId, :grantReason,
                       :occurredAt
                 WHERE NOT EXISTS (
                       SELECT 1
                         FROM push_quality_golden_ai_principal_grants value
                        WHERE value.id = :id
                 )
                """)
            .bind("id", principal.principalGrantId())
            .bind("projectId", command.projectId())
            .bind("principalUserId", principal.principalUserId())
            .bind("workflowRole", principal.workflowRole())
            .bind("provider", principal.provider())
            .bind("model", principal.model())
            .bind("agentProfileHash", principal.agentProfileHash())
            .bind("instructionHash", principal.instructionHash())
            .bind("actorUserId", command.actorUserId())
            .bind("grantReason", command.grantReason())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated()
            .then(database.sql("""
                SELECT count(*)::INTEGER AS matching
                  FROM push_quality_golden_ai_principal_grants value
                 WHERE value.id = :id
                   AND value.project_id = :projectId
                   AND value.principal_user_id = :principalUserId
                   AND value.workflow_role = :workflowRole
                   AND value.provider = :provider
                   AND value.model = :model
                   AND value.agent_profile_hash = :agentProfileHash
                   AND value.instruction_hash = :instructionHash
                   AND value.revoked_at IS NULL
                """)
                .bind("id", principal.principalGrantId())
                .bind("projectId", command.projectId())
                .bind("principalUserId", principal.principalUserId())
                .bind("workflowRole", principal.workflowRole())
                .bind("provider", principal.provider())
                .bind("model", principal.model())
                .bind("agentProfileHash", principal.agentProfileHash())
                .bind("instructionHash", principal.instructionHash())
                .map((row, ignored) -> number(row, "matching"))
                .one())
            .filter(matching -> matching == 1)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_AI_PRINCIPAL_GRANT_CONFLICT"
            )))
            .flatMap(ignored -> storeInstruction(command,principal).thenReturn(1L));
    }

    private Mono<Void> storeInstruction(ConfigureAuthority command, Principal principal) {
        return database.sql("""
                INSERT INTO push_quality_golden_ai_role_instructions(principal_grant_id,project_id,instruction_hash,instruction_text)
                VALUES (:grant,:project,:hash,:text) ON CONFLICT (principal_grant_id) DO NOTHING
                """).bind("grant",principal.principalGrantId()).bind("project",command.projectId())
            .bind("hash",principal.instructionHash()).bind("text",command.instructions().get(principal.principalGrantId()))
            .fetch().rowsUpdated().then(requireInstruction(command,principal));
    }

    @Override
    public Mono<String> instruction(UUID projectId, UUID principalGrantId) {
        return database.sql("""
                SELECT i.instruction_text FROM push_quality_golden_ai_role_instructions i
                JOIN push_quality_golden_ai_principal_grants g ON g.id=i.principal_grant_id AND g.project_id=i.project_id
                    AND g.instruction_hash=i.instruction_hash
                WHERE i.project_id=:project AND i.principal_grant_id=:grant
                """).bind("project",projectId).bind("grant",principalGrantId)
            .map((row,ignored)->required(row,"instruction_text",String.class)).one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_AI_INSTRUCTION_SNAPSHOT_MISSING")));
    }

    private Mono<Void> requireInstruction(ConfigureAuthority command, Principal principal) {
        return instruction(command.projectId(),principal.principalGrantId())
            .filter(text -> text.equals(command.instructions().get(principal.principalGrantId())))
            .switchIfEmpty(Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_AI_INSTRUCTION_SNAPSHOT_MISMATCH"))).then();
    }

    private Mono<ConfiguredAuthority> updateDataset(
        ConfigureAuthority command,
        String evaluatorCode,
        String authorityManifestHash
    ) {
        return database.sql("""
                UPDATE push_quality_golden_datasets
                   SET authority_model = 'AI_OPERATED',
                       aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId,
                       updated_at = :occurredAt
                 WHERE id = :goldenDatasetId
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND status = 'DRAFT'
                   AND authority_model = 'HUMAN_INDEPENDENT'
                   AND authority_manifest IS NULL
                   AND aggregate_revision = :expectedRevision
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_quality_golden_dataset_participants value
                        WHERE value.golden_dataset_id = :goldenDatasetId
                          AND value.project_id = :projectId
                          AND value.revoked_at IS NULL
                   )
             RETURNING project_id, id, evaluator_code, authority_model,
                       aggregate_revision, updated_at
                """)
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", evaluatorCode)
            .bind("expectedRevision", command.expectedDatasetRevision())
            .map((row, ignored) -> new ConfiguredAuthority(
                required(row, "project_id", UUID.class),
                required(row, "id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "authority_model", String.class),
                authorityManifestHash, command.principals(),
                required(row, "aggregate_revision", Long.class),
                instant(row, "updated_at"), false
            )).one();
    }

    private Mono<String> databaseAuthorityHash(
        ConfigureAuthority command
    ) {
        return database.sql("""
                SELECT encode(digest(convert_to(
                           CAST(:manifest AS JSONB)::TEXT, 'UTF8'
                       ), 'sha256'), 'hex') AS authority_manifest_hash
                """)
            .bind("manifest", json.write(
                command.authorityManifest(), "authorityManifest"
            ))
            .map((row, ignored) -> required(
                row, "authority_manifest_hash", String.class
            )).one();
    }

    private Mono<Void> insertEvent(
        ConfigureAuthority command,
        ConfiguredAuthority result
    ) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-dataset-event-v1");
        snapshot.put("eventType", "GOLDEN_AI_AUTHORITY_CONFIGURED");
        snapshot.put("goldenDatasetId", result.goldenDatasetId());
        snapshot.put("evaluatorCode", result.evaluatorCode());
        snapshot.put("authorityModel", result.authorityModel());
        snapshot.put("authorityManifestHash",
            result.authorityManifestHash());
        snapshot.put("principalCount", result.principals().size());
        snapshot.put("requestFingerprint", command.requestFingerprint());
        snapshot.put("idempotencyKeyHash", command.idempotencyKeyHash());
        return database.sql("""
                INSERT INTO push_quality_golden_dataset_events (
                    id, golden_dataset_id, project_id, evaluator_code,
                    aggregate_revision, event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id, correlation_id,
                    occurred_at
                ) VALUES (
                    :id, :goldenDatasetId, :projectId, :evaluatorCode,
                    :aggregateRevision, 'GOLDEN_AI_AUTHORITY_CONFIGURED',
                    'DRAFT', 'DRAFT', CAST(:snapshot AS JSONB),
                    encode(digest(convert_to(
                        CAST(:snapshot AS JSONB)::TEXT, 'UTF8'
                    ), 'sha256'), 'hex'),
                    :actorId, :correlationId, :occurredAt
                )
                """)
            .bind("id", command.eventId())
            .bind("goldenDatasetId", result.goldenDatasetId())
            .bind("projectId", result.projectId())
            .bind("evaluatorCode", result.evaluatorCode())
            .bind("aggregateRevision", result.aggregateRevision())
            .bind("snapshot", json.write(snapshot, "aiAuthorityEvent"))
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated()
            .filter(updated -> updated == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "AI Golden authority event was not recorded"
            )))
            .then();
    }

    private Mono<Void> insertReceipt(
        ConfigureAuthority command,
        ConfiguredAuthority result
    ) {
        Map<String, Object> response = response(result);
        return database.sql("""
                INSERT INTO push_evaluator_quality_command_receipts (
                    id, project_id, actor_id, command_type,
                    idempotency_key_hash, request_hash, resource_id,
                    response_json, correlation_id, created_at
                ) VALUES (
                    :id, :projectId, :actorId,
                    'GOLDEN_AI_AUTHORITY_CONFIGURE',
                    :idempotencyKeyHash, :requestHash, :resourceId,
                    CAST(:responseJson AS JSONB), :correlationId, :createdAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("requestHash", command.requestFingerprint())
            .bind("resourceId", command.goldenDatasetId())
            .bind("responseJson", json.write(response, "aiAuthorityReceipt"))
            .bind("correlationId", command.correlationId())
            .bind("createdAt", at(command.occurredAt()))
            .fetch().rowsUpdated().then();
    }

    private record Receipt(
        UUID resourceId,
        String requestHash,
        JsonNode response
    ) {
    }

    private Mono<Receipt> findReceipt(ConfigureAuthority command) {
        return database.sql("""
                SELECT resource_id, request_hash, response_json
                  FROM push_evaluator_quality_command_receipts
                 WHERE project_id = :projectId
                   AND actor_id = :actorId
                   AND command_type = 'GOLDEN_AI_AUTHORITY_CONFIGURE'
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new Receipt(
                required(row, "resource_id", UUID.class),
                required(row, "request_hash", String.class),
                json.read(row.get("response_json"), "response_json")
            )).one();
    }

    private Mono<ConfiguredAuthority> replay(
        ConfigureAuthority command,
        Receipt receipt
    ) {
        if (!receipt.resourceId().equals(command.goldenDatasetId())
            || !receipt.requestHash().equals(command.requestFingerprint())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_AI_AUTHORITY_IDEMPOTENCY_KEY_REUSED"
            ));
        }
        JsonNode value = receipt.response();
        List<Principal> principals = mapper.convertValue(
            value.path("principals"),
            mapper.getTypeFactory().constructCollectionType(
                List.class, Principal.class
            )
        );
        return Flux.fromIterable(command.principals()).concatMap(principal -> requireInstruction(command,principal))
            .then().thenReturn(new ConfiguredAuthority(
            UUID.fromString(value.path("projectId").asText()),
            UUID.fromString(value.path("goldenDatasetId").asText()),
            value.path("evaluatorCode").asText(),
            value.path("authorityModel").asText(),
            value.path("authorityManifestHash").asText(), principals,
            value.path("aggregateRevision").asLong(),
            Instant.parse(value.path("configuredAt").asText()), true
        ));
    }

    private static Map<String, Object> response(ConfiguredAuthority result) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("projectId", result.projectId());
        response.put("goldenDatasetId", result.goldenDatasetId());
        response.put("evaluatorCode", result.evaluatorCode());
        response.put("authorityModel", result.authorityModel());
        response.put("authorityManifestHash", result.authorityManifestHash());
        response.put("principals", result.principals());
        response.put("aggregateRevision", result.aggregateRevision());
        response.put("configuredAt", result.configuredAt().toString());
        return response;
    }

    private Mono<Void> lockCommand(ConfigureAuthority command) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-golden-ai-authority:'
                    || :goldenDatasetId::TEXT || ':' || :actorId || ':'
                    || :idempotencyKeyHash,
                    771
                ))
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .fetch().rowsUpdated().then();
    }

    private static String username(UUID projectId, String role) {
        return ("golden-ai-" + projectId + "-"
            + role.toLowerCase(java.util.Locale.ROOT))
            .replace('_', '-');
    }

    private static String displayName(String role) {
        return "Golden AI " + role.replace('_', ' ');
    }

    private static int number(Row row, String column) {
        Number value = row.get(column, Number.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value.intValue();
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value.toInstant();
    }

    private static OffsetDateTime at(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static <T> T required(
        Row row,
        String column,
        Class<T> type
    ) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }
}
