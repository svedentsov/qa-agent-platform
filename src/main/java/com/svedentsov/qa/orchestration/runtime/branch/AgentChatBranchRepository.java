package com.svedentsov.qa.orchestration.runtime.branch;

import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

@Repository
class AgentChatBranchRepository {

    static final String LOCK_SESSION_SQL = """
            SELECT pg_advisory_xact_lock(hashtextextended(CAST(:sessionId AS TEXT), 0)) AS locked
            """;

    static final String ENSURE_DEFAULT_BRANCH_SQL = """
            INSERT INTO agent_chat_branches(
                branch_id, session_id, branch_kind, active, created_by, created_at, updated_at
            )
            SELECT agent_default_branch_id(:sessionId),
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

    static final String LOCK_ACTIVE_BRANCH_SQL = """
            SELECT branch_id,
                   session_id,
                   branch_kind,
                   parent_branch_id,
                   fork_point_turn_id,
                   active,
                   optimistic_version
              FROM agent_chat_branches
             WHERE session_id = :sessionId
               AND active = TRUE
             FOR UPDATE
            """;

    static final String FIND_ACTIVE_BRANCH_ID_SQL = """
            SELECT branch_id
              FROM agent_chat_branches
             WHERE session_id = :sessionId
               AND active = TRUE
            """;

    static final String LOCK_USER_TURN_SQL = """
            SELECT message.id
              FROM chat_messages message
             WHERE message.session_id = :sessionId
               AND message.id = :turnId
               AND message.role = 'USER'
               AND EXISTS (
                   SELECT 1
                     FROM agent_active_chat_messages visible
                    WHERE visible.session_id = message.session_id
                      AND visible.id = message.id
               )
             FOR KEY SHARE OF message
            """;

    static final String INSERT_FORK_SQL = """
            INSERT INTO agent_chat_branches(
                branch_id,
                session_id,
                branch_kind,
                parent_branch_id,
                fork_point_turn_id,
                fork_point_inclusive,
                active,
                created_by,
                created_at,
                updated_at,
                optimistic_version
            ) VALUES (
                :branchId,
                :sessionId,
                'FORK',
                :parentBranchId,
                :forkPointTurnId,
                :forkPointInclusive,
                FALSE,
                :createdBy,
                clock_timestamp(),
                clock_timestamp(),
                0
            )
            RETURNING branch_id,
                      session_id,
                      branch_kind,
                      parent_branch_id,
                      fork_point_turn_id,
                      active,
                      optimistic_version
            """;

    static final String LIST_BRANCH_OPTIONS_SQL = """
            SELECT branch.branch_id,
                   branch.parent_branch_id,
                   branch.fork_point_turn_id,
                   branch.fork_point_inclusive,
                   branch.active,
                   branch.created_at,
                   representative.id AS assistant_message_id
              FROM agent_chat_branches branch
              JOIN LATERAL (
                    SELECT message.id
                      FROM chat_messages message
                     WHERE message.session_id = branch.session_id
                       AND message.branch_id = branch.branch_id
                       AND message.role = 'ASSISTANT'
                     ORDER BY message.created_at DESC, message.id DESC
                     LIMIT 1
              ) representative ON TRUE
             WHERE branch.session_id = :sessionId
             ORDER BY branch.created_at, branch.branch_id
            """;

    static final String DEACTIVATE_BRANCH_SQL = """
            UPDATE agent_chat_branches
               SET active = FALSE,
                   updated_at = GREATEST(clock_timestamp(), updated_at + interval '1 microsecond'),
                   optimistic_version = optimistic_version + 1
             WHERE session_id = :sessionId
               AND branch_id = :branchId
               AND active = TRUE
               AND optimistic_version = :optimisticVersion
            RETURNING branch_id,
                      session_id,
                      branch_kind,
                      parent_branch_id,
                      fork_point_turn_id,
                      active,
                      optimistic_version
            """;

    static final String ACTIVATE_BRANCH_SQL = """
            UPDATE agent_chat_branches
               SET active = TRUE,
                   updated_at = GREATEST(clock_timestamp(), updated_at + interval '1 microsecond'),
                   optimistic_version = optimistic_version + 1
             WHERE session_id = :sessionId
               AND branch_id = :branchId
               AND active = FALSE
               AND optimistic_version = :optimisticVersion
            RETURNING branch_id,
                      session_id,
                      branch_kind,
                      parent_branch_id,
                      fork_point_turn_id,
                      active,
                      optimistic_version
            """;

    static final String LOCK_ASSISTANT_BRANCH_SQL = """
            SELECT branch.branch_id,
                   branch.session_id,
                   branch.branch_kind,
                   branch.parent_branch_id,
                   branch.fork_point_turn_id,
                   branch.active,
                   branch.optimistic_version
              FROM chat_messages message
              JOIN agent_chat_branches branch
                ON branch.session_id = message.session_id
               AND branch.branch_id = message.branch_id
             WHERE message.session_id = :sessionId
               AND message.id = :assistantMessageId
               AND message.role = 'ASSISTANT'
               AND message.turn_id = message.parent_id
             FOR UPDATE OF branch
            """;

    static final String COPY_ACTIVE_BINDINGS_SQL = """
            WITH locked_binding AS (
                SELECT binding.*
                  FROM agent_session_artifact_bindings binding
                 WHERE binding.session_id = :sessionId
                   AND binding.branch_id = :parentBranchId
                   AND binding.active = TRUE
                 FOR UPDATE OF binding
            ), selected_binding AS (
                SELECT DISTINCT ON (binding.source_id, binding.version_id)
                       binding.binding_id AS old_binding_id,
                       gen_random_uuid() AS new_binding_id,
                       binding.source_id,
                       binding.version_id,
                       binding.owner_id,
                       binding.tenant_id,
                       binding.project_id,
                       binding.space_id,
                       binding.access_scope,
                       binding.alias_at_bind_time
                  FROM locked_binding binding
                 ORDER BY binding.source_id,
                          binding.version_id,
                          binding.last_used_at DESC NULLS LAST,
                          binding.created_at DESC,
                          binding.binding_id
            ), inserted_binding AS (
                INSERT INTO agent_session_artifact_bindings(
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
                )
                SELECT selected.new_binding_id,
                       :sessionId,
                       :forkBranchId,
                       :forkPointTurnId,
                       selected.source_id,
                       selected.version_id,
                       selected.owner_id,
                       selected.tenant_id,
                       selected.project_id,
                       selected.space_id,
                       selected.access_scope,
                       'INHERITED',
                       selected.alias_at_bind_time,
                       'SYSTEM',
                       :createdBy,
                       TRUE,
                       clock_timestamp(),
                       clock_timestamp(),
                       NULL
                  FROM selected_binding selected
                RETURNING binding_id
            )
            INSERT INTO agent_session_artifact_binding_origins(
                binding_id, origin_type, origin_id, created_at
            )
            SELECT selected.new_binding_id,
                   origin.origin_type,
                   origin.origin_id,
                   clock_timestamp()
              FROM selected_binding selected
              JOIN inserted_binding inserted
                ON inserted.binding_id = selected.new_binding_id
              JOIN agent_session_artifact_binding_origins origin
                ON origin.binding_id = selected.old_binding_id
            ON CONFLICT (binding_id, origin_type, origin_id) DO NOTHING
            """;

    private final DatabaseClient databaseClient;

    AgentChatBranchRepository(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    Mono<Void> lockSession(UUID sessionId) {
        return databaseClient.sql(LOCK_SESSION_SQL)
                .bind("sessionId", sessionId)
                .map((row, metadata) -> Boolean.TRUE)
                .one()
                .then();
    }

    Mono<Void> ensureDefaultBranch(UUID sessionId, String createdBy) {
        return databaseClient.sql(ENSURE_DEFAULT_BRANCH_SQL)
                .bind("sessionId", sessionId)
                .bind("createdBy", createdBy)
                .fetch()
                .rowsUpdated()
                .then();
    }

    Mono<AgentChatBranch> lockActiveBranch(UUID sessionId) {
        return databaseClient.sql(LOCK_ACTIVE_BRANCH_SQL)
                .bind("sessionId", sessionId)
                .map((row, metadata) -> mapBranch(row))
                .one();
    }

    Mono<UUID> findActiveBranchId(UUID sessionId) {
        return databaseClient.sql(FIND_ACTIVE_BRANCH_ID_SQL)
                .bind("sessionId", sessionId)
                .map((row, metadata) -> row.get("branch_id", UUID.class))
                .one();
    }

    Mono<Boolean> lockUserTurn(UUID sessionId, UUID turnId) {
        return databaseClient.sql(LOCK_USER_TURN_SQL)
                .bind("sessionId", sessionId)
                .bind("turnId", turnId)
                .map((row, metadata) -> row.get("id", UUID.class) != null)
                .one()
                .defaultIfEmpty(false);
    }

    Mono<AgentChatBranch> insertFork(
            UUID branchId,
            UUID sessionId,
            UUID parentBranchId,
            UUID forkPointTurnId,
            String createdBy
    ) {
        return databaseClient.sql(INSERT_FORK_SQL)
                .bind("branchId", branchId)
                .bind("sessionId", sessionId)
                .bind("parentBranchId", parentBranchId)
                .bind("forkPointTurnId", forkPointTurnId)
                .bind("forkPointInclusive", true)
                .bind("createdBy", createdBy)
                .map((row, metadata) -> mapBranch(row))
                .one();
    }

    Mono<AgentChatBranch> insertEditedFork(
            UUID branchId,
            UUID sessionId,
            UUID parentBranchId,
            UUID forkPointTurnId,
            String createdBy
    ) {
        return databaseClient.sql(INSERT_FORK_SQL)
                .bind("branchId", branchId)
                .bind("sessionId", sessionId)
                .bind("parentBranchId", parentBranchId)
                .bind("forkPointTurnId", forkPointTurnId)
                .bind("forkPointInclusive", false)
                .bind("createdBy", createdBy)
                .map((row, metadata) -> mapBranch(row))
                .one();
    }

    Flux<AgentChatBranchOption> listBranchOptions(UUID sessionId) {
        return databaseClient.sql(LIST_BRANCH_OPTIONS_SQL)
                .bind("sessionId", sessionId)
                .map((row, metadata) -> new AgentChatBranchOption(
                        row.get("branch_id", UUID.class),
                        row.get("parent_branch_id", UUID.class),
                        row.get("fork_point_turn_id", UUID.class),
                        Boolean.TRUE.equals(row.get("fork_point_inclusive", Boolean.class)),
                        Boolean.TRUE.equals(row.get("active", Boolean.class)),
                        row.get("assistant_message_id", UUID.class),
                        row.get("created_at", OffsetDateTime.class)
                ))
                .all();
    }

    Mono<AgentChatBranch> deactivate(AgentChatBranch branch) {
        return updateState(DEACTIVATE_BRANCH_SQL, branch);
    }

    Mono<AgentChatBranch> activate(AgentChatBranch branch) {
        return updateState(ACTIVATE_BRANCH_SQL, branch);
    }

    Mono<AgentChatBranch> lockAssistantBranch(UUID sessionId, UUID assistantMessageId) {
        return databaseClient.sql(LOCK_ASSISTANT_BRANCH_SQL)
                .bind("sessionId", sessionId)
                .bind("assistantMessageId", assistantMessageId)
                .map((row, metadata) -> mapBranch(row))
                .one();
    }

    Mono<Void> copyActiveBindings(
            UUID sessionId,
            UUID parentBranchId,
            UUID forkBranchId,
            UUID forkPointTurnId,
            String createdBy
    ) {
        return databaseClient.sql(COPY_ACTIVE_BINDINGS_SQL)
                .bind("sessionId", sessionId)
                .bind("parentBranchId", parentBranchId)
                .bind("forkBranchId", forkBranchId)
                .bind("forkPointTurnId", forkPointTurnId)
                .bind("createdBy", createdBy)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<AgentChatBranch> updateState(String sql, AgentChatBranch branch) {
        return databaseClient.sql(sql)
                .bind("sessionId", branch.sessionId())
                .bind("branchId", branch.branchId())
                .bind("optimisticVersion", branch.optimisticVersion())
                .map((row, metadata) -> mapBranch(row))
                .one();
    }

    private static AgentChatBranch mapBranch(Row row) {
        Long version = row.get("optimistic_version", Long.class);
        return new AgentChatBranch(
                row.get("branch_id", UUID.class),
                row.get("session_id", UUID.class),
                row.get("branch_kind", String.class),
                row.get("parent_branch_id", UUID.class),
                row.get("fork_point_turn_id", UUID.class),
                Boolean.TRUE.equals(row.get("active", Boolean.class)),
                version == null ? 0L : version
        );
    }
}
