package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5SecurityLaunchManifestRepository.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/** PostgreSQL-backed immutable J5 launch manifests. */
@Component
public final class PostgresJ5SecurityLaunchManifestRepository
    implements J5SecurityLaunchManifestRepository {

    private final DatabaseClient database;
    private final ObjectMapper mapper;

    public PostgresJ5SecurityLaunchManifestRepository(
        DatabaseClient database,
        ObjectMapper mapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        ObjectMapper source = mapper == null
            ? new ObjectMapper().findAndRegisterModules() : mapper;
        this.mapper = source.copy().findAndRegisterModules()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    @Override
    public Mono<LaunchManifest> register(Registration registration) {
        Registration value = Objects.requireNonNull(registration, "registration");
        LaunchPayload payload = new LaunchPayload(
            "j5-security-launch-manifest-v1", value.manifestId(), value.workspaceId(),
            value.workspaceRunId(), value.stepId(), value.parentArtifactId(),
            value.parentArtifactHash(), value.parentArtifactSetHash(), value.snapshot(),
            value.binding(), value.orderedScenarioIds(), value.runnerOriginHash(),
            value.runnerProvider(), value.runnerProject(), value.runnerEnvironmentProfileId(),
            value.fixtureProfileId(), value.sourceProfileId(), value.createdAt());
        String json = json(payload);
        String hash = sha256(json);
        return database.sql("""
                SELECT manifest_json, manifest_hash
                FROM register_workspace_j5_security_launch_manifest(
                    :manifestId, :workspaceId, :runId, :stepId, :parentArtifactId,
                    :parentArtifactHash, :parentArtifactSetHash, :journeyId,
                    :snapshotHash, :bindingHash, :environmentHash, :scenarioSetHash,
                    :runnerOriginHash, :runnerProvider, :runnerProject,
                    :runnerEnvironmentProfileId, :fixtureProfileId, :sourceProfileId,
                    :manifestJson, :manifestHash, :createdAt
                )
                """)
            .bind("manifestId", value.manifestId())
            .bind("workspaceId", value.workspaceId())
            .bind("runId", value.workspaceRunId())
            .bind("stepId", value.stepId())
            .bind("parentArtifactId", value.parentArtifactId())
            .bind("parentArtifactHash", value.parentArtifactHash())
            .bind("parentArtifactSetHash", value.parentArtifactSetHash())
            .bind("journeyId", value.snapshot().journeyId())
            .bind("snapshotHash", value.snapshot().snapshotHash())
            .bind("bindingHash", value.binding().bindingHash())
            .bind("environmentHash", value.binding().environmentHash())
            .bind("scenarioSetHash", value.binding().scenarioSetHash())
            .bind("runnerOriginHash", value.runnerOriginHash())
            .bind("runnerProvider", value.runnerProvider())
            .bind("runnerProject", value.runnerProject())
            .bind("runnerEnvironmentProfileId", value.runnerEnvironmentProfileId())
            .bind("fixtureProfileId", value.fixtureProfileId())
            .bind("sourceProfileId", value.sourceProfileId())
            .bind("manifestJson", json)
            .bind("manifestHash", hash)
            .bind("createdAt", value.createdAt().atOffset(ZoneOffset.UTC))
            .map((row, metadata) -> decode(
                row.get("manifest_json", String.class), row.get("manifest_hash", String.class)))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "J5_LAUNCH_MANIFEST_NOT_REGISTERED")))
            .flatMap(stored -> stored.equals(manifest(payload, hash))
                ? Mono.just(stored)
                : Mono.error(new SecurityException("J5_LAUNCH_MANIFEST_REPLAY_MISMATCH")));
    }

    @Override
    public Mono<LaunchManifest> findByBindingHash(String bindingHash) {
        String exact = hash(bindingHash, "bindingHash");
        return database.sql("""
                SELECT manifest_json, manifest_hash
                FROM agent_workspace_j5_security_launch_manifests
                WHERE binding_hash = :bindingHash
                """)
            .bind("bindingHash", exact)
            .map((row, metadata) -> decode(
                row.get("manifest_json", String.class), row.get("manifest_hash", String.class)))
            .one();
    }

    private LaunchManifest decode(String json, String storedHash) {
        String exactJson = Objects.requireNonNull(json, "manifest_json");
        String exactHash = hash(storedHash == null ? "" : storedHash.strip(), "manifestHash");
        if (!sha256(exactJson).equals(exactHash)) {
            throw new SecurityException("J5_LAUNCH_MANIFEST_HASH_INVALID");
        }
        try {
            LaunchPayload payload = mapper.readValue(exactJson, LaunchPayload.class);
            LaunchManifest manifest = manifest(payload, exactHash);
            requireExact(manifest);
            return manifest;
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            throw new SecurityException("J5_LAUNCH_MANIFEST_DECODING_FAILED", error);
        }
    }

    private LaunchManifest manifest(LaunchPayload value, String hash) {
        return new LaunchManifest(value.schemaVersion(), value.manifestId(), value.workspaceId(),
            value.workspaceRunId(), value.stepId(), value.parentArtifactId(),
            value.parentArtifactHash(), value.parentArtifactSetHash(), value.snapshot(),
            value.binding(), value.orderedScenarioIds(), value.runnerOriginHash(),
            value.runnerProvider(), value.runnerProject(), value.runnerEnvironmentProfileId(),
            value.fixtureProfileId(), value.sourceProfileId(), value.createdAt(), hash);
    }

    private void requireExact(LaunchManifest value) {
        SecurityJourneyIntegrity.requireSnapshot(value.snapshot());
        List<String> planned = value.snapshot().plan().scenarios().stream()
            .map(SecurityScenario::scenarioId).sorted().toList();
        if (!value.workspaceId().equals(value.snapshot().scope().workspaceId())
            || !value.binding().scopeHash().equals(value.snapshot().scope().scopeHash())
            || !value.binding().sourceBundleHash().equals(value.snapshot().sources().bundleHash())
            || !value.binding().planHash().equals(value.snapshot().plan().planHash())
            || !value.binding().generatedTestBundleHash().equals(value.snapshot()
                .generatedTests().orElseThrow().bundleHash())
            || !value.binding().environmentHash().equals(value.snapshot().environment().environmentHash())
            || !value.binding().scenarioSetHash().equals(SecurityJourneyHashing.scenarioSetHash(planned))
            || !value.orderedScenarioIds().equals(planned)
            || !SecurityJourneyHashing.executionBindingHash(value.binding())
                .equals(value.binding().bindingHash())) {
            throw new SecurityException("J5_LAUNCH_MANIFEST_BINDING_INVALID");
        }
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException("J5_LAUNCH_MANIFEST_ENCODING_FAILED", error);
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("J5_LAUNCH_MANIFEST_HASHING_FAILED", error);
        }
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("J5_LAUNCH_" + field.toUpperCase() + "_INVALID");
        }
        return value;
    }

    private record LaunchPayload(
        String schemaVersion,
        UUID manifestId,
        UUID workspaceId,
        UUID workspaceRunId,
        UUID stepId,
        UUID parentArtifactId,
        String parentArtifactHash,
        String parentArtifactSetHash,
        SecurityJourneySnapshot snapshot,
        ExecutionBinding binding,
        List<String> orderedScenarioIds,
        String runnerOriginHash,
        String runnerProvider,
        String runnerProject,
        String runnerEnvironmentProfileId,
        String fixtureProfileId,
        String sourceProfileId,
        Instant createdAt
    ) { }
}
