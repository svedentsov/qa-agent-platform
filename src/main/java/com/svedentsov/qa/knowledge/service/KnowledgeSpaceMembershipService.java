package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class KnowledgeSpaceMembershipService {

    private final DatabaseClient databaseClient;
    private final SecurityContextAccessor securityContextAccessor;

    public Flux<SpaceMemberView> listMembers(UUID spaceId) {
        return currentAccess()
                .flatMap(access -> requireManager(spaceId, access).thenReturn(access))
                .flatMapMany(ignored -> databaseClient.sql("""
                                SELECT membership.user_id,
                                       member.username,
                                       member.display_name,
                                       membership.created_at
                                  FROM knowledge_space_memberships membership
                                  JOIN iam_users member ON member.id = membership.user_id
                                 WHERE membership.space_id = :spaceId
                                   AND membership.permission = 'READ'
                                   AND membership.revoked_at IS NULL
                                 ORDER BY lower(member.username), membership.user_id
                                """)
                        .bind("spaceId", spaceId)
                        .map((row, metadata) -> new SpaceMemberView(
                                row.get("user_id", UUID.class),
                                row.get("username", String.class),
                                row.get("display_name", String.class),
                                row.get("created_at", OffsetDateTime.class)
                        ))
                        .all());
    }

    @Transactional
    public Mono<SpaceMemberView> grantRead(UUID spaceId, String targetUsername) {
        return currentAccess()
                .flatMap(access -> requireManager(spaceId, access)
                        .then(resolveActiveUser(targetUsername))
                        .flatMap(target -> {
                            UUID actorId = parseUserId(access.userId());
                            if (actorId.equals(target.userId())) {
                                return Mono.error(new IllegalArgumentException(
                                        "The space manager already has access."
                                ));
                            }
                            return databaseClient.sql("""
                                            INSERT INTO knowledge_space_memberships (
                                                membership_id, space_id, user_id, permission,
                                                granted_by, created_at
                                            ) VALUES (
                                                gen_random_uuid(), :spaceId, :userId, 'READ',
                                                :grantedBy, now()
                                            )
                                            ON CONFLICT (space_id, user_id, permission)
                                                WHERE revoked_at IS NULL
                                            DO NOTHING
                                            """)
                                    .bind("spaceId", spaceId)
                                    .bind("userId", target.userId())
                                    .bind("grantedBy", actorId)
                                    .fetch()
                                    .rowsUpdated()
                                    .then(loadActiveMembership(spaceId, target.userId()));
                        }));
    }

    @Transactional
    public Mono<Void> revokeRead(UUID spaceId, UUID userId) {
        return currentAccess()
                .flatMap(access -> requireManager(spaceId, access)
                        .then(databaseClient.sql("""
                                        UPDATE knowledge_space_memberships
                                           SET revoked_at = now(),
                                               revoked_by = :revokedBy
                                         WHERE space_id = :spaceId
                                           AND user_id = :userId
                                           AND permission = 'READ'
                                           AND revoked_at IS NULL
                                        """)
                                .bind("revokedBy", parseUserId(access.userId()))
                                .bind("spaceId", spaceId)
                                .bind("userId", userId)
                                .fetch()
                                .rowsUpdated()
                                .then()));
    }

    public Mono<Boolean> canRead(UUID spaceId, String userId) {
        UUID parsedUserId = tryParseUserId(userId);
        if (spaceId == null || parsedUserId == null) {
            return Mono.just(false);
        }
        return databaseClient.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM knowledge_space_memberships membership
                             WHERE membership.space_id = :spaceId
                               AND membership.user_id = :userId
                               AND membership.permission = 'READ'
                               AND membership.revoked_at IS NULL
                        ) AS allowed
                        """)
                .bind("spaceId", spaceId)
                .bind("userId", parsedUserId)
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("allowed", Boolean.class)))
                .one()
                .defaultIfEmpty(false);
    }

    private Mono<Void> requireManager(UUID spaceId, Access access) {
        if (spaceId == null || access == null) {
            return spaceNotFound(spaceId);
        }
        return databaseClient.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM knowledge_spaces space
                             WHERE space.id = :spaceId
                               AND (
                                   :admin = TRUE
                                   OR lower(btrim(space.created_by)) = lower(btrim(:username))
                               )
                        ) AS allowed
                        """)
                .bind("spaceId", spaceId)
                .bind("admin", access.admin())
                .bind("username", access.username())
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("allowed", Boolean.class)))
                .one()
                .filter(Boolean::booleanValue)
                .switchIfEmpty(spaceNotFound(spaceId))
                .then();
    }

    private Mono<IamUserRef> resolveActiveUser(String username) {
        if (username == null || username.isBlank()) {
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

    private Mono<SpaceMemberView> loadActiveMembership(UUID spaceId, UUID userId) {
        return databaseClient.sql("""
                        SELECT membership.user_id,
                               member.username,
                               member.display_name,
                               membership.created_at
                          FROM knowledge_space_memberships membership
                          JOIN iam_users member ON member.id = membership.user_id
                         WHERE membership.space_id = :spaceId
                           AND membership.user_id = :userId
                           AND membership.permission = 'READ'
                           AND membership.revoked_at IS NULL
                        """)
                .bind("spaceId", spaceId)
                .bind("userId", userId)
                .map((row, metadata) -> new SpaceMemberView(
                        row.get("user_id", UUID.class),
                        row.get("username", String.class),
                        row.get("display_name", String.class),
                        row.get("created_at", OffsetDateTime.class)
                ))
                .one();
    }

    private Mono<Access> currentAccess() {
        return Mono.zip(
                        securityContextAccessor.getCurrentUsername().filter(this::hasText).map(String::trim),
                        securityContextAccessor.getCurrentUserId().filter(this::hasText).map(String::trim),
                        securityContextAccessor.getCurrentRoles().defaultIfEmpty(List.of())
                )
                .map(tuple -> new Access(tuple.getT1(), tuple.getT2(), hasAdminRole(tuple.getT3())));
    }

    private boolean hasAdminRole(List<String> roles) {
        return roles != null && roles.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .anyMatch(role -> role.equalsIgnoreCase("ADMIN") || role.equalsIgnoreCase("ROLE_ADMIN"));
    }

    private UUID parseUserId(String userId) {
        UUID parsed = tryParseUserId(userId);
        if (parsed == null) {
            throw new IllegalStateException("Authenticated immutable user id is required.");
        }
        return parsed;
    }

    private UUID tryParseUserId(String userId) {
        if (!hasText(userId)) {
            return null;
        }
        try {
            return UUID.fromString(userId.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private <T> Mono<T> spaceNotFound(UUID spaceId) {
        return Mono.error(new ResourceNotFoundException("Space not found: " + spaceId));
    }

    public record SpaceMemberView(
            UUID userId,
            String username,
            String displayName,
            OffsetDateTime grantedAt
    ) {
    }

    private record Access(String username, String userId, boolean admin) {
    }

    private record IamUserRef(UUID userId, String username, String displayName) {
    }
}

