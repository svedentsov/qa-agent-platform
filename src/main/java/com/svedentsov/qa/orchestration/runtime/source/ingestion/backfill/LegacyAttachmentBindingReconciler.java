package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

/** Reconstructs authoritative exact turn bindings from legacy USER attachment JSON. */
@Repository
class LegacyAttachmentBindingReconciler {

    private static final String ATTACHMENT_TURNS = """
            WITH parsed_file_attachments AS (
                SELECT message.session_id,
                       message.branch_id,
                       message.turn_id,
                       message.id AS message_id,
                       message.created_at,
                       session.user_name,
                       CASE
                           WHEN attachment ->> 'id' ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
                           THEN (attachment ->> 'id')::uuid
                           ELSE NULL
                       END AS attached_file_id
                  FROM chat_messages message
                  JOIN chat_sessions session ON session.session_id = message.session_id
                  CROSS JOIN LATERAL jsonb_array_elements(
                      CASE
                          WHEN jsonb_typeof(message.attachments) = 'array' THEN message.attachments
                          ELSE '[]'::jsonb
                      END
                  ) attachment
                 WHERE message.role = 'USER'
                   AND message.branch_id IS NOT NULL
                   AND message.turn_id = message.id
                   AND upper(COALESCE(attachment ->> 'type', '')) = 'FILE'
            ), authorized_file_attachments AS (
                SELECT parsed.*
                  FROM parsed_file_attachments parsed
                  JOIN file_metadata attached_file
                    ON attached_file.id = parsed.attached_file_id
                   AND attached_file.user_name = parsed.user_name
            ), latest_attachment_turn AS (
                SELECT DISTINCT ON (authorized.session_id, authorized.branch_id)
                       authorized.session_id,
                       authorized.branch_id,
                       authorized.turn_id
                  FROM authorized_file_attachments authorized
                 ORDER BY authorized.session_id,
                          authorized.branch_id,
                          authorized.created_at DESC,
                          authorized.message_id DESC
            ), target_occurrences AS (
                SELECT DISTINCT authorized.session_id,
                       authorized.branch_id,
                       authorized.turn_id,
                       authorized.user_name,
                       authorized.created_at,
                       authorized.turn_id = latest.turn_id AS should_be_active
                  FROM authorized_file_attachments authorized
                  JOIN latest_attachment_turn latest
                    ON latest.session_id = authorized.session_id
                   AND latest.branch_id = authorized.branch_id
                 WHERE authorized.attached_file_id = :fileId
            )
            """;

    private final DatabaseClient databaseClient;

    LegacyAttachmentBindingReconciler(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    Mono<Integer> reconcile(
            LegacyFileRecord file,
            UUID sourceId,
            UUID versionId,
            Instant reconciledAt
    ) {
        LegacyFileRecord legacyFile = Objects.requireNonNull(file, "file");
        Objects.requireNonNull(sourceId, "sourceId");
        Objects.requireNonNull(versionId, "versionId");
        Instant now = Objects.requireNonNull(reconciledAt, "reconciledAt");
        return insertBindings(legacyFile, sourceId, versionId, now)
                .then(insertOrigins(legacyFile, sourceId, versionId, now))
                .then(synchronizeActiveBindings(legacyFile, sourceId, versionId, now))
                .then(countOccurrences(legacyFile));
    }

    private Mono<Void> insertBindings(
            LegacyFileRecord file,
            UUID sourceId,
            UUID versionId,
            Instant now
    ) {
        return bind(databaseClient.sql(ATTACHMENT_TURNS + """
                        INSERT INTO agent_session_artifact_bindings(
                            binding_id, session_id, branch_id, turn_id,
                            source_id, version_id,
                            owner_id, tenant_id, project_id, space_id, access_scope,
                            binding_type, alias_at_bind_time,
                            bound_by, bound_by_actor_id,
                            active, created_at, last_used_at, deactivated_at
                        )
                        SELECT gen_random_uuid(), target.session_id, target.branch_id, target.turn_id,
                               source.source_id, version.version_id,
                               source.owner_id, source.tenant_id, source.project_id,
                               source.space_id, source.access_scope,
                               'EXPLICIT', migrated_file.file_name,
                               'USER', migrated_file.user_name,
                               target.should_be_active, :now, :now,
                               CASE WHEN target.should_be_active THEN NULL ELSE :now END
                          FROM target_occurrences target
                          JOIN file_metadata migrated_file
                            ON migrated_file.id = :fileId
                           AND migrated_file.user_name = target.user_name
                          JOIN agent_sources source
                            ON source.source_id = :sourceId
                           AND source.owner_id = migrated_file.user_name
                           AND source.deleted_at IS NULL
                          JOIN agent_source_versions version
                            ON version.source_id = source.source_id
                           AND version.version_id = :versionId
                           AND version.deleted_at IS NULL
                         ON CONFLICT (
                             session_id, branch_id, turn_id, source_id, version_id, binding_type
                         ) DO NOTHING
                        """), file, sourceId, versionId, now).then();
    }

    private Mono<Void> synchronizeActiveBindings(
            LegacyFileRecord file,
            UUID sourceId,
            UUID versionId,
            Instant now
    ) {
        return bind(databaseClient.sql(ATTACHMENT_TURNS + """
                        UPDATE agent_session_artifact_bindings binding
                           SET active = COALESCE((
                                   SELECT target.should_be_active
                                     FROM target_occurrences target
                                    WHERE target.session_id = binding.session_id
                                      AND target.branch_id = binding.branch_id
                                      AND target.turn_id = binding.turn_id
                               ), FALSE)
                               AND binding.version_id = :versionId,
                               last_used_at = GREATEST(COALESCE(binding.last_used_at, binding.created_at), :now),
                               deactivated_at = CASE
                                   WHEN EXISTS (
                                       SELECT 1
                                         FROM target_occurrences target
                                        WHERE target.session_id = binding.session_id
                                          AND target.branch_id = binding.branch_id
                                          AND target.turn_id = binding.turn_id
                                          AND target.should_be_active
                                   ) AND binding.version_id = :versionId
                                   THEN NULL
                                   ELSE COALESCE(binding.deactivated_at, :now)
                               END
                         WHERE binding.source_id = :sourceId
                           AND EXISTS (
                               SELECT 1
                                 FROM agent_session_artifact_binding_origins origin
                                WHERE origin.binding_id = binding.binding_id
                                  AND origin.origin_type = 'FILE_METADATA'
                                  AND origin.origin_id = :fileId
                           )
                        """), file, sourceId, versionId, now).then();
    }

    private Mono<Void> insertOrigins(
            LegacyFileRecord file,
            UUID sourceId,
            UUID versionId,
            Instant now
    ) {
        return bind(databaseClient.sql(ATTACHMENT_TURNS + """
                        INSERT INTO agent_session_artifact_binding_origins(
                            binding_id, origin_type, origin_id, created_at
                        )
                        SELECT binding.binding_id, 'FILE_METADATA', :fileId, :now
                          FROM target_occurrences target
                          JOIN agent_session_artifact_bindings binding
                            ON binding.session_id = target.session_id
                           AND binding.branch_id = target.branch_id
                           AND binding.turn_id = target.turn_id
                           AND binding.source_id = :sourceId
                           AND binding.version_id = :versionId
                           AND binding.binding_type = 'EXPLICIT'
                         ON CONFLICT (binding_id, origin_type, origin_id) DO NOTHING
                        """), file, sourceId, versionId, now).then();
    }

    private Mono<Integer> countOccurrences(LegacyFileRecord file) {
        return databaseClient.sql(ATTACHMENT_TURNS + """
                        SELECT count(*)::bigint AS reconciled
                          FROM target_occurrences
                        """)
                .bind("fileId", file.fileId())
                .map((row, metadata) -> Math.toIntExact(row.get("reconciled", Long.class)))
                .one()
                .defaultIfEmpty(0);
    }

    private static DatabaseClient.GenericExecuteSpec bind(
            DatabaseClient.GenericExecuteSpec spec,
            LegacyFileRecord file,
            UUID sourceId,
            UUID versionId,
            Instant now
    ) {
        return spec.bind("fileId", file.fileId())
                .bind("sourceId", sourceId)
                .bind("versionId", versionId)
                .bind("now", now.atOffset(ZoneOffset.UTC));
    }
}
