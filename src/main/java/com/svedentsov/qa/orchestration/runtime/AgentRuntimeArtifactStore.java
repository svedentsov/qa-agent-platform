package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import com.svedentsov.qa.orchestration.config.AgentArtifactStoreProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Durable artifact envelope store. Metadata and payload are written in one file
 * and published with an atomic rename; a successful write is returned only after
 * checksum-verified round trip.
 */
@Component
public class AgentRuntimeArtifactStore {

    private static final String SCHEMA_VERSION = "runtime-artifact-v1";
    private static final String FILE_SUFFIX = ".artifact.json";
    private static final String INTERNAL_SCOPE = "__INTERNAL_ARTIFACT_VERIFICATION__";
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };

    private final Path root;
    private final Duration retention;
    private final ObjectMapper objectMapper;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;
    private final OrchestrationTelemetry telemetry;

    public AgentRuntimeArtifactStore() {
        this(configuredRoot(),
                Duration.ofDays(30), new ObjectMapper().findAndRegisterModules(),
                new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource(), OrchestrationTelemetry.noop());
    }

    private static Path configuredRoot() {
        String configured = System.getProperty("app.agent-workflow.artifact-store.path");
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("APP_AGENT_WORKFLOW_ARTIFACT_STORE_PATH");
        }
        AgentArtifactStoreProperties properties = new AgentArtifactStoreProperties(
                configured, 30, "0 23 4 * * *");
        return Path.of(properties.path()).toAbsolutePath().normalize();
    }

    @Autowired
    public AgentRuntimeArtifactStore(
            AgentArtifactStoreProperties properties,
            ObjectMapper objectMapper,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource,
            OrchestrationTelemetry telemetry
    ) {
        this(resolveRoot(properties), Duration.ofDays(properties.retentionDays()), objectMapper, timeSource, idSource, telemetry);
    }

    private static Path resolveRoot(AgentArtifactStoreProperties properties) {
        if (properties == null || properties.path().isBlank()) {
            throw new AgentRuntimeArtifactPersistenceException(
                    "durable artifact storage path is not configured");
        }
        return Path.of(properties.path()).toAbsolutePath().normalize();
    }

    AgentRuntimeArtifactStore(Path root, Duration retention, ObjectMapper objectMapper) {
        this(root, retention, objectMapper, new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    public AgentRuntimeArtifactStore(
            Path root,
            Duration retention,
            ObjectMapper objectMapper,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this(root, retention, objectMapper, timeSource, idSource, OrchestrationTelemetry.noop());
    }

    public AgentRuntimeArtifactStore(
            Path root,
            Duration retention,
            ObjectMapper objectMapper,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource,
            OrchestrationTelemetry telemetry
    ) {
        this.root = root.toAbsolutePath().normalize();
        this.retention = retention == null || retention.isNegative() || retention.isZero()
                ? Duration.ofDays(30) : retention;
        this.objectMapper = objectMapper == null ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        this.timeSource = timeSource;
        this.idSource = idSource;
        this.telemetry = telemetry == null ? OrchestrationTelemetry.noop() : telemetry;
        ensureRoot();
    }

    public AgentRuntimeArtifact store(String kind, String content, String preview, Map<String, Object> metadata) {
        return telemetry.observeSupplier(
                OrchestrationTelemetry.Operation.ARTIFACT_WRITE,
                metadata == null ? null : String.valueOf(metadata.getOrDefault("traceId", "")),
                () -> doStore(kind, content, preview, metadata)
        );
    }

    private AgentRuntimeArtifact doStore(String kind, String content, String preview, Map<String, Object> metadata) {
        String safeContent = content == null ? "" : content;
        String artifactId = "runtime-artifact-v2-" + idSource.next("runtime-artifact");
        Instant createdAt = timeSource.now();
        Instant expiresAt = createdAt.plus(retention);
        String hash = sha256(safeContent);
        Path target = target(artifactId);
        AgentRuntimeArtifact descriptor = new AgentRuntimeArtifact(
                artifactId,
                kind,
                hash,
                safeContent.length(),
                preview == null ? "" : preview,
                createdAt,
                metadata,
                "text/plain; charset=UTF-8",
                SCHEMA_VERSION,
                target.toString(),
                expiresAt,
                AgentRuntimeArtifactResolutionStatus.RESOLVED
        );
        Map<String, Object> envelope = envelope(descriptor, safeContent);
        Path temporary = root.resolve("." + artifactId + "." + idSource.next("runtime-artifact-temp") + ".tmp");
        try {
            Files.writeString(temporary, objectMapper.writeValueAsString(envelope), StandardCharsets.UTF_8);
            moveAtomically(temporary, target);
            AgentRuntimeArtifactContent verified = resolve(artifactId, INTERNAL_SCOPE, INTERNAL_SCOPE, INTERNAL_SCOPE);
            if (!verified.resolved() || !safeContent.equals(verified.content())) {
                throw new AgentRuntimeArtifactPersistenceException("checksum round trip failed for " + artifactId);
            }
            return verified.artifact();
        } catch (AgentRuntimeArtifactPersistenceException error) {
            throw error;
        } catch (Exception error) {
            tryDelete(temporary);
            throw new AgentRuntimeArtifactPersistenceException("cannot persist " + artifactId, error);
        }
    }

    public AgentRuntimeArtifact find(String artifactId) {
        AgentRuntimeArtifactContent resolution = resolve(artifactId, INTERNAL_SCOPE, INTERNAL_SCOPE, INTERNAL_SCOPE);
        return resolution.resolved() ? resolution.artifact() : null;
    }

    public AgentRuntimeArtifactContent resolve(
            String artifactId,
            String tenantId,
            String projectId,
            String sessionId
    ) {
        if (artifactId == null || artifactId.isBlank()) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.NOT_FOUND);
        }
        if (artifactId.startsWith("runtime-artifact-") && !artifactId.startsWith("runtime-artifact-v2-")) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.UNRESOLVABLE_LEGACY_REFERENCE);
        }
        Path file;
        try {
            file = target(artifactId);
        } catch (IllegalArgumentException error) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.NOT_FOUND);
        }
        if (!Files.isRegularFile(file)) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.NOT_FOUND);
        }
        try {
            Map<String, Object> envelope = objectMapper.readValue(Files.readString(file, StandardCharsets.UTF_8), MAP_TYPE);
            AgentRuntimeArtifact artifact = descriptor(envelope, file);
            if (artifact.expiresAt().isBefore(timeSource.now())) {
                return new AgentRuntimeArtifactContent(AgentRuntimeArtifactResolutionStatus.EXPIRED, artifact, "");
            }
            if (!scopeAllowed(artifact.metadata(), tenantId, projectId, sessionId)) {
                return new AgentRuntimeArtifactContent(AgentRuntimeArtifactResolutionStatus.ACCESS_DENIED, artifact, "");
            }
            String content = new String(Base64.getDecoder().decode(String.valueOf(envelope.get("contentBase64"))), StandardCharsets.UTF_8);
            if (!artifact.contentHash().equals(sha256(content)) || artifact.originalLength() != content.length()) {
                return new AgentRuntimeArtifactContent(AgentRuntimeArtifactResolutionStatus.CHECKSUM_MISMATCH, artifact, "");
            }
            return new AgentRuntimeArtifactContent(AgentRuntimeArtifactResolutionStatus.RESOLVED, artifact, content);
        } catch (Exception error) {
            return unresolved(AgentRuntimeArtifactResolutionStatus.CHECKSUM_MISMATCH);
        }
    }

    public int deleteExpired(Instant now, String actor) {
        Instant effectiveNow = now == null ? timeSource.now() : now;
        int deleted = 0;
        try (var files = Files.list(root)) {
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(FILE_SUFFIX)).toList()) {
                try {
                    Map<String, Object> envelope = objectMapper.readValue(Files.readString(file), MAP_TYPE);
                    Instant expiresAt = Instant.parse(String.valueOf(envelope.get("expiresAt")));
                    if (!expiresAt.isAfter(effectiveNow) && Files.deleteIfExists(file)) {
                        deleted++;
                        appendAudit("DELETE_EXPIRED", String.valueOf(envelope.get("artifactId")), actor);
                    }
                } catch (Exception ignored) {
                    // Corrupt artifacts are retained for integrity audit rather than silently deleted.
                }
            }
        } catch (Exception error) {
            throw new AgentRuntimeArtifactPersistenceException("retention scan failed", error);
        }
        return deleted;
    }

    public List<AgentRuntimeArtifactIntegrityEntry> auditInventory(String actor) {
        try (var files = Files.list(root)) {
            List<AgentRuntimeArtifactIntegrityEntry> entries = files
                    .filter(path -> path.getFileName().toString().endsWith(FILE_SUFFIX))
                    .map(this::auditEntry)
                    .toList();
            for (AgentRuntimeArtifactIntegrityEntry entry : entries) {
                appendIntegrityAudit(entry, actor);
            }
            return entries;
        } catch (AgentRuntimeArtifactPersistenceException error) {
            throw error;
        } catch (Exception error) {
            throw new AgentRuntimeArtifactPersistenceException("artifact integrity audit failed", error);
        }
    }

    private AgentRuntimeArtifactIntegrityEntry auditEntry(Path file) {
        String fileName = file.getFileName().toString();
        String artifactId = fileName.substring(0, fileName.length() - FILE_SUFFIX.length());
        AgentRuntimeArtifactContent resolution = resolve(artifactId, INTERNAL_SCOPE, INTERNAL_SCOPE, INTERNAL_SCOPE);
        AgentRuntimeArtifactResolutionStatus status = resolution.status();
        boolean excluded = status != AgentRuntimeArtifactResolutionStatus.RESOLVED;
        String reason = switch (status) {
            case RESOLVED -> "CHECKSUM_AND_ENVELOPE_VERIFIED";
            case EXPIRED -> "ARTIFACT_EXPIRED";
            case CHECKSUM_MISMATCH -> "ARTIFACT_CORRUPT";
            case ACCESS_DENIED -> "ARTIFACT_SCOPE_UNVERIFIED";
            case UNRESOLVABLE_LEGACY_REFERENCE -> "LEGACY_PAYLOAD_MISSING";
            case NOT_FOUND -> "ARTIFACT_NOT_FOUND";
        };
        String remediation = excluded
                ? "Exclude from evidence; regenerate from a trusted execution or investigate the retained envelope."
                : "No remediation required.";
        String snapshotHash;
        try {
            snapshotHash = sha256(Files.readString(file, StandardCharsets.UTF_8));
        } catch (Exception error) {
            snapshotHash = sha256(artifactId + ":unreadable");
        }
        return new AgentRuntimeArtifactIntegrityEntry(artifactId, status, excluded, reason, remediation, snapshotHash);
    }

    private Map<String, Object> envelope(AgentRuntimeArtifact artifact, String content) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("schemaVersion", artifact.schemaVersion());
        value.put("artifactId", artifact.artifactId());
        value.put("kind", artifact.kind());
        value.put("mediaType", artifact.mediaType());
        value.put("contentHash", artifact.contentHash());
        value.put("originalLength", artifact.originalLength());
        value.put("preview", artifact.preview());
        value.put("createdAt", artifact.createdAt().toString());
        value.put("expiresAt", artifact.expiresAt().toString());
        value.put("metadata", artifact.metadata());
        value.put("contentBase64", Base64.getEncoder().encodeToString(content.getBytes(StandardCharsets.UTF_8)));
        return value;
    }

    @SuppressWarnings("unchecked")
    private AgentRuntimeArtifact descriptor(Map<String, Object> value, Path file) {
        Map<String, Object> metadata = value.get("metadata") instanceof Map<?, ?> raw
                ? raw.entrySet().stream().collect(java.util.stream.Collectors.toMap(
                        entry -> String.valueOf(entry.getKey()), Map.Entry::getValue,
                        (left, right) -> right, LinkedHashMap::new))
                : Map.of();
        return new AgentRuntimeArtifact(
                String.valueOf(value.get("artifactId")), String.valueOf(value.get("kind")),
                String.valueOf(value.get("contentHash")), Integer.parseInt(String.valueOf(value.get("originalLength"))),
                String.valueOf(value.getOrDefault("preview", "")), Instant.parse(String.valueOf(value.get("createdAt"))),
                metadata, String.valueOf(value.get("mediaType")), String.valueOf(value.get("schemaVersion")),
                file.toString(), Instant.parse(String.valueOf(value.get("expiresAt"))),
                AgentRuntimeArtifactResolutionStatus.RESOLVED
        );
    }

    private boolean scopeAllowed(Map<String, Object> metadata, String tenantId, String projectId, String sessionId) {
        return coordinateAllowed(metadata.get("tenantId"), tenantId)
                && coordinateAllowed(metadata.get("projectId"), projectId)
                && coordinateAllowed(metadata.get("sessionId"), sessionId);
    }

    private boolean coordinateAllowed(Object stored, String requested) {
        if (stored == null || String.valueOf(stored).isBlank()) {
            return true;
        }
        if (INTERNAL_SCOPE.equals(requested)) {
            return true;
        }
        return String.valueOf(stored).equals(requested);
    }

    private Path target(String artifactId) {
        if (!artifactId.matches("[A-Za-z0-9._-]+")) {
            throw new IllegalArgumentException("invalid artifact id");
        }
        Path target = root.resolve(artifactId + FILE_SUFFIX).normalize();
        if (!target.startsWith(root)) {
            throw new IllegalArgumentException("artifact path escapes storage root");
        }
        return target;
    }

    private void moveAtomically(Path source, Path target) throws Exception {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void ensureRoot() {
        try {
            Files.createDirectories(root);
        } catch (Exception error) {
            throw new AgentRuntimeArtifactPersistenceException("cannot create artifact root", error);
        }
    }

    private void appendAudit(String action, String artifactId, String actor) throws Exception {
        String line = "%s\t%s\t%s\t%s%n".formatted(timeSource.now(), action, artifactId,
                actor == null || actor.isBlank() ? "artifact-retention" : AgentRuntimeRedactor.redactText(actor));
        Files.writeString(root.resolve("artifact-audit.log"), line, StandardCharsets.UTF_8,
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
    }

    private void appendIntegrityAudit(AgentRuntimeArtifactIntegrityEntry entry, String actor) throws Exception {
        Map<String, Object> audit = new LinkedHashMap<>();
        audit.put("createdAt", timeSource.now().toString());
        audit.put("action", "INTEGRITY_CLASSIFIED");
        audit.put("artifactId", entry.artifactId());
        audit.put("status", entry.status().name());
        audit.put("excludedFromEvidence", entry.excludedFromEvidence());
        audit.put("reasonCode", entry.reasonCode());
        audit.put("remediation", entry.remediation());
        audit.put("snapshotHash", entry.snapshotHash());
        audit.put("actor", actor == null || actor.isBlank() ? "artifact-integrity-audit" : AgentRuntimeRedactor.redactText(actor));
        Files.writeString(root.resolve("artifact-integrity-audit.jsonl"), objectMapper.writeValueAsString(audit) + System.lineSeparator(),
                StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
    }

    private void tryDelete(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (Exception ignored) {
        }
    }

    private AgentRuntimeArtifactContent unresolved(AgentRuntimeArtifactResolutionStatus status) {
        return new AgentRuntimeArtifactContent(status, null, "");
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }
}
