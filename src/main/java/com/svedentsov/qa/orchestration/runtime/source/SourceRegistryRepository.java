package com.svedentsov.qa.orchestration.runtime.source;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
class SourceRegistryRepository {

    static final String ACTIVE_SESSION_SOURCES_SQL = """
            SELECT DISTINCT
                source.source_id,
                source.owner_id,
                source.tenant_id,
                source.project_id,
                source.space_id,
                source.access_scope,
                source.display_name,
                source.normalized_name,
                source.aliases::text AS aliases_json,
                agent_source_effective_reader_ids(source.source_id)::text AS reader_ids_json,
                source.current_version_id,
                source.created_at,
                source.updated_at,
                source.deleted_at
            FROM agent_sources source
            JOIN agent_session_artifact_bindings binding ON binding.source_id = source.source_id
            JOIN agent_chat_branches active_branch
              ON active_branch.session_id = binding.session_id
             AND active_branch.branch_id = binding.branch_id
             AND active_branch.active = TRUE
            WHERE binding.session_id = :sessionId
              AND binding.active = TRUE
            """;

    static final String ACTIVE_SESSION_VERSIONS_SQL = """
            SELECT DISTINCT
                version.version_id,
                version.source_id,
                version.version_number,
                version.content_hash,
                version.content_hash_algorithm,
                version.storage_uri,
                version.mime_type,
                version.content_size_bytes,
                version.status,
                version.failure_code,
                version.failure_message,
                version.created_at,
                version.updated_at,
                version.ready_at,
                version.deleted_at
            FROM agent_source_versions version
            JOIN agent_session_artifact_bindings binding
              ON binding.source_id = version.source_id
             AND binding.version_id = version.version_id
            JOIN agent_chat_branches active_branch
              ON active_branch.session_id = binding.session_id
             AND active_branch.branch_id = binding.branch_id
             AND active_branch.active = TRUE
            WHERE binding.session_id = :sessionId
              AND binding.active = TRUE
            """;

    static final String ACTIVE_SESSION_BINDINGS_SQL = """
            SELECT
                binding.binding_id,
                binding.session_id,
                binding.branch_id,
                binding.turn_id,
                binding.source_id,
                binding.version_id,
                binding.owner_id,
                binding.tenant_id,
                binding.project_id,
                binding.space_id,
                binding.access_scope,
                binding.binding_type,
                binding.alias_at_bind_time,
                binding.bound_by,
                binding.bound_by_actor_id,
                binding.active,
                binding.created_at,
                binding.last_used_at,
                binding.deactivated_at
            FROM agent_session_artifact_bindings binding
            JOIN agent_chat_branches active_branch
              ON active_branch.session_id = binding.session_id
             AND active_branch.branch_id = binding.branch_id
             AND active_branch.active = TRUE
            WHERE binding.session_id = :sessionId
              AND binding.active = TRUE
            ORDER BY binding.last_used_at DESC NULLS LAST,
                     binding.created_at DESC,
                     binding.binding_id ASC
            """;

    static final String ACCEPTED_TURN_SOURCES_SQL = """
            SELECT DISTINCT
                source.source_id,
                source.owner_id,
                source.tenant_id,
                source.project_id,
                source.space_id,
                source.access_scope,
                source.display_name,
                source.normalized_name,
                source.aliases::text AS aliases_json,
                agent_source_effective_reader_ids(source.source_id)::text AS reader_ids_json,
                source.current_version_id,
                source.created_at,
                source.updated_at,
                source.deleted_at
            FROM agent_sources source
            JOIN agent_session_artifact_bindings binding ON binding.source_id = source.source_id
            JOIN agent_chat_branches registered_branch
              ON registered_branch.session_id = binding.session_id
             AND registered_branch.branch_id = binding.branch_id
            WHERE binding.session_id = :sessionId
              AND binding.branch_id = :branchId
              AND binding.turn_id = :turnId
            """;

    static final String ACCEPTED_TURN_VERSIONS_SQL = """
            SELECT DISTINCT
                version.version_id,
                version.source_id,
                version.version_number,
                version.content_hash,
                version.content_hash_algorithm,
                version.storage_uri,
                version.mime_type,
                version.content_size_bytes,
                version.status,
                version.failure_code,
                version.failure_message,
                version.created_at,
                version.updated_at,
                version.ready_at,
                version.deleted_at
            FROM agent_source_versions version
            JOIN agent_session_artifact_bindings binding
              ON binding.source_id = version.source_id
             AND binding.version_id = version.version_id
            JOIN agent_chat_branches registered_branch
              ON registered_branch.session_id = binding.session_id
             AND registered_branch.branch_id = binding.branch_id
            WHERE binding.session_id = :sessionId
              AND binding.branch_id = :branchId
              AND binding.turn_id = :turnId
            """;

    static final String ACCEPTED_TURN_BINDINGS_SQL = """
            SELECT
                binding.binding_id,
                binding.session_id,
                binding.branch_id,
                binding.turn_id,
                binding.source_id,
                binding.version_id,
                binding.owner_id,
                binding.tenant_id,
                binding.project_id,
                binding.space_id,
                binding.access_scope,
                binding.binding_type,
                binding.alias_at_bind_time,
                binding.bound_by,
                binding.bound_by_actor_id,
                binding.active,
                binding.created_at,
                binding.last_used_at,
                binding.deactivated_at
            FROM agent_session_artifact_bindings binding
            JOIN agent_chat_branches registered_branch
              ON registered_branch.session_id = binding.session_id
             AND registered_branch.branch_id = binding.branch_id
            WHERE binding.session_id = :sessionId
              AND binding.branch_id = :branchId
              AND binding.turn_id = :turnId
            ORDER BY binding.last_used_at DESC NULLS LAST,
                     binding.created_at DESC,
                     binding.binding_id ASC
            """;

    static final String FIND_SOURCE_SQL = """
            SELECT
                source.source_id,
                source.owner_id,
                source.tenant_id,
                source.project_id,
                source.space_id,
                source.access_scope,
                source.display_name,
                source.normalized_name,
                source.aliases::text AS aliases_json,
                agent_source_effective_reader_ids(source.source_id)::text AS reader_ids_json,
                source.current_version_id,
                source.created_at,
                source.updated_at,
                source.deleted_at
            FROM agent_sources source
            WHERE source.source_id = :sourceId
            """;

    static final String LOCK_SOURCE_SQL = FIND_SOURCE_SQL + " FOR SHARE OF source";

    static final String FIND_VERSION_SQL = """
            SELECT
                version.version_id,
                version.source_id,
                version.version_number,
                version.content_hash,
                version.content_hash_algorithm,
                version.storage_uri,
                version.mime_type,
                version.content_size_bytes,
                version.status,
                version.failure_code,
                version.failure_message,
                version.created_at,
                version.updated_at,
                version.ready_at,
                version.deleted_at
            FROM agent_source_versions version
            WHERE version.version_id = :versionId
            """;

    static final String LOCK_VERSION_SQL = FIND_VERSION_SQL
            + " AND version.source_id = :sourceId FOR SHARE OF version";

    static final String UPSERT_BINDING_SQL = """
            INSERT INTO agent_session_artifact_bindings (
                binding_id,
                session_id,
                branch_id,
                turn_id,
                source_id,
                version_id,
                owner_id,
                tenant_id,
                project_id,
                space_id,
                access_scope,
                binding_type,
                alias_at_bind_time,
                bound_by,
                bound_by_actor_id,
                active,
                created_at,
                last_used_at,
                deactivated_at
            ) VALUES (
                :bindingId,
                :sessionId,
                :branchId,
                :turnId,
                :sourceId,
                :versionId,
                :ownerId,
                :tenantId,
                :projectId,
                :spaceId,
                :accessScope,
                :bindingType,
                :aliasAtBindTime,
                :boundBy,
                :boundByActorId,
                TRUE,
                :createdAt,
                :createdAt,
                NULL
            )
            ON CONFLICT ON CONSTRAINT uq_agent_session_artifact_binding_dedup
            DO UPDATE SET
                active = TRUE,
                last_used_at = GREATEST(
                    COALESCE(agent_session_artifact_bindings.last_used_at,
                             agent_session_artifact_bindings.created_at),
                    EXCLUDED.last_used_at
                ),
                deactivated_at = NULL
            RETURNING
                binding_id,
                session_id,
                branch_id,
                turn_id,
                source_id,
                version_id,
                owner_id,
                tenant_id,
                project_id,
                space_id,
                access_scope,
                binding_type,
                alias_at_bind_time,
                bound_by,
                bound_by_actor_id,
                active,
                created_at,
                last_used_at,
                deactivated_at
            """;

    static final String USER_MESSAGE_BELONGS_TO_SESSION_SQL = """
            SELECT message.id
            FROM chat_messages message
            WHERE message.session_id = :sessionId
              AND message.id = :messageId
              AND message.role = 'USER'
            FOR KEY SHARE OF message
            """;

    static final String ENSURE_DEFAULT_BRANCH_SQL = """
            INSERT INTO agent_chat_branches(
                branch_id, session_id, branch_kind, active, created_by, created_at, updated_at
            )
            SELECT :branchId,
                   :sessionId,
                   'DEFAULT',
                   NOT EXISTS (
                       SELECT 1
                         FROM agent_chat_branches active_branch
                        WHERE active_branch.session_id = :sessionId
                          AND active_branch.active = TRUE
                   ),
                   :createdBy,
                   now(),
                   now()
            WHERE NOT EXISTS (
                SELECT 1
                  FROM agent_chat_branches existing
                 WHERE existing.session_id = :sessionId
                   AND existing.branch_kind = 'DEFAULT'
            )
            ON CONFLICT (branch_id) DO NOTHING
            """;

    static final String REGISTERED_ACTIVE_BRANCH_SQL = """
            SELECT branch.branch_id
            FROM agent_chat_branches branch
            WHERE branch.session_id = :sessionId
              AND branch.branch_id = :branchId
              AND branch.active = TRUE
            FOR UPDATE OF branch
            """;

    static final String REGISTERED_ACTIVE_BRANCH_READ_ONLY_SQL = """
            SELECT branch.branch_id
            FROM agent_chat_branches branch
            WHERE branch.session_id = :sessionId
              AND branch.branch_id = :branchId
              AND branch.active = TRUE
            """;

    static final String REGISTERED_BRANCH_READ_ONLY_SQL = """
            SELECT branch.branch_id
            FROM agent_chat_branches branch
            WHERE branch.session_id = :sessionId
              AND branch.branch_id = :branchId
            """;

    static final String FIND_LEGACY_ORIGIN_SQL = """
            SELECT origin.origin_type,
                   origin.origin_id,
                   origin.source_id,
                   origin.last_version_id,
                   origin.state
            FROM agent_source_legacy_origins origin
            WHERE origin.origin_type = :originType
              AND origin.origin_id = :originId
            FOR SHARE OF origin
            """;

    static final String FIND_SOURCE_ORIGINS_SQL = """
            SELECT origin.origin_type,
                   origin.origin_id,
                   origin.source_id,
                   :versionId AS last_version_id,
                   origin.state
            FROM agent_source_legacy_origins origin
            WHERE origin.source_id = :sourceId
              AND origin.state IN ('MIGRATED', 'RECONCILED')
              AND (
                    EXISTS (
                        SELECT 1
                        FROM agent_source_legacy_version_lineage lineage
                        WHERE lineage.origin_type = origin.canonical_origin_type
                          AND lineage.origin_id = origin.canonical_origin_id
                          AND lineage.source_id = origin.source_id
                          AND lineage.version_id = :versionId
                    )
                    OR EXISTS (
                        SELECT 1
                        FROM agent_source_file_upload_receipts receipt
                        WHERE receipt.source_id = origin.source_id
                          AND receipt.version_id = :versionId
                          AND (
                                (origin.origin_type = 'FILE_METADATA' AND receipt.file_id = origin.origin_id)
                                OR (origin.origin_type = 'KNOWLEDGE_PAGE' AND receipt.knowledge_page_id = origin.origin_id)
                          )
                    )
              )
            ORDER BY origin.origin_type, origin.origin_id
            """;

    static final String FIND_BINDING_ORIGINS_SQL = """
            SELECT origin.origin_type,
                   origin.origin_id,
                   origin.source_id,
                   binding.version_id AS last_version_id,
                   origin.state
            FROM agent_session_artifact_binding_origins binding_origin
            JOIN agent_session_artifact_bindings binding
              ON binding.binding_id = binding_origin.binding_id
            JOIN agent_source_legacy_origins origin
              ON origin.origin_type = binding_origin.origin_type
             AND origin.origin_id = binding_origin.origin_id
            WHERE binding_origin.binding_id = :bindingId
            ORDER BY origin.origin_type, origin.origin_id
            """;

    static final String INSERT_BINDING_ORIGIN_SQL = """
            INSERT INTO agent_session_artifact_binding_origins(
                binding_id, origin_type, origin_id, created_at
            ) VALUES (
                :bindingId, :originType, :originId, now()
            )
            ON CONFLICT (binding_id, origin_type, origin_id) DO NOTHING
            """;

    static final String LOCK_ACTIVE_BRANCH_BINDINGS_SQL = """
            SELECT
                binding.binding_id,
                binding.session_id,
                binding.branch_id,
                binding.turn_id,
                binding.source_id,
                binding.version_id,
                binding.owner_id,
                binding.tenant_id,
                binding.project_id,
                binding.space_id,
                binding.access_scope,
                binding.binding_type,
                binding.alias_at_bind_time,
                binding.bound_by,
                binding.bound_by_actor_id,
                binding.active,
                binding.created_at,
                binding.last_used_at,
                binding.deactivated_at
            FROM agent_session_artifact_bindings binding
            WHERE binding.session_id = :sessionId
              AND binding.branch_id = :branchId
              AND binding.active = TRUE
            ORDER BY binding.last_used_at DESC NULLS LAST,
                     binding.created_at DESC,
                     binding.binding_id ASC
            FOR UPDATE OF binding
            """;

    static final String DEACTIVATE_ACTIVE_BRANCH_BINDINGS_SQL = """
            UPDATE agent_session_artifact_bindings
            SET active = FALSE,
                deactivated_at = :deactivatedAt,
                last_used_at = GREATEST(COALESCE(last_used_at, created_at), :deactivatedAt)
            WHERE session_id = :sessionId
              AND branch_id = :branchId
              AND active = TRUE
            """;

    static final String LOCK_BRANCH_BINDINGS_FOR_TURN_SQL = """
            SELECT
                binding.binding_id,
                binding.session_id,
                binding.branch_id,
                binding.turn_id,
                binding.source_id,
                binding.version_id,
                binding.owner_id,
                binding.tenant_id,
                binding.project_id,
                binding.space_id,
                binding.access_scope,
                binding.binding_type,
                binding.alias_at_bind_time,
                binding.bound_by,
                binding.bound_by_actor_id,
                binding.active,
                binding.created_at,
                binding.last_used_at,
                binding.deactivated_at
            FROM agent_session_artifact_bindings binding
            WHERE binding.session_id = :sessionId
              AND binding.branch_id = :branchId
              AND binding.turn_id = :turnId
            ORDER BY binding.created_at, binding.binding_id
            FOR UPDATE OF binding
            """;

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;

    SourceRegistryRepository(DatabaseClient databaseClient, ObjectMapper objectMapper) {
        this.databaseClient = databaseClient;
        this.objectMapper = objectMapper;
    }

    Mono<SourceRegistrySnapshot> loadActiveSessionSnapshot(UUID sessionId) {
        return findActiveSessionSources(sessionId).collectList()
                .flatMap(sources -> findActiveSessionVersions(sessionId).collectList()
                        .flatMap(versions -> findActiveSessionBindings(sessionId).collectList()
                                .map(bindings -> new SourceRegistrySnapshot(sources, versions, bindings))));
    }

    Mono<SourceRegistrySnapshot> loadAcceptedTurnSnapshot(
            UUID sessionId,
            UUID branchId,
            UUID turnId
    ) {
        return findAcceptedTurnSources(sessionId, branchId, turnId).collectList()
                .flatMap(sources -> findAcceptedTurnVersions(sessionId, branchId, turnId).collectList()
                        .flatMap(versions -> findAcceptedTurnBindings(sessionId, branchId, turnId)
                                .collectList()
                                .map(bindings -> new SourceRegistrySnapshot(sources, versions, bindings))));
    }

    Flux<AgentSourceRecord> findActiveSessionSources(UUID sessionId) {
        return databaseClient.sql(ACTIVE_SESSION_SOURCES_SQL)
                .bind("sessionId", sessionId)
                .map((row, metadata) -> mapSource(row))
                .all();
    }

    Flux<AgentSourceVersionRecord> findActiveSessionVersions(UUID sessionId) {
        return databaseClient.sql(ACTIVE_SESSION_VERSIONS_SQL)
                .bind("sessionId", sessionId)
                .map((row, metadata) -> mapVersion(row))
                .all();
    }

    Flux<AgentSourceBindingRecord> findActiveSessionBindings(UUID sessionId) {
        return databaseClient.sql(ACTIVE_SESSION_BINDINGS_SQL)
                .bind("sessionId", sessionId)
                .map((row, metadata) -> mapBinding(row))
                .all();
    }

    Flux<AgentSourceRecord> findAcceptedTurnSources(UUID sessionId, UUID branchId, UUID turnId) {
        return databaseClient.sql(ACCEPTED_TURN_SOURCES_SQL)
                .bind("sessionId", sessionId)
                .bind("branchId", branchId)
                .bind("turnId", turnId)
                .map((row, metadata) -> mapSource(row))
                .all();
    }

    Flux<AgentSourceVersionRecord> findAcceptedTurnVersions(UUID sessionId, UUID branchId, UUID turnId) {
        return databaseClient.sql(ACCEPTED_TURN_VERSIONS_SQL)
                .bind("sessionId", sessionId)
                .bind("branchId", branchId)
                .bind("turnId", turnId)
                .map((row, metadata) -> mapVersion(row))
                .all();
    }

    Flux<AgentSourceBindingRecord> findAcceptedTurnBindings(UUID sessionId, UUID branchId, UUID turnId) {
        return databaseClient.sql(ACCEPTED_TURN_BINDINGS_SQL)
                .bind("sessionId", sessionId)
                .bind("branchId", branchId)
                .bind("turnId", turnId)
                .map((row, metadata) -> mapBinding(row))
                .all();
    }

    Mono<AgentSourceRecord> findSourceById(UUID sourceId) {
        return sourceQuery(FIND_SOURCE_SQL, sourceId);
    }

    Mono<AgentSourceRecord> lockSourceById(UUID sourceId) {
        return sourceQuery(LOCK_SOURCE_SQL, sourceId);
    }

    Mono<AgentSourceVersionRecord> findVersionById(UUID versionId) {
        return databaseClient.sql(FIND_VERSION_SQL)
                .bind("versionId", versionId)
                .map((row, metadata) -> mapVersion(row))
                .one();
    }

    Mono<AgentSourceVersionRecord> lockVersion(UUID sourceId, UUID versionId) {
        return databaseClient.sql(LOCK_VERSION_SQL)
                .bind("versionId", versionId)
                .bind("sourceId", sourceId)
                .map((row, metadata) -> mapVersion(row))
                .one();
    }

    Mono<AgentSourceBindingRecord> upsertBinding(SourceBindingInsert insert) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(UPSERT_BINDING_SQL)
                .bind("bindingId", insert.bindingId())
                .bind("sessionId", insert.sessionId())
                .bind("branchId", insert.branchId())
                .bind("turnId", insert.turnId())
                .bind("sourceId", insert.sourceId())
                .bind("versionId", insert.versionId())
                .bind("ownerId", insert.ownerId())
                .bind("accessScope", insert.accessScope().name())
                .bind("bindingType", insert.bindingType().name())
                .bind("aliasAtBindTime", insert.aliasAtBindTime())
                .bind("boundBy", insert.boundBy().name())
                .bind("createdAt", insert.createdAt().atOffset(ZoneOffset.UTC));
        spec = bindNullable(spec, "tenantId", insert.tenantId(), String.class);
        spec = bindNullable(spec, "projectId", insert.projectId(), UUID.class);
        spec = bindNullable(spec, "spaceId", insert.spaceId(), UUID.class);
        spec = bindNullable(spec, "boundByActorId", insert.boundByActorId(), String.class);
        return spec.map((row, metadata) -> mapBinding(row)).one();
    }

    Mono<Boolean> userMessageBelongsToSession(UUID sessionId, UUID messageId) {
        return databaseClient.sql(USER_MESSAGE_BELONGS_TO_SESSION_SQL)
                .bind("sessionId", sessionId)
                .bind("messageId", messageId)
                .map((row, metadata) -> row.get("id", UUID.class) != null)
                .one()
                .defaultIfEmpty(false);
    }

    Mono<Void> ensureDefaultBranch(UUID sessionId, UUID branchId, String createdBy) {
        return databaseClient.sql(ENSURE_DEFAULT_BRANCH_SQL)
                .bind("branchId", branchId)
                .bind("sessionId", sessionId)
                .bind("createdBy", createdBy)
                .fetch()
                .rowsUpdated()
                .then();
    }

    Mono<Boolean> registeredActiveBranch(UUID sessionId, UUID branchId) {
        return databaseClient.sql(REGISTERED_ACTIVE_BRANCH_SQL)
                .bind("sessionId", sessionId)
                .bind("branchId", branchId)
                .map((row, metadata) -> row.get("branch_id", UUID.class) != null)
                .one()
                .defaultIfEmpty(false);
    }

    Mono<Boolean> registeredActiveBranchReadOnly(UUID sessionId, UUID branchId) {
        return databaseClient.sql(REGISTERED_ACTIVE_BRANCH_READ_ONLY_SQL)
                .bind("sessionId", sessionId)
                .bind("branchId", branchId)
                .map((row, metadata) -> row.get("branch_id", UUID.class) != null)
                .one()
                .defaultIfEmpty(false);
    }

    Mono<Boolean> registeredBranchReadOnly(UUID sessionId, UUID branchId) {
        return databaseClient.sql(REGISTERED_BRANCH_READ_ONLY_SQL)
                .bind("sessionId", sessionId)
                .bind("branchId", branchId)
                .map((row, metadata) -> row.get("branch_id", UUID.class) != null)
                .one()
                .defaultIfEmpty(false);
    }

    Mono<SourceOriginLink> findLegacyOrigin(SourceOriginType originType, UUID originId) {
        return databaseClient.sql(FIND_LEGACY_ORIGIN_SQL)
                .bind("originType", originType.name())
                .bind("originId", originId)
                .map((row, metadata) -> mapOrigin(row))
                .one();
    }

    Flux<SourceOriginLink> findOrigins(UUID sourceId, UUID versionId) {
        return databaseClient.sql(FIND_SOURCE_ORIGINS_SQL)
                .bind("sourceId", sourceId)
                .bind("versionId", versionId)
                .map((row, metadata) -> mapOrigin(row))
                .all();
    }

    Flux<SourceOriginLink> findBindingOrigins(UUID bindingId) {
        return databaseClient.sql(FIND_BINDING_ORIGINS_SQL)
                .bind("bindingId", bindingId)
                .map((row, metadata) -> mapOrigin(row))
                .all();
    }

    Mono<Void> insertBindingOrigin(UUID bindingId, SourceOriginLink origin) {
        return databaseClient.sql(INSERT_BINDING_ORIGIN_SQL)
                .bind("bindingId", bindingId)
                .bind("originType", origin.originType().name())
                .bind("originId", origin.originId())
                .fetch()
                .rowsUpdated()
                .then();
    }

    Flux<AgentSourceBindingRecord> lockActiveBranchBindings(UUID sessionId, UUID branchId) {
        return databaseClient.sql(LOCK_ACTIVE_BRANCH_BINDINGS_SQL)
                .bind("sessionId", sessionId)
                .bind("branchId", branchId)
                .map((row, metadata) -> mapBinding(row))
                .all();
    }

    Flux<AgentSourceBindingRecord> lockBranchBindingsForTurn(
            UUID sessionId,
            UUID branchId,
            UUID turnId
    ) {
        return databaseClient.sql(LOCK_BRANCH_BINDINGS_FOR_TURN_SQL)
                .bind("sessionId", sessionId)
                .bind("branchId", branchId)
                .bind("turnId", turnId)
                .map((row, metadata) -> mapBinding(row))
                .all();
    }

    Mono<Void> deactivateActiveBranchBindings(UUID sessionId, UUID branchId, Instant deactivatedAt) {
        return databaseClient.sql(DEACTIVATE_ACTIVE_BRANCH_BINDINGS_SQL)
                .bind("sessionId", sessionId)
                .bind("branchId", branchId)
                .bind("deactivatedAt", deactivatedAt.atOffset(ZoneOffset.UTC))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<AgentSourceRecord> sourceQuery(String sql, UUID sourceId) {
        return databaseClient.sql(sql)
                .bind("sourceId", sourceId)
                .map((row, metadata) -> mapSource(row))
                .one();
    }

    private AgentSourceRecord mapSource(Row row) {
        return new AgentSourceRecord(
                row.get("source_id", UUID.class),
                row.get("owner_id", String.class),
                row.get("tenant_id", String.class),
                row.get("project_id", UUID.class),
                row.get("space_id", UUID.class),
                enumValue(SourceAccessScope.class, row.get("access_scope", String.class)),
                row.get("display_name", String.class),
                row.get("normalized_name", String.class),
                aliases(row.get("aliases_json", String.class)),
                aliases(row.get("reader_ids_json", String.class)),
                row.get("current_version_id", UUID.class),
                instant(row.get("created_at", OffsetDateTime.class)),
                instant(row.get("updated_at", OffsetDateTime.class)),
                instant(row.get("deleted_at", OffsetDateTime.class))
        );
    }

    private static AgentSourceVersionRecord mapVersion(Row row) {
        return new AgentSourceVersionRecord(
                row.get("version_id", UUID.class),
                row.get("source_id", UUID.class),
                longValue(row.get("version_number", Long.class)),
                row.get("content_hash", String.class),
                row.get("content_hash_algorithm", String.class),
                row.get("storage_uri", String.class),
                row.get("mime_type", String.class),
                longValue(row.get("content_size_bytes", Long.class)),
                enumValue(SourceLifecycleStatus.class, row.get("status", String.class)),
                nullableEnumValue(SourceFailureCode.class, row.get("failure_code", String.class)),
                row.get("failure_message", String.class),
                instant(row.get("created_at", OffsetDateTime.class)),
                instant(row.get("updated_at", OffsetDateTime.class)),
                instant(row.get("ready_at", OffsetDateTime.class)),
                instant(row.get("deleted_at", OffsetDateTime.class))
        );
    }

    private static AgentSourceBindingRecord mapBinding(Row row) {
        return new AgentSourceBindingRecord(
                row.get("binding_id", UUID.class),
                row.get("session_id", UUID.class),
                row.get("branch_id", UUID.class),
                row.get("turn_id", UUID.class),
                row.get("source_id", UUID.class),
                row.get("version_id", UUID.class),
                row.get("owner_id", String.class),
                row.get("tenant_id", String.class),
                row.get("project_id", UUID.class),
                row.get("space_id", UUID.class),
                enumValue(SourceAccessScope.class, row.get("access_scope", String.class)),
                enumValue(SourceBindingType.class, row.get("binding_type", String.class)),
                row.get("alias_at_bind_time", String.class),
                enumValue(SourceBindingActor.class, row.get("bound_by", String.class)),
                row.get("bound_by_actor_id", String.class),
                Boolean.TRUE.equals(row.get("active", Boolean.class)),
                instant(row.get("created_at", OffsetDateTime.class)),
                instant(row.get("last_used_at", OffsetDateTime.class)),
                instant(row.get("deactivated_at", OffsetDateTime.class))
        );
    }

    private static SourceOriginLink mapOrigin(Row row) {
        return new SourceOriginLink(
                enumValue(SourceOriginType.class, row.get("origin_type", String.class)),
                row.get("origin_id", UUID.class),
                row.get("source_id", UUID.class),
                row.get("last_version_id", UUID.class),
                row.get("state", String.class)
        );
    }

    private List<String> aliases(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, STRING_LIST);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Invalid aliases JSON in Source Registry", error);
        }
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static long longValue(Long value) {
        if (value == null) {
            throw new IllegalStateException("Required numeric Source Registry column is null");
        }
        return value;
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value) {
        if (value == null) {
            throw new IllegalStateException("Required Source Registry enum column is null");
        }
        return Enum.valueOf(type, value);
    }

    private static <E extends Enum<E>> E nullableEnumValue(Class<E> type, String value) {
        return value == null ? null : Enum.valueOf(type, value);
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }
}
