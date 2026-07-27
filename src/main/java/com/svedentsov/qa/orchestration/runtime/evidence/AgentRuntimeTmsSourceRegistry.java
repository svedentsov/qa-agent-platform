package com.svedentsov.qa.orchestration.runtime.evidence;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.tms.api.dto.TestCaseResponse;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Registers an authorized TMS test-case snapshot as an immutable Source Registry version.
 *
 * <p>The mutable TMS row is never trusted as durable evidence by itself. The exact canonical
 * bytes read by the adapter are copied into the append-only snapshot table, hashed, and pinned
 * to the Source Registry before a handle can cross the evidence boundary.</p>
 */
@Service
public class AgentRuntimeTmsSourceRegistry {

    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final String MIME_TYPE = "application/vnd.qa-platform.tms-test-case+json";

    private final DatabaseClient database;
    private final SecurityContextAccessor identities;
    private final ObjectMapper canonicalMapper;

    public AgentRuntimeTmsSourceRegistry(
            DatabaseClient database,
            SecurityContextAccessor identities,
            ObjectMapper objectMapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.identities = Objects.requireNonNull(identities, "identities");
        this.canonicalMapper = Objects.requireNonNull(objectMapper, "objectMapper")
                .copy()
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }

    @Transactional
    public Mono<AuthorizedSource> authorizeAndRegister(TestCaseResponse testCase) {
        return Mono.defer(() -> {
            TmsSnapshot snapshot = snapshot(testCase);
            return identities.getCurrentTrustedIdentity()
                    .switchIfEmpty(Mono.error(new AccessDeniedException(
                            "Authenticated TMS evidence reader is required"
                    )))
                    .flatMap(identity -> {
                        requireAuthorized(identity, snapshot);
                        return insertSource(snapshot)
                                .then(lockAndValidateSource(snapshot))
                                .then(refreshSourceProjection(snapshot))
                                .then(insertVersion(snapshot))
                                .then(insertSnapshot(snapshot))
                                .then(loadAndValidateSnapshot(snapshot))
                                .flatMap(handle -> selectCurrentVersion(snapshot).thenReturn(handle));
                    });
        });
    }

    private Mono<Void> insertSource(TmsSnapshot snapshot) {
        return database.sql("""
                        INSERT INTO agent_sources (
                            source_id, owner_id, project_id, access_scope,
                            display_name, normalized_name, aliases,
                            created_at, updated_at
                        ) VALUES (
                            :sourceId, :ownerId, :projectId, 'OWNER',
                            :displayName, :normalizedName,
                            jsonb_build_array(:sourceUri, :webPath),
                            now(), now()
                        )
                        ON CONFLICT (source_id) DO NOTHING
                        """)
                .bind("sourceId", snapshot.sourceId())
                .bind("ownerId", snapshot.ownerId())
                .bind("projectId", snapshot.projectId())
                .bind("displayName", snapshot.displayName())
                .bind("normalizedName", snapshot.normalizedName())
                .bind("sourceUri", snapshot.sourceUri())
                .bind("webPath", snapshot.webPath())
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> lockAndValidateSource(TmsSnapshot snapshot) {
        return database.sql("""
                        SELECT owner_id, project_id, deleted_at
                          FROM agent_sources
                         WHERE source_id = :sourceId
                         FOR UPDATE
                        """)
                .bind("sourceId", snapshot.sourceId())
                .map((row, metadata) -> new SourceAuthority(
                        row.get("owner_id", String.class),
                        row.get("project_id", UUID.class),
                        row.get("deleted_at", OffsetDateTime.class)
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "TMS source registration returned no source"
                )))
                .flatMap(authority -> {
                    if (!Objects.equals(snapshot.ownerId(), authority.ownerId())
                            || !Objects.equals(snapshot.projectId(), authority.projectId())
                            || authority.deletedAt() != null) {
                        return Mono.error(new IllegalStateException(
                                "TMS source identity collides with a different Source Registry authority"
                        ));
                    }
                    return Mono.empty();
                });
    }

    private Mono<Void> refreshSourceProjection(TmsSnapshot snapshot) {
        return database.sql("""
                        UPDATE agent_sources
                           SET display_name = :displayName,
                               normalized_name = :normalizedName,
                               aliases = jsonb_build_array(:sourceUri, :webPath),
                               updated_at = now()
                         WHERE source_id = :sourceId
                           AND owner_id = :ownerId
                           AND project_id = :projectId
                           AND access_scope = 'OWNER'
                           AND deleted_at IS NULL
                        """)
                .bind("displayName", snapshot.displayName())
                .bind("normalizedName", snapshot.normalizedName())
                .bind("sourceUri", snapshot.sourceUri())
                .bind("webPath", snapshot.webPath())
                .bind("sourceId", snapshot.sourceId())
                .bind("ownerId", snapshot.ownerId())
                .bind("projectId", snapshot.projectId())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "TMS source authority changed during registration"
                        )));
    }

    private Mono<Void> insertVersion(TmsSnapshot snapshot) {
        return database.sql("""
                        WITH next_version AS (
                            SELECT COALESCE(MAX(version_number), 0) + 1 AS version_number
                              FROM agent_source_versions
                             WHERE source_id = :sourceId
                        )
                        INSERT INTO agent_source_versions (
                            version_id, source_id, version_number,
                            content_hash, content_hash_algorithm,
                            storage_uri, mime_type, content_size_bytes,
                            status, created_at, updated_at, ready_at
                        )
                        SELECT
                            :versionId, :sourceId, next_version.version_number,
                            :contentHash, 'SHA-256',
                            :storageUri, :mimeType, :contentSize,
                            'READY', now(), now(), now()
                          FROM next_version
                        ON CONFLICT (version_id) DO NOTHING
                        """)
                .bind("versionId", snapshot.versionId())
                .bind("sourceId", snapshot.sourceId())
                .bind("contentHash", snapshot.contentHash())
                .bind("storageUri", snapshot.storageUri())
                .bind("mimeType", MIME_TYPE)
                .bind("contentSize", snapshot.contentSize())
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> insertSnapshot(TmsSnapshot snapshot) {
        return database.sql("""
                        INSERT INTO agent_tms_source_snapshots (
                            source_id, version_id, test_case_id,
                            canonical_payload, content_hash, created_at
                        ) VALUES (
                            :sourceId, :versionId, :testCaseId,
                            :canonicalPayload, :contentHash, now()
                        )
                        ON CONFLICT (source_id, version_id) DO NOTHING
                        """)
                .bind("sourceId", snapshot.sourceId())
                .bind("versionId", snapshot.versionId())
                .bind("testCaseId", snapshot.testCaseId())
                .bind("canonicalPayload", snapshot.canonicalPayload())
                .bind("contentHash", snapshot.contentHash())
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<AuthorizedSource> loadAndValidateSnapshot(TmsSnapshot snapshot) {
        return database.sql("""
                        SELECT source.owner_id,
                               source.project_id,
                               source.display_name,
                               version.content_hash,
                               version.status,
                               stored.test_case_id,
                               stored.canonical_payload,
                               stored.content_hash AS snapshot_hash
                          FROM agent_sources source
                          JOIN agent_source_versions version
                            ON version.source_id = source.source_id
                           AND version.version_id = :versionId
                          JOIN agent_tms_source_snapshots stored
                            ON stored.source_id = version.source_id
                           AND stored.version_id = version.version_id
                         WHERE source.source_id = :sourceId
                           AND source.deleted_at IS NULL
                        """)
                .bind("versionId", snapshot.versionId())
                .bind("sourceId", snapshot.sourceId())
                .map((row, metadata) -> new PersistedSnapshot(
                        row.get("owner_id", String.class),
                        row.get("project_id", UUID.class),
                        row.get("display_name", String.class),
                        row.get("content_hash", String.class),
                        row.get("status", String.class),
                        row.get("test_case_id", UUID.class),
                        row.get("canonical_payload", String.class),
                        row.get("snapshot_hash", String.class)
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "TMS source snapshot was not durably registered"
                )))
                .map(stored -> {
                    if (!Objects.equals(snapshot.ownerId(), stored.ownerId())
                            || !Objects.equals(snapshot.projectId(), stored.projectId())
                            || !Objects.equals(snapshot.displayName(), stored.displayName())
                            || !Objects.equals(snapshot.contentHash(), stored.versionHash())
                            || !Objects.equals(snapshot.contentHash(), stored.snapshotHash())
                            || !Objects.equals(snapshot.testCaseId(), stored.testCaseId())
                            || !Objects.equals(snapshot.canonicalPayload(), stored.canonicalPayload())
                            || !"READY".equals(stored.status())
                            || !SHA_256.matcher(stored.versionHash()).matches()) {
                        throw new IllegalStateException(
                                "Persisted TMS source snapshot does not match the authorized read"
                        );
                    }
                    return (AuthorizedSource) new TmsAuthorizedSource(
                            snapshot.sourceId(),
                            snapshot.versionId(),
                            snapshot.displayName(),
                            List.of(snapshot.sourceUri(), snapshot.webPath()),
                            snapshot.contentHash()
                    );
                });
    }

    private Mono<Void> selectCurrentVersion(TmsSnapshot snapshot) {
        return database.sql("""
                        UPDATE agent_sources
                           SET current_version_id = :versionId,
                               updated_at = now()
                         WHERE source_id = :sourceId
                           AND owner_id = :ownerId
                           AND project_id = :projectId
                           AND deleted_at IS NULL
                        """)
                .bind("versionId", snapshot.versionId())
                .bind("sourceId", snapshot.sourceId())
                .bind("ownerId", snapshot.ownerId())
                .bind("projectId", snapshot.projectId())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "TMS source current version could not be selected"
                        )));
    }

    private TmsSnapshot snapshot(TestCaseResponse testCase) {
        TestCaseResponse value = Objects.requireNonNull(testCase, "testCase");
        UUID testCaseId = Objects.requireNonNull(value.id(), "testCase.id");
        UUID projectId = Objects.requireNonNull(value.projectId(), "testCase.projectId");
        String ownerId = requireText(value.createdBy(), "testCase.createdBy");
        String displayName = hasText(value.title())
                ? value.title().trim()
                : "TMS test case " + testCaseId;
        String canonicalPayload;
        try {
            canonicalPayload = canonicalMapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalArgumentException("TMS test case could not be canonically serialized", error);
        }
        if (!hasText(canonicalPayload)) {
            throw new IllegalArgumentException("TMS canonical payload must not be blank");
        }
        String contentHash = sha256(canonicalPayload);
        UUID sourceId = namespacedUuid("qa-platform:tms-test-case:source:" + testCaseId);
        UUID versionId = namespacedUuid(
                "qa-platform:tms-test-case:version:" + testCaseId + ":" + contentHash
        );
        String sourceUri = "tms:test-case:" + testCaseId;
        String webPath = "/tms/" + testCaseId + "/edit";
        String storageUri = "tms-snapshot://test-case/" + testCaseId + "/versions/" + versionId;
        return new TmsSnapshot(
                testCaseId,
                projectId,
                ownerId,
                sourceId,
                versionId,
                displayName,
                displayName.toLowerCase(Locale.ROOT),
                sourceUri,
                webPath,
                storageUri,
                canonicalPayload,
                contentHash,
                canonicalPayload.getBytes(StandardCharsets.UTF_8).length
        );
    }

    private void requireAuthorized(RequestIdentity identity, TmsSnapshot snapshot) {
        RequestIdentity current = Objects.requireNonNull(identity, "identity");
        boolean owner = samePrincipal(snapshot.ownerId(), current.userId())
                || samePrincipal(snapshot.ownerId(), current.username());
        boolean projectMember = current.projectIds().stream()
                .anyMatch(projectId -> sameUuid(snapshot.projectId(), projectId));
        if (!owner && !projectMember) {
            throw new AccessDeniedException(
                    "The current user cannot register this TMS test case as evidence"
            );
        }
    }

    private static boolean samePrincipal(String expected, String actual) {
        return hasText(expected) && hasText(actual) && expected.equals(actual.trim());
    }

    private static boolean sameUuid(UUID expected, String actual) {
        if (expected == null || !hasText(actual)) {
            return false;
        }
        try {
            return expected.equals(UUID.fromString(actual.trim()));
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private static UUID namespacedUuid(String value) {
        return UUID.nameUUIDFromBytes(requireText(value, "uuid material")
                .getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().formatHex(
                    digest.digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static String requireText(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record TmsSnapshot(
            UUID testCaseId,
            UUID projectId,
            String ownerId,
            UUID sourceId,
            UUID versionId,
            String displayName,
            String normalizedName,
            String sourceUri,
            String webPath,
            String storageUri,
            String canonicalPayload,
            String contentHash,
            long contentSize
    ) {
    }

    private record SourceAuthority(
            String ownerId,
            UUID projectId,
            OffsetDateTime deletedAt
    ) {
    }

    private record PersistedSnapshot(
            String ownerId,
            UUID projectId,
            String displayName,
            String versionHash,
            String status,
            UUID testCaseId,
            String canonicalPayload,
            String snapshotHash
    ) {
    }

    private record TmsAuthorizedSource(
            UUID sourceId,
            UUID versionId,
            String displayName,
            List<String> aliases,
            String contentHash
    ) implements AuthorizedSource {

        private TmsAuthorizedSource {
            sourceId = Objects.requireNonNull(sourceId, "sourceId");
            versionId = Objects.requireNonNull(versionId, "versionId");
            displayName = requireText(displayName, "displayName");
            aliases = List.copyOf(aliases == null ? List.of() : aliases);
            contentHash = requireText(contentHash, "contentHash").toLowerCase(Locale.ROOT);
            if (!SHA_256.matcher(contentHash).matches()) {
                throw new IllegalArgumentException("contentHash must be a SHA-256 hash");
            }
        }

        @Override
        public boolean ready() {
            return true;
        }
    }
}
