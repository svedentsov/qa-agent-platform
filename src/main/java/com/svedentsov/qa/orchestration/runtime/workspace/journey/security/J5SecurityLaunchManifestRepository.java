package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.ExecutionBinding;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityJourneySnapshot;

/** Immutable server-side launch manifest; it contains no URLs or credentials. */
public interface J5SecurityLaunchManifestRepository {

    Mono<LaunchManifest> register(Registration registration);

    Mono<LaunchManifest> findByBindingHash(String bindingHash);

    record Registration(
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
    ) {
        public Registration {
            Objects.requireNonNull(manifestId, "manifestId");
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(workspaceRunId, "workspaceRunId");
            Objects.requireNonNull(stepId, "stepId");
            Objects.requireNonNull(parentArtifactId, "parentArtifactId");
            parentArtifactHash = hash(parentArtifactHash, "parentArtifactHash");
            parentArtifactSetHash = hash(parentArtifactSetHash, "parentArtifactSetHash");
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            binding = Objects.requireNonNull(binding, "binding");
            orderedScenarioIds = List.copyOf(orderedScenarioIds == null ? List.of() : orderedScenarioIds);
            if (orderedScenarioIds.isEmpty() || orderedScenarioIds.stream().anyMatch(Objects::isNull)
                || orderedScenarioIds.stream().distinct().count() != orderedScenarioIds.size()) {
                throw new IllegalArgumentException("J5_LAUNCH_SCENARIO_IDS_INVALID");
            }
            runnerOriginHash = hash(runnerOriginHash, "runnerOriginHash");
            runnerProvider = token(runnerProvider, "runnerProvider");
            runnerProject = token(runnerProject, "runnerProject");
            runnerEnvironmentProfileId = token(runnerEnvironmentProfileId,
                "runnerEnvironmentProfileId");
            fixtureProfileId = token(fixtureProfileId, "fixtureProfileId");
            sourceProfileId = token(sourceProfileId, "sourceProfileId");
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    record LaunchManifest(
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
        Instant createdAt,
        String manifestHash
    ) {
        public LaunchManifest {
            if (!"j5-security-launch-manifest-v1".equals(schemaVersion)) {
                throw new IllegalArgumentException("J5_LAUNCH_MANIFEST_SCHEMA_INVALID");
            }
            new Registration(manifestId, workspaceId, workspaceRunId, stepId, parentArtifactId,
                parentArtifactHash, parentArtifactSetHash, snapshot, binding, orderedScenarioIds,
                runnerOriginHash, runnerProvider, runnerProject,
                runnerEnvironmentProfileId, fixtureProfileId, sourceProfileId, createdAt);
            manifestHash = hash(manifestHash, "manifestHash");
        }
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("J5_LAUNCH_" + field.toUpperCase() + "_INVALID");
        }
        return value;
    }

    private static String token(String value, String field) {
        if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}")) {
            throw new IllegalArgumentException("J5_LAUNCH_" + field.toUpperCase() + "_INVALID");
        }
        return value;
    }
}
