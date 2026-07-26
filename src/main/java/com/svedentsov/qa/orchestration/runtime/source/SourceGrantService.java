package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.source.FileReadGrantAuthorizer;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.UUID;

/**
 * Manages explicit read capabilities for canonical sources.
 *
 * <p>Capabilities are attached to immutable IAM user ids and to the canonical source rather
 * than to a browser session, a mutable display name, or a legacy page/file row. Every read
 * check resolves the current active grant so revocation takes effect without re-authentication.</p>
 */
@Service
@RequiredArgsConstructor
public class SourceGrantService implements FileReadGrantAuthorizer {

    private static final String PAGE_ORIGIN = "KNOWLEDGE_PAGE";
    private static final String FILE_ORIGIN = "FILE_METADATA";

    private final DatabaseClient databaseClient;

    public Mono<Boolean> canReadKnowledgePage(UUID pageId, String userId) {
        return hasActiveGrant(PAGE_ORIGIN, pageId, userId);
    }

    @Override
    public Mono<Boolean> canReadFile(UUID fileId, String userId) {
        return hasActiveGrant(FILE_ORIGIN, fileId, userId);
    }

    public Mono<Void> syncKnowledgePageSpace(UUID pageId, UUID spaceId, String ownerUsername) {
        if (pageId == null || !hasText(ownerUsername)) {
            return Mono.empty();
        }
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        UPDATE agent_sources source
                           SET space_id = :spaceId,
                               updated_at = now()
                          FROM agent_source_legacy_origins origin
                         WHERE origin.source_id = source.source_id
                           AND origin.origin_type = 'KNOWLEDGE_PAGE'
                           AND origin.origin_id = :pageId
                           AND origin.state IN ('MIGRATED', 'RECONCILED')
                           AND source.owner_id = :ownerUsername
                           AND source.deleted_at IS NULL
                        """)
                .bind("pageId", pageId)
                .bind("ownerUsername", ownerUsername.trim());
        spec = spaceId == null ? spec.bindNull("spaceId", UUID.class) : spec.bind("spaceId", spaceId);
        return spec.fetch().rowsUpdated().then();
    }

    /**
     * Registers a standalone knowledge page in the immutable Source Registry, or appends a new
     * canonical version when its content changed. The database function rechecks immutable IAM
     * ownership while holding the page row lock, so this method cannot be used as an ACL bypass.
     */
    public Mono<Void> registerManualKnowledgePageSource(
            UUID pageId,
            String actorUserId,
            String actorUsername
    ) {
        UUID parsedActorId = tryParseUserId(actorUserId);
        if (pageId == null || parsedActorId == null || !hasText(actorUsername)) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                        SELECT registered_source_id IS NOT NULL AS registered
                          FROM register_manual_knowledge_page_source(
                              :pageId,
                              :actorUserId,
                              :actorUsername
                          )
                        """)
                .bind("pageId", pageId)
                .bind("actorUserId", parsedActorId)
                .bind("actorUsername", actorUsername.trim())
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("registered", Boolean.class)))
                .one()
                .then();
    }

    public Mono<Boolean> canManageKnowledgePage(UUID pageId, String username) {
        if (pageId == null || !hasText(username)) {
            return Mono.just(false);
        }
        return resolveSource(PAGE_ORIGIN, pageId)
                .map(source -> source.ownerId().equals(username.trim()))
                .defaultIfEmpty(false);
    }

    public Flux<SourceGrantView> listKnowledgePageGrants(UUID pageId, String ownerUsername) {
        return requireOwnedSource(PAGE_ORIGIN, pageId, ownerUsername)
                .flatMapMany(source -> databaseClient.sql("""
                                SELECT grant_row.grantee_user_id,
                                       grantee.username,
                                       grantee.display_name,
                                       grant_row.created_at
                                  FROM agent_source_grants grant_row
                                  JOIN iam_users grantee ON grantee.id = grant_row.grantee_user_id
                                 WHERE grant_row.source_id = :sourceId
                                   AND grant_row.permission = 'READ'
                                   AND grant_row.revoked_at IS NULL
                                 ORDER BY lower(grantee.username), grant_row.grantee_user_id
                                """)
                        .bind("sourceId", source.sourceId())
                        .map((row, metadata) -> new SourceGrantView(
                                row.get("grantee_user_id", UUID.class),
                                row.get("username", String.class),
                                row.get("display_name", String.class),
                                row.get("created_at", OffsetDateTime.class)
                        ))
                        .all());
    }

    @Transactional
    public Mono<SourceGrantView> grantKnowledgePageRead(
            UUID pageId,
            String ownerUsername,
            String actorUserId,
            String granteeUsername
    ) {
        return requireOwnedSource(PAGE_ORIGIN, pageId, ownerUsername)
                .flatMap(source -> resolveActiveUser(granteeUsername)
                        .flatMap(grantee -> {
                            UUID actorId = parseUserId(actorUserId);
                            if (grantee.userId().equals(actorId)) {
                                return Mono.error(new IllegalArgumentException(
                                        "The source owner already has access."
                                ));
                            }
                            return databaseClient.sql("""
                                            INSERT INTO agent_source_grants (
                                                grant_id, source_id, grantee_user_id, permission,
                                                granted_by, created_at
                                            ) VALUES (
                                                gen_random_uuid(), :sourceId, :granteeUserId, 'READ',
                                                :grantedBy, now()
                                            )
                                            ON CONFLICT (source_id, grantee_user_id, permission)
                                                WHERE revoked_at IS NULL
                                            DO NOTHING
                                            """)
                                    .bind("sourceId", source.sourceId())
                                    .bind("granteeUserId", grantee.userId())
                                    .bind("grantedBy", actorId)
                                    .fetch()
                                    .rowsUpdated()
                                    .then(loadActiveGrant(source.sourceId(), grantee.userId()));
                        }));
    }

    @Transactional
    public Mono<Void> revokeKnowledgePageRead(
            UUID pageId,
            String ownerUsername,
            String actorUserId,
            UUID granteeUserId
    ) {
        return requireOwnedSource(PAGE_ORIGIN, pageId, ownerUsername)
                .flatMap(source -> databaseClient.sql("""
                                UPDATE agent_source_grants
                                   SET revoked_at = now(),
                                       revoked_by = :revokedBy
                                 WHERE source_id = :sourceId
                                   AND grantee_user_id = :granteeUserId
                                   AND permission = 'READ'
                                   AND revoked_at IS NULL
                                """)
                        .bind("revokedBy", parseUserId(actorUserId))
                        .bind("sourceId", source.sourceId())
                        .bind("granteeUserId", granteeUserId)
                        .fetch()
                        .rowsUpdated()
                        .then());
    }

    /**
     * Transfers the whole canonical file-backed source rather than only changing the visible page.
     * The database function owns the row locks and updates every live ACL projection atomically.
     */
    @Transactional
    public Mono<OwnershipTransferView> transferKnowledgePageOwnership(
            UUID pageId,
            String ownerUsername,
            String actorUserId,
            String targetUsername
    ) {
        return requireOwnedSource(PAGE_ORIGIN, pageId, ownerUsername)
                .flatMap(ignored -> resolveActiveUser(targetUsername))
                .flatMap(target -> executeOwnershipTransfer(
                        pageId,
                        parseUserId(actorUserId),
                        target.userId()
                ));
    }

    private Mono<Boolean> hasActiveGrant(String originType, UUID originId, String userId) {
        UUID parsedUserId = tryParseUserId(userId);
        if (originId == null || parsedUserId == null) {
            return Mono.just(false);
        }
        return databaseClient.sql("""
                        SELECT (
                            EXISTS (
                                SELECT 1
                                  FROM agent_source_legacy_origins origin
                                  JOIN agent_sources source ON source.source_id = origin.source_id
                                 WHERE origin.origin_type = :originType
                                   AND origin.origin_id = :originId
                                   AND origin.state IN ('MIGRATED', 'RECONCILED')
                                   AND source.deleted_at IS NULL
                                   AND (
                                       EXISTS (
                                           SELECT 1
                                             FROM agent_source_grants grant_row
                                            WHERE grant_row.source_id = source.source_id
                                              AND grant_row.grantee_user_id = :userId
                                              AND grant_row.permission = 'READ'
                                              AND grant_row.revoked_at IS NULL
                                       )
                                       OR EXISTS (
                                           SELECT 1
                                             FROM knowledge_space_memberships membership
                                            WHERE membership.space_id = source.space_id
                                              AND membership.user_id = :userId
                                              AND membership.permission = 'READ'
                                              AND membership.revoked_at IS NULL
                                       )
                                   )
                            )
                            OR (
                                :originType = 'KNOWLEDGE_PAGE'
                                AND EXISTS (
                                    SELECT 1
                                      FROM knowledge_pages page
                                      JOIN knowledge_space_memberships membership
                                        ON membership.space_id = page.space_id
                                       AND membership.user_id = :userId
                                       AND membership.permission = 'READ'
                                       AND membership.revoked_at IS NULL
                                     WHERE page.id = :originId
                                )
                            )
                            OR (
                                :originType = 'FILE_METADATA'
                                AND EXISTS (
                                    SELECT 1
                                      FROM file_metadata file
                                      JOIN knowledge_space_memberships membership
                                        ON membership.space_id = file.space_id
                                       AND membership.user_id = :userId
                                       AND membership.permission = 'READ'
                                       AND membership.revoked_at IS NULL
                                     WHERE file.id = :originId
                                )
                            )
                        ) AS allowed
                        """)
                .bind("userId", parsedUserId)
                .bind("originType", originType)
                .bind("originId", originId)
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("allowed", Boolean.class)))
                .one()
                .defaultIfEmpty(false);
    }

    private Mono<SourceRef> requireOwnedSource(String originType, UUID originId, String ownerUsername) {
        if (!hasText(ownerUsername)) {
            return sourceNotFound(originId);
        }
        return resolveSource(originType, originId)
                .filter(source -> source.ownerId().equals(ownerUsername.trim()))
                .switchIfEmpty(sourceNotFound(originId));
    }

    private Mono<SourceRef> resolveSource(String originType, UUID originId) {
        if (originId == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                        SELECT source.source_id, source.owner_id
                          FROM agent_source_legacy_origins origin
                          JOIN agent_sources source ON source.source_id = origin.source_id
                         WHERE origin.origin_type = :originType
                           AND origin.origin_id = :originId
                           AND origin.state IN ('MIGRATED', 'RECONCILED')
                           AND source.deleted_at IS NULL
                        """)
                .bind("originType", originType)
                .bind("originId", originId)
                .map((row, metadata) -> new SourceRef(
                        row.get("source_id", UUID.class),
                        row.get("owner_id", String.class)
                ))
                .one();
    }

    private Mono<IamUserRef> resolveActiveUser(String username) {
        if (!hasText(username)) {
            return Mono.error(new IllegalArgumentException("Username is required."));
        }
        return databaseClient.sql("""
                        SELECT id, username, display_name
                          FROM iam_users
                         WHERE normalized_username = :username
                           AND status = 'ACTIVE'
                        """)
                .bind("username", username.trim().toLowerCase(Locale.ROOT))
                .map((row, metadata) -> new IamUserRef(
                        row.get("id", UUID.class),
                        row.get("username", String.class),
                        row.get("display_name", String.class)
                ))
                .one()
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("User not found.")));
    }

    private Mono<SourceGrantView> loadActiveGrant(UUID sourceId, UUID granteeUserId) {
        return databaseClient.sql("""
                        SELECT grant_row.grantee_user_id,
                               grantee.username,
                               grantee.display_name,
                               grant_row.created_at
                          FROM agent_source_grants grant_row
                          JOIN iam_users grantee ON grantee.id = grant_row.grantee_user_id
                         WHERE grant_row.source_id = :sourceId
                           AND grant_row.grantee_user_id = :granteeUserId
                           AND grant_row.permission = 'READ'
                           AND grant_row.revoked_at IS NULL
                        """)
                .bind("sourceId", sourceId)
                .bind("granteeUserId", granteeUserId)
                .map((row, metadata) -> new SourceGrantView(
                        row.get("grantee_user_id", UUID.class),
                        row.get("username", String.class),
                        row.get("display_name", String.class),
                        row.get("created_at", OffsetDateTime.class)
                ))
                .one();
    }

    private Mono<OwnershipTransferView> executeOwnershipTransfer(
            UUID pageId,
            UUID actorUserId,
            UUID targetUserId
    ) {
        return databaseClient.sql("""
                        SELECT result_status,
                               new_owner_user_id,
                               new_owner_username,
                               new_owner_display_name,
                               result_transferred_at
                          FROM transfer_knowledge_page_source_ownership(
                              :pageId,
                              :actorUserId,
                              :targetUserId
                          )
                        """)
                .bind("pageId", pageId)
                .bind("actorUserId", actorUserId)
                .bind("targetUserId", targetUserId)
                .map((row, metadata) -> new OwnershipTransferResult(
                        row.get("result_status", String.class),
                        row.get("new_owner_user_id", UUID.class),
                        row.get("new_owner_username", String.class),
                        row.get("new_owner_display_name", String.class),
                        row.get("result_transferred_at", OffsetDateTime.class)
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Ownership transfer returned no result."
                )))
                .flatMap(result -> switch (result.status()) {
                    case "TRANSFERRED" -> Mono.just(new OwnershipTransferView(
                            result.ownerUserId(),
                            result.username(),
                            result.displayName(),
                            result.transferredAt()
                    ));
                    case "NOT_FOUND" -> sourceNotFound(pageId);
                    case "TARGET_NOT_FOUND" -> Mono.error(new ResourceNotFoundException("User not found."));
                    case "SELF_TRANSFER" -> Mono.error(new IllegalArgumentException(
                            "Ownership cannot be transferred to the current owner."
                    ));
                    case "TARGET_FILE_CONFLICT" -> Mono.error(new IllegalArgumentException(
                            "The target owner already has a file with this name."
                    ));
                    case "INVALID_REQUEST" -> Mono.error(new IllegalArgumentException(
                            "Page, actor and target are required."
                    ));
                    default -> Mono.error(new IllegalStateException(
                            "Unsupported ownership transfer result."
                    ));
                });
    }

    private UUID parseUserId(String value) {
        UUID parsed = tryParseUserId(value);
        if (parsed == null) {
            throw new IllegalStateException("Authenticated immutable user id is required.");
        }
        return parsed;
    }

    private UUID tryParseUserId(String value) {
        if (!hasText(value)) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private <T> Mono<T> sourceNotFound(UUID originId) {
        return Mono.error(new ResourceNotFoundException("Page not found: " + originId));
    }

    public record SourceGrantView(
            UUID granteeUserId,
            String username,
            String displayName,
            OffsetDateTime grantedAt
    ) {
    }

    public record OwnershipTransferView(
            UUID ownerUserId,
            String username,
            String displayName,
            OffsetDateTime transferredAt
    ) {
    }

    private record OwnershipTransferResult(
            String status,
            UUID ownerUserId,
            String username,
            String displayName,
            OffsetDateTime transferredAt
    ) {
    }

    private record SourceRef(UUID sourceId, String ownerId) {
    }

    private record IamUserRef(UUID userId, String username, String displayName) {
    }
}
