package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentArtifactStoreProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import io.r2dbc.spi.R2dbcException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Synchronous public contract over mandatory PostgreSQL runtime-artifact storage.
 *
 * <p>The existing callers are imperative at this boundary, so the R2DBC operations are joined
 * only from an explicit {@code boundedElastic} boundary. Production callers must not invoke this
 * contract from a Netty or other non-blocking thread; the guard below fails closed if they do.</p>
 *
 * <p>No filesystem path, temporary envelope, file audit log, or filesystem fallback exists here.
 * The artifact payload lives in {@code agent_runtime_artifacts}; audit rows contain metadata only.</p>
 */
@Component
public class AgentRuntimeArtifactStore {

    private static final String SCHEMA_VERSION = "runtime-artifact-v1";
    private static final String DB_LOCATION_PREFIX = "db://agent-runtime-artifacts/";
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };
    private static final String SELECT_COLUMNS = """
            artifact_id, kind, content_hash, original_length, preview, created_at,
            CAST(metadata AS text) AS metadata_json, media_type, schema_version, expires_at, content
            """;
    private static final String SELECT_DESCRIPTOR_COLUMNS = """
            artifact_id, kind, content_hash, original_length, preview, created_at,
            CAST(metadata AS text) AS metadata_json, media_type, schema_version, expires_at
            """;

    private final DatabaseClient databaseClient;
    private final TransactionalOperator transaction;
    private final Duration retention;
    private final Duration databaseTimeout;
    private final ObjectMapper objectMapper;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;
    private final OrchestrationTelemetry telemetry;

    @Autowired
    public AgentRuntimeArtifactStore(
            AgentArtifactStoreProperties properties,
            DatabaseClient databaseClient,
            ReactiveTransactionManager transactionManager,
            ObjectMapper objectMapper,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource,
            OrchestrationTelemetry telemetry
    ) {
        AgentArtifactStoreProperties requiredProperties = Objects.requireNonNull(properties, "properties");
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.transaction = TransactionalOperator.create(
                Objects.requireNonNull(transactionManager, "transactionManager"));
        this.retention = Duration.ofDays(requiredProperties.retentionDays());
        this.databaseTimeout = Duration.ofSeconds(requiredProperties.databaseTimeoutSeconds());
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
        this.telemetry = Objects.requireNonNull(telemetry, "telemetry");
    }

    public AgentRuntimeArtifact store(String kind, String content, String preview, Map<String, Object> metadata) {
        requireBlockingBoundary();
        return telemetry.observeSupplier(
                OrchestrationTelemetry.Operation.ARTIFACT_WRITE,
                metadata == null ? null : String.valueOf(metadata.getOrDefault("traceId", "")),
                () -> doStore(kind, content, preview, metadata)
        );
    }

    private AgentRuntimeArtifact doStore(
            String kind,
            String content,
            String preview,
            Map<String, Object> metadata
    ) {
        String safeContent = content == null ? "" : content;
        String artifactId = "runtime-artifact-v2-" + idSource.next("runtime-artifact");
        Instant createdAt = timeSource.now();
        Instant expiresAt = createdAt.plus(retention);
        AgentRuntimeArtifact descriptor = new AgentRuntimeArtifact(
                artifactId,
                kind,
                sha256(safeContent),
                safeContent.length(),
                preview == null ? "" : preview,
                createdAt,
                metadata,
                "text/plain; charset=UTF-8",
                SCHEMA_VERSION,
                location(artifactId),
                expiresAt,
                AgentRuntimeArtifactResolutionStatus.RESOLVED
        );
        String metadataJson = json(descriptor.metadata());
        Mono<AgentRuntimeArtifact> write = insert(descriptor, safeContent, metadataJson)
                .switchIfEmpty(Mono.error(new AgentRuntimeArtifactPersistenceException(
                        "artifact insert returned no row")))
                .map(stored -> {
                    AgentRuntimeArtifactContent verified = resolveStored(
                            stored, ScopeVerification.internalVerification());
                    if (!verified.resolved() || !safeContent.equals(verified.content())) {
                        throw new AgentRuntimeArtifactPersistenceException(
                                "database checksum round trip failed for " + artifactId);
                    }
                    return verified.artifact();
                });
        return await(transaction.transactional(write), "cannot persist " + artifactId);
    }

    public AgentRuntimeArtifact find(String artifactId) {
        requireBlockingBoundary();
        AgentRuntimeArtifactContent resolution = resolveInternal(artifactId);
        return resolution.resolved() ? resolution.artifact() : null;
    }

    /**
     * Loads only the database descriptor for public authorization.  The content column is not
     * copied into the returned value, so an API caller cannot receive payload before its trusted
     * resource scope has been checked.
     */
    public AgentRuntimeArtifactContent inspect(String artifactId) {
        requireBlockingBoundary();
        if (artifactId == null || artifactId.isBlank()) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.NOT_FOUND);
        }
        if (artifactId.startsWith("runtime-artifact-") && !artifactId.startsWith("runtime-artifact-v2-")) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.UNRESOLVABLE_LEGACY_REFERENCE);
        }
        if (!artifactId.matches("[A-Za-z0-9._-]+")) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.NOT_FOUND);
        }
        Mono<AgentRuntimeArtifactContent> inspection = loadDescriptor(artifactId)
                .map(this::descriptorResolution)
                .defaultIfEmpty(unresolved(AgentRuntimeArtifactResolutionStatus.NOT_FOUND));
        return await(inspection, "artifact metadata inspection failed");
    }

    public AgentRuntimeArtifactContent resolve(
            String artifactId,
            String tenantId,
            String projectId,
            String sessionId
    ) {
        requireBlockingBoundary();
        if (artifactId == null || artifactId.isBlank()) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.NOT_FOUND);
        }
        if (artifactId.startsWith("runtime-artifact-") && !artifactId.startsWith("runtime-artifact-v2-")) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.UNRESOLVABLE_LEGACY_REFERENCE);
        }
        if (!artifactId.matches("[A-Za-z0-9._-]+")) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.NOT_FOUND);
        }
        return resolveLoaded(load(artifactId), ScopeVerification.publicRequest(
                tenantId, projectId, sessionId));
    }

    private AgentRuntimeArtifactContent resolveInternal(String artifactId) {
        if (artifactId == null || artifactId.isBlank()) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.NOT_FOUND);
        }
        if (artifactId.startsWith("runtime-artifact-") && !artifactId.startsWith("runtime-artifact-v2-")) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.UNRESOLVABLE_LEGACY_REFERENCE);
        }
        if (!artifactId.matches("[A-Za-z0-9._-]+")) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.NOT_FOUND);
        }
        return resolveLoaded(load(artifactId), ScopeVerification.internalVerification());
    }

    public int deleteExpired(Instant now, String actor) {
        requireBlockingBoundary();
        Instant effectiveNow = now == null ? timeSource.now() : now;
        Mono<List<String>> delete = databaseClient.sql("""
                        DELETE FROM agent_runtime_artifacts
                        WHERE expires_at <= :now
                        RETURNING artifact_id
                        """)
                .bind("now", effectiveNow)
                .map((row, metadata) -> row.get("artifact_id", String.class))
                .all()
                .concatMap(artifactId -> appendAudit(
                        artifactId,
                        "DELETE_EXPIRED",
                        AgentRuntimeArtifactResolutionStatus.EXPIRED.name(),
                        true,
                        "ARTIFACT_EXPIRED",
                        "Deleted after retention expiry.",
                        null,
                        actor
                ).thenReturn(artifactId))
                .collectList();
        return await(transaction.transactional(delete), "retention delete failed").size();
    }

    public List<AgentRuntimeArtifactIntegrityEntry> auditInventory(String actor) {
        requireBlockingBoundary();
        Mono<List<AgentRuntimeArtifactIntegrityEntry>> audit = loadAll()
                .map(this::classify)
                .concatMap(entry -> appendAudit(
                        entry.artifactId(),
                        "INTEGRITY_CLASSIFIED",
                        entry.status().name(),
                        entry.excludedFromEvidence(),
                        entry.reasonCode(),
                        entry.remediation(),
                        entry.snapshotHash(),
                        actor
                ).thenReturn(entry))
                .collectList();
        return await(transaction.transactional(audit), "artifact integrity audit failed");
    }

    private Mono<StoredArtifact> insert(
            AgentRuntimeArtifact descriptor,
            String content,
            String metadataJson
    ) {
        return databaseClient.sql("""
                        INSERT INTO agent_runtime_artifacts (
                            artifact_id, kind, content_hash, original_length, preview,
                            created_at, metadata, media_type, schema_version, expires_at, content
                        ) VALUES (
                            :artifactId, :kind, :contentHash, :originalLength, :preview,
                            :createdAt, CAST(:metadata AS jsonb), :mediaType, :schemaVersion,
                            :expiresAt, :content
                        )
                        RETURNING """ + " " + SELECT_COLUMNS)
                .bind("artifactId", descriptor.artifactId())
                .bind("kind", descriptor.kind())
                .bind("contentHash", descriptor.contentHash())
                .bind("originalLength", descriptor.originalLength())
                .bind("preview", descriptor.preview())
                .bind("createdAt", descriptor.createdAt())
                .bind("metadata", metadataJson)
                .bind("mediaType", descriptor.mediaType())
                .bind("schemaVersion", descriptor.schemaVersion())
                .bind("expiresAt", descriptor.expiresAt())
                .bind("content", content)
                .map((row, metadata) -> map(row))
                .one();
    }

    private Mono<StoredArtifact> load(String artifactId) {
        return databaseClient.sql("""
                        SELECT """ + " " + SELECT_COLUMNS + """
                        FROM agent_runtime_artifacts
                        WHERE artifact_id = :artifactId
                        """)
                .bind("artifactId", artifactId)
                .map((row, metadata) -> map(row))
                .one();
    }

    private Mono<StoredArtifact> loadDescriptor(String artifactId) {
        return databaseClient.sql("""
                        SELECT """ + " " + SELECT_DESCRIPTOR_COLUMNS + """
                        FROM agent_runtime_artifacts
                        WHERE artifact_id = :artifactId
                        """)
                .bind("artifactId", artifactId)
                .map((row, metadata) -> map(row, false))
                .one();
    }

    private Flux<StoredArtifact> loadAll() {
        return databaseClient.sql("""
                        SELECT """ + " " + SELECT_COLUMNS + """
                        FROM agent_runtime_artifacts
                        ORDER BY artifact_id
                        """)
                .map((row, metadata) -> map(row))
                .all();
    }

    private Mono<Void> appendAudit(
            String artifactId,
            String action,
            String status,
            boolean excludedFromEvidence,
            String reasonCode,
            String remediation,
            String snapshotHash,
            String actor
    ) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        INSERT INTO agent_runtime_artifact_audits (
                            artifact_id, action, status, excluded_from_evidence,
                            reason_code, remediation, snapshot_hash, actor
                        ) VALUES (
                            :artifactId, :action, :status, :excludedFromEvidence,
                            :reasonCode, :remediation, :snapshotHash, :actor
                        )
                        """)
                .bind("artifactId", artifactId)
                .bind("action", action)
                .bind("status", status)
                .bind("excludedFromEvidence", excludedFromEvidence)
                .bind("reasonCode", reasonCode)
                .bind("remediation", remediation)
                .bind("actor", safeActor(actor));
        spec = snapshotHash == null
                ? spec.bindNull("snapshotHash", String.class)
                : spec.bind("snapshotHash", snapshotHash);
        return spec.fetch().rowsUpdated()
                .flatMap(rows -> rows == 1L
                        ? Mono.empty()
                        : Mono.error(new AgentRuntimeArtifactPersistenceException(
                                "artifact audit row was not persisted")));
    }

    private StoredArtifact map(io.r2dbc.spi.Row row) {
        return map(row, true);
    }

    private StoredArtifact map(io.r2dbc.spi.Row row, boolean contentRequired) {
        Integer originalLength = row.get("original_length", Integer.class);
        Instant createdAt = row.get("created_at", Instant.class);
        Instant expiresAt = row.get("expires_at", Instant.class);
        String metadataJson = row.get("metadata_json", String.class);
        String content = contentRequired ? row.get("content", String.class) : "";
        if (originalLength == null || createdAt == null || expiresAt == null
                || metadataJson == null || (contentRequired && content == null)) {
            throw new AgentRuntimeArtifactPersistenceException("artifact row is incomplete");
        }
        return new StoredArtifact(
                row.get("artifact_id", String.class),
                row.get("kind", String.class),
                row.get("content_hash", String.class),
                originalLength,
                row.get("preview", String.class),
                createdAt,
                readMetadata(metadataJson),
                row.get("media_type", String.class),
                row.get("schema_version", String.class),
                expiresAt,
                content,
                metadataJson
        );
    }

    private AgentRuntimeArtifactContent resolveLoaded(
            Mono<StoredArtifact> stored,
            ScopeVerification verification
    ) {
        Mono<AgentRuntimeArtifactContent> resolution = stored
                .map(row -> resolveStored(row, verification))
                .defaultIfEmpty(unresolved(AgentRuntimeArtifactResolutionStatus.NOT_FOUND));
        return await(resolution, "artifact resolution failed");
    }

    private AgentRuntimeArtifactContent descriptorResolution(StoredArtifact stored) {
        AgentRuntimeArtifact artifact = stored.descriptor();
        if (artifact.expiresAt().isBefore(timeSource.now())) {
            return new AgentRuntimeArtifactContent(AgentRuntimeArtifactResolutionStatus.EXPIRED, artifact, "");
        }
        return new AgentRuntimeArtifactContent(AgentRuntimeArtifactResolutionStatus.RESOLVED, artifact, "");
    }

    private AgentRuntimeArtifactContent resolveStored(
            StoredArtifact stored,
            ScopeVerification verification
    ) {
        AgentRuntimeArtifact artifact = stored.descriptor();
        if (artifact.expiresAt().isBefore(timeSource.now())) {
            return new AgentRuntimeArtifactContent(AgentRuntimeArtifactResolutionStatus.EXPIRED, artifact, "");
        }
        if (!scopeAllowed(artifact.metadata(), verification)) {
            return new AgentRuntimeArtifactContent(AgentRuntimeArtifactResolutionStatus.ACCESS_DENIED, artifact, "");
        }
        if (!artifact.contentHash().equals(sha256(stored.content()))
                || artifact.originalLength() != stored.content().length()) {
            return new AgentRuntimeArtifactContent(
                    AgentRuntimeArtifactResolutionStatus.CHECKSUM_MISMATCH, artifact, "");
        }
        return new AgentRuntimeArtifactContent(
                AgentRuntimeArtifactResolutionStatus.RESOLVED, artifact, stored.content());
    }

    private AgentRuntimeArtifactIntegrityEntry classify(StoredArtifact stored) {
        AgentRuntimeArtifactContent resolution;
        try {
            resolution = resolveStored(stored, ScopeVerification.internalVerification());
        } catch (RuntimeException error) {
            resolution = new AgentRuntimeArtifactContent(
                    AgentRuntimeArtifactResolutionStatus.CHECKSUM_MISMATCH,
                    stored.descriptor(),
                    ""
            );
        }
        AgentRuntimeArtifactResolutionStatus status = resolution.status();
        boolean excluded = status != AgentRuntimeArtifactResolutionStatus.RESOLVED;
        String reason = switch (status) {
            case RESOLVED -> "CHECKSUM_AND_DATABASE_ROW_VERIFIED";
            case EXPIRED -> "ARTIFACT_EXPIRED";
            case CHECKSUM_MISMATCH -> "ARTIFACT_CORRUPT";
            case ACCESS_DENIED -> "ARTIFACT_SCOPE_UNVERIFIED";
            case UNRESOLVABLE_LEGACY_REFERENCE -> "LEGACY_PAYLOAD_MISSING";
            case NOT_FOUND -> "ARTIFACT_NOT_FOUND";
        };
        String remediation = excluded
                ? "Exclude from evidence; investigate the database row and trusted provenance."
                : "No remediation required.";
        return new AgentRuntimeArtifactIntegrityEntry(
                stored.artifactId(), status, excluded, reason, remediation, snapshotHash(stored));
    }

    private boolean scopeAllowed(Map<String, Object> metadata, ScopeVerification verification) {
        if (verification.internal()) {
            return true;
        }
        return coordinateAllowed(metadata.get("tenantId"), verification.tenantId())
                && coordinateAllowed(metadata.get("projectId"), verification.projectId())
                && coordinateAllowed(metadata.get("sessionId"), verification.sessionId());
    }

    private boolean coordinateAllowed(Object stored, String requested) {
        if (stored == null || String.valueOf(stored).isBlank()) {
            return true;
        }
        return String.valueOf(stored).equals(requested);
    }

    private String snapshotHash(StoredArtifact stored) {
        return sha256(String.join("\u0000",
                stored.artifactId(), stored.kind(), stored.contentHash(),
                String.valueOf(stored.originalLength()), stored.preview(),
                stored.createdAt().toString(), stored.metadataJson(), stored.mediaType(),
                stored.schemaVersion(), stored.expiresAt().toString(), stored.content()));
    }

    private Map<String, Object> readMetadata(String json) {
        try {
            Map<String, Object> metadata = objectMapper.readValue(json, MAP_TYPE);
            return metadata == null ? Map.of() : metadata;
        } catch (JsonProcessingException error) {
            throw new AgentRuntimeArtifactPersistenceException("ARTIFACT_METADATA_INVALID_JSON");
        }
    }

    private String json(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException error) {
            throw new AgentRuntimeArtifactPersistenceException("ARTIFACT_METADATA_SERIALIZATION_FAILED");
        }
    }

    private String location(String artifactId) {
        return DB_LOCATION_PREFIX + artifactId;
    }

    private String safeActor(String actor) {
        return actor == null || actor.isBlank()
                ? "artifact-runtime-store"
                : AgentRuntimeRedactor.redactText(actor);
    }

    private void requireBlockingBoundary() {
        if (Schedulers.isInNonBlockingThread()) {
            throw new AgentRuntimeArtifactPersistenceException(
                    "synchronous PostgreSQL artifact access requires boundedElastic");
        }
    }

    private <T> T await(Mono<T> operation, String message) {
        try {
            return operation.block(databaseTimeout);
        } catch (AgentRuntimeArtifactPersistenceException error) {
            throw error;
        } catch (RuntimeException error) {
            // Database diagnostics can contain rejected payload values; expose only stable metadata.
            throw new AgentRuntimeArtifactPersistenceException(
                    message + " [" + safeFailureMetadata(error) + "]");
        }
    }

    private String safeFailureMetadata(Throwable error) {
        String exceptionClass = error == null ? "unknown" : error.getClass().getName();
        String sqlState = "none";
        int vendorCode = 0;
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof R2dbcException r2dbcException) {
                sqlState = r2dbcException.getSqlState() == null
                        ? "none" : r2dbcException.getSqlState();
                vendorCode = r2dbcException.getErrorCode();
                break;
            }
        }
        return "exceptionClass=" + exceptionClass
                + ",sqlState=" + sqlState
                + ",vendorCode=" + vendorCode;
    }

    private AgentRuntimeArtifactContent unresolved(AgentRuntimeArtifactResolutionStatus status) {
        return new AgentRuntimeArtifactContent(status, null, "");
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    private record ScopeVerification(
            boolean internal,
            String tenantId,
            String projectId,
            String sessionId
    ) {
        private static ScopeVerification internalVerification() {
            return new ScopeVerification(true, null, null, null);
        }

        private static ScopeVerification publicRequest(
                String tenantId,
                String projectId,
                String sessionId
        ) {
            return new ScopeVerification(false, tenantId, projectId, sessionId);
        }
    }

    private record StoredArtifact(
            String artifactId,
            String kind,
            String contentHash,
            int originalLength,
            String preview,
            Instant createdAt,
            Map<String, Object> metadata,
            String mediaType,
            String schemaVersion,
            Instant expiresAt,
            String content,
            String metadataJson
    ) {
        private AgentRuntimeArtifact descriptor() {
            return new AgentRuntimeArtifact(
                    artifactId, kind, contentHash, originalLength, preview, createdAt, metadata,
                    mediaType, schemaVersion, DB_LOCATION_PREFIX + artifactId, expiresAt,
                    AgentRuntimeArtifactResolutionStatus.RESOLVED
            );
        }
    }
}
