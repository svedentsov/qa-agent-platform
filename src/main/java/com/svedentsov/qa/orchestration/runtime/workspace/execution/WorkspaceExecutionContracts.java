package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Typed contracts for durable workspace execution. They deliberately contain no free-form completion flag. */
public final class WorkspaceExecutionContracts {

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}");
    private static final Pattern STEP_KEY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,119}");
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    private WorkspaceExecutionContracts() {
    }

    public record Scope(String tenantId, UUID projectId, UUID sessionId) {
        public Scope {
            tenantId = text(tenantId, "tenantId", 120);
            projectId = uuid(projectId, "projectId");
            sessionId = uuid(sessionId, "sessionId");
        }
    }

    public enum StepOutcome {
        SUCCEEDED,
        FAILED,
        CANCELLED,
        TIMED_OUT,
        SKIPPED
    }

    /** Exact identity of the frozen, verified route snapshot accepted for this run. */
    public record RouteBinding(
            UUID routeId,
            WorkspaceJourney journey,
            int schemaVersion,
            String definitionId,
            int definitionVersion,
            String definitionHash,
            String snapshotHash
    ) {
        public RouteBinding {
            routeId = uuid(routeId, "routeId");
            journey = Objects.requireNonNull(journey, "journey");
            if (schemaVersion < 1) {
                throw new IllegalArgumentException("route schemaVersion must be positive");
            }
            definitionId = token(definitionId, "definitionId", 160);
            if (definitionVersion < 1) {
                throw new IllegalArgumentException("route definitionVersion must be positive");
            }
            definitionHash = sha256(definitionHash, "definitionHash");
            snapshotHash = sha256(snapshotHash, "snapshotHash");
        }
    }

    /** Exact identity of the frozen runtime profile copied into the immutable run. */
    public record FrozenProfileBinding(
            String runtimeModeId,
            String runtimeModeFingerprint,
            String profileHash
    ) {
        public FrozenProfileBinding {
            runtimeModeId = token(runtimeModeId, "runtimeModeId", 80);
            runtimeModeFingerprint = token(runtimeModeFingerprint, "runtimeModeFingerprint", 120);
            profileHash = sha256(profileHash, "profileHash");
        }
    }

    public record ArtifactClaim(
            UUID artifactId,
            String artifactType,
            String contentHash,
            long size
    ) {
        public ArtifactClaim {
            artifactId = uuid(artifactId, "artifactId");
            artifactType = token(artifactType, "artifactType");
            contentHash = sha256(contentHash, "contentHash");
            if (size < 0) {
                throw new IllegalArgumentException("artifact size must not be negative");
            }
        }
    }

    public record VerifiedArtifactReference(
            UUID artifactId,
            String artifactType,
            String contentHash,
            long size,
            String verificationId
    ) {
        public VerifiedArtifactReference {
            artifactId = uuid(artifactId, "artifactId");
            artifactType = token(artifactType, "artifactType");
            contentHash = sha256(contentHash, "contentHash");
            if (size < 0) {
                throw new IllegalArgumentException("artifact size must not be negative");
            }
            verificationId = text(verificationId, "verificationId", 160);
        }

        ArtifactClaim claim() {
            return new ArtifactClaim(artifactId, artifactType, contentHash, size);
        }
    }

    public record StepPlan(
            UUID stepId,
            UUID queueTaskId,
            String stepKey,
            List<UUID> dependsOnStepIds,
            String capabilityId,
            String capabilityVersion,
            AgentCapabilityType capabilityType,
            String assignedAgent,
            String capabilityProfile,
            Map<String, Object> input,
            String traceId
    ) {
        public StepPlan {
            stepId = uuid(stepId, "stepId");
            queueTaskId = uuid(queueTaskId, "queueTaskId");
            stepKey = WorkspaceExecutionContracts.stepKey(stepKey);
            dependsOnStepIds = List.copyOf(dependsOnStepIds == null ? List.of() : dependsOnStepIds);
            if (dependsOnStepIds.stream().anyMatch(Objects::isNull)
                    || new HashSet<>(dependsOnStepIds).size() != dependsOnStepIds.size()
                    || dependsOnStepIds.contains(stepId)) {
                throw new IllegalArgumentException("step dependencies must be unique, present, and not self-referential");
            }
            capabilityId = token(capabilityId, "capabilityId", 160);
            capabilityVersion = token(capabilityVersion, "capabilityVersion", 80);
            capabilityType = Objects.requireNonNull(capabilityType, "capabilityType");
            assignedAgent = token(assignedAgent, "assignedAgent", 160);
            capabilityProfile = token(capabilityProfile, "capabilityProfile", 40)
                    .toUpperCase(java.util.Locale.ROOT);
            if (!Set.of("CHAT", "AGENT", "TMS", "CI_CD", "ADMIN", "TASK_WORKER", "WEBHOOK_SAFE")
                    .contains(capabilityProfile)) {
                throw new IllegalArgumentException("capabilityProfile is unsupported");
            }
            input = AgentRuntimeImmutableMaps.copyNestedNullableValues(input == null ? Map.of() : input);
            traceId = optionalText(traceId, 160);
        }
    }

    public record RunPlan(RouteBinding route, FrozenProfileBinding profile, List<StepPlan> steps) {
        public RunPlan {
            route = Objects.requireNonNull(route, "route");
            profile = Objects.requireNonNull(profile, "profile");
            steps = List.copyOf(steps == null ? List.of() : steps);
            validateDag(steps);
        }
    }

    public record StartCommand(
            UUID runId,
            UUID workspaceId,
            String idempotencyKey,
            Scope scope,
            String createdBy,
            Instant deadlineAt,
            RunPlan plan
    ) {
        public StartCommand {
            runId = uuid(runId, "runId");
            workspaceId = uuid(workspaceId, "workspaceId");
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
            scope = Objects.requireNonNull(scope, "scope");
            createdBy = text(createdBy, "createdBy", 160);
            plan = Objects.requireNonNull(plan, "plan");
        }
    }

    public record StartResult(UUID runId, boolean createdNew, List<UUID> queuedTaskIds) {
        public StartResult {
            runId = uuid(runId, "runId");
            queuedTaskIds = List.copyOf(queuedTaskIds == null ? List.of() : queuedTaskIds);
        }
    }

    public record WorkerReceipt(
            UUID receiptId,
            UUID workspaceId,
            UUID boardId,
            UUID runId,
            UUID stepId,
            UUID taskId,
            String workerId,
            long fencingToken,
            String capabilityId,
            String capabilityVersion,
            String inputHash,
            String outputHash,
            StepOutcome outcome,
            int exitCode,
            List<ArtifactClaim> artifacts
    ) {
        public WorkerReceipt {
            receiptId = uuid(receiptId, "receiptId");
            workspaceId = uuid(workspaceId, "workspaceId");
            boardId = uuid(boardId, "boardId");
            runId = uuid(runId, "runId");
            stepId = uuid(stepId, "stepId");
            taskId = uuid(taskId, "taskId");
            workerId = text(workerId, "workerId", 160);
            if (fencingToken < 0) {
                throw new IllegalArgumentException("fencingToken must not be negative");
            }
            capabilityId = token(capabilityId, "capabilityId", 160);
            capabilityVersion = token(capabilityVersion, "capabilityVersion", 80);
            inputHash = sha256(inputHash, "inputHash");
            outputHash = sha256(outputHash, "outputHash");
            outcome = Objects.requireNonNull(outcome, "outcome");
            if (outcome == StepOutcome.SUCCEEDED && exitCode != 0) {
                throw new IllegalArgumentException("successful receipt requires exitCode 0");
            }
            artifacts = List.copyOf(artifacts == null ? List.of() : artifacts);
            if (artifacts.size() > 256 || new HashSet<>(artifacts.stream()
                    .map(ArtifactClaim::artifactId).toList()).size() != artifacts.size()) {
                throw new IllegalArgumentException("artifact claims must be bounded and unique");
            }
        }
    }

    public record VerifiedReceipt(
            WorkerReceipt receipt,
            Scope scope,
            List<VerifiedArtifactReference> artifacts,
            String verifierId,
            String verificationEvidenceHash,
            Instant verifiedAt
    ) {
        public VerifiedReceipt {
            receipt = Objects.requireNonNull(receipt, "receipt");
            scope = Objects.requireNonNull(scope, "scope");
            artifacts = List.copyOf(artifacts == null ? List.of() : artifacts);
            verifierId = text(verifierId, "verifierId", 160);
            verificationEvidenceHash = sha256(verificationEvidenceHash, "verificationEvidenceHash");
            verifiedAt = Objects.requireNonNull(verifiedAt, "verifiedAt");
            List<ArtifactClaim> verifiedClaims = artifacts.stream()
                    .map(VerifiedArtifactReference::claim)
                    .toList();
            if (!verifiedClaims.equals(receipt.artifacts())) {
                throw new IllegalArgumentException("verified artifact references differ from worker claims");
            }
        }
    }

    public record CompletionResult(
            UUID receiptId,
            boolean acceptedNew,
            StepOutcome stepStatus,
            List<UUID> openedTaskIds,
            StepOutcome runStatus,
            UUID outboxEventId
    ) {
        public CompletionResult {
            receiptId = uuid(receiptId, "receiptId");
            stepStatus = Objects.requireNonNull(stepStatus, "stepStatus");
            openedTaskIds = List.copyOf(openedTaskIds == null ? List.of() : openedTaskIds);
        }
    }

    public record HeartbeatCommand(
            UUID runId,
            UUID stepId,
            UUID taskId,
            UUID boardId,
            String workerId,
            long fencingToken,
            Scope scope
    ) {
        public HeartbeatCommand {
            runId = uuid(runId, "runId");
            stepId = uuid(stepId, "stepId");
            taskId = uuid(taskId, "taskId");
            boardId = uuid(boardId, "boardId");
            workerId = text(workerId, "workerId", 160);
            if (fencingToken < 0) {
                throw new IllegalArgumentException("fencingToken must not be negative");
            }
            scope = Objects.requireNonNull(scope, "scope");
        }
    }

    public record CompletionMessage(
            UUID eventId,
            UUID runId,
            UUID workspaceId,
            UUID boardId,
            String eventType,
            String payloadHash,
            String payloadJson,
            UUID claimToken
    ) {
        public CompletionMessage {
            eventId = uuid(eventId, "eventId");
            runId = uuid(runId, "runId");
            workspaceId = uuid(workspaceId, "workspaceId");
            boardId = uuid(boardId, "boardId");
            eventType = token(eventType, "eventType", 80);
            payloadHash = sha256(payloadHash, "payloadHash");
            payloadJson = text(payloadJson, "payloadJson", 262_144);
            claimToken = uuid(claimToken, "claimToken");
        }
    }

    public record DispatchReport(int promoted, int processed, int failed) {
        public DispatchReport {
            if (promoted < 0 || processed < 0 || failed < 0) {
                throw new IllegalArgumentException("dispatch counters must not be negative");
            }
        }
    }

    private static void validateDag(List<StepPlan> steps) {
        if (steps.isEmpty() || steps.size() > 256) {
            throw new IllegalArgumentException("run plan must contain 1..256 steps");
        }
        Map<UUID, StepPlan> byId = new HashMap<>();
        Set<UUID> taskIds = new HashSet<>();
        Set<String> keys = new HashSet<>();
        for (StepPlan step : steps) {
            if (step == null || byId.put(step.stepId(), step) != null
                    || !taskIds.add(step.queueTaskId()) || !keys.add(step.stepKey())) {
                throw new IllegalArgumentException("step, task, and key identities must be unique");
            }
        }
        Map<UUID, Integer> remainingParents = new HashMap<>();
        Map<UUID, Set<UUID>> children = new HashMap<>();
        ArrayDeque<UUID> ready = new ArrayDeque<>();
        for (StepPlan step : steps) {
            for (UUID dependency : step.dependsOnStepIds()) {
                if (!byId.containsKey(dependency)) {
                    throw new IllegalArgumentException("step dependency is outside the run plan");
                }
                children.computeIfAbsent(dependency, ignored -> new LinkedHashSet<>()).add(step.stepId());
            }
            remainingParents.put(step.stepId(), step.dependsOnStepIds().size());
            if (step.dependsOnStepIds().isEmpty()) {
                ready.add(step.stepId());
            }
        }
        int visited = 0;
        while (!ready.isEmpty()) {
            UUID stepId = ready.removeFirst();
            visited++;
            for (UUID child : children.getOrDefault(stepId, Set.of())) {
                int remaining = remainingParents.computeIfPresent(child, (ignored, count) -> count - 1);
                if (remaining == 0) {
                    ready.addLast(child);
                }
            }
        }
        if (visited != steps.size()) {
            throw new IllegalArgumentException("run plan dependency graph contains a cycle");
        }
    }

    private static UUID uuid(UUID value, String field) {
        UUID result = Objects.requireNonNull(value, field);
        if (result.equals(new UUID(0L, 0L))) {
            throw new IllegalArgumentException(field + " must not be the nil UUID");
        }
        return result;
    }

    private static String token(String value, String field) {
        return token(value, field, 160);
    }

    private static String token(String value, String field, int maxLength) {
        String result = text(value, field, maxLength);
        if (!TOKEN.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " contains unsupported characters");
        }
        return result;
    }

    private static String stepKey(String value) {
        String result = text(value, "stepKey", 120);
        if (!STEP_KEY.matcher(result).matches()) {
            throw new IllegalArgumentException("stepKey contains unsupported characters");
        }
        return result;
    }

    private static String sha256(String value, String field) {
        String result = text(value, field, 64).toLowerCase(java.util.Locale.ROOT);
        if (!SHA_256.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " must be a SHA-256 hash");
        }
        return result;
    }

    private static String optionalText(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String result = value.trim();
        if (result.length() > maxLength) {
            throw new IllegalArgumentException("optional text exceeds its limit");
        }
        return result;
    }

    private static String text(String value, String field, int maxLength) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > maxLength) {
            throw new IllegalArgumentException(field + " must contain 1.." + maxLength + " characters");
        }
        return result;
    }
}
