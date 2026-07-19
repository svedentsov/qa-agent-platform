package com.svedentsov.qa.orchestration.runtime.workspace.journey;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** Neutral contracts between durable workspace execution and typed J1-J7 adapters. */
public final class WorkspaceJourneyCapabilityContracts {

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}");

    private WorkspaceJourneyCapabilityContracts() {
    }

    /** Explicit adapter for one frozen J1-J7 capability binding. */
    public interface Executor {

        Binding binding();

        Mono<Result> execute(Command command);
    }

    /** Preflight boundary used by J8 before it creates a durable workspace run. */
    public interface Availability {

        Mono<Void> requireExecutable(WorkspaceJourney journey);
    }

    public record Binding(
            String capabilityId,
            int capabilityVersion,
            AgentCapabilityType capabilityType,
            String executorId
    ) {
        public Binding {
            capabilityId = token(capabilityId, "capabilityId");
            if (capabilityVersion < 1) {
                throw new IllegalArgumentException("capabilityVersion must be positive");
            }
            capabilityType = Objects.requireNonNull(capabilityType, "capabilityType");
            executorId = token(executorId, "executorId");
        }
    }

    public record Scope(String tenantId, UUID projectId, UUID sessionId) {
        public Scope {
            tenantId = token(tenantId, "tenantId");
            projectId = Objects.requireNonNull(projectId, "projectId");
            sessionId = Objects.requireNonNull(sessionId, "sessionId");
        }
    }

    /** Immutable authority reference copied from a verified J8 plan, never inferred from task input. */
    public record ContextReference(
            String kind,
            String artifactRef,
            UUID artifactId,
            String artifactType,
            int schemaVersion,
            String contentHash,
            UUID evidenceId,
            String evidenceSource,
            Instant verifiedAt
    ) {
        public ContextReference {
            kind = token(kind, "kind");
            artifactRef = text(artifactRef, "artifactRef", 1_024);
            artifactId = Objects.requireNonNull(artifactId, "artifactId");
            artifactType = token(artifactType, "artifactType");
            if (schemaVersion < 1) {
                throw new IllegalArgumentException("schemaVersion must be positive");
            }
            contentHash = hash(contentHash, "contentHash");
            evidenceId = Objects.requireNonNull(evidenceId, "evidenceId");
            evidenceSource = token(evidenceSource, "evidenceSource");
            verifiedAt = Objects.requireNonNull(verifiedAt, "verifiedAt");
            if (!artifactRef.equals(artifactId.toString())) {
                throw new IllegalArgumentException("artifactRef must be the exact artifactId");
            }
        }
    }

    public record Authority(
            String scopeHash,
            String planHash,
            String bindingHash,
            List<ContextReference> contextReferences
    ) {
        public Authority {
            scopeHash = hash(scopeHash, "scopeHash");
            planHash = hash(planHash, "planHash");
            bindingHash = hash(bindingHash, "bindingHash");
            contextReferences = List.copyOf(
                    contextReferences == null ? List.of() : contextReferences);
            if (contextReferences.size() > 128
                    || contextReferences.stream().anyMatch(Objects::isNull)
                    || new HashSet<>(contextReferences.stream().map(ContextReference::kind).toList()).size()
                    != contextReferences.size()
                    || new HashSet<>(contextReferences.stream().map(ContextReference::artifactId).toList()).size()
                    != contextReferences.size()) {
                throw new IllegalArgumentException("context references must be bounded and unique");
            }
        }
    }

    /** Server-resolved artifact provenance for a direct successful parent step. */
    public record ParentArtifactReference(
            UUID artifactId,
            String artifactType,
            String contentHash,
            long size,
            UUID parentStepId,
            UUID parentTaskId,
            UUID receiptId,
            String receiptDigest,
            String receiptVerifierId,
            String verificationId,
            String verificationEvidenceHash,
            Instant verifiedAt
    ) {
        public ParentArtifactReference {
            artifactId = Objects.requireNonNull(artifactId, "artifactId");
            artifactType = token(artifactType, "artifactType");
            contentHash = hash(contentHash, "contentHash");
            if (size < 0) {
                throw new IllegalArgumentException("size must not be negative");
            }
            parentStepId = Objects.requireNonNull(parentStepId, "parentStepId");
            parentTaskId = Objects.requireNonNull(parentTaskId, "parentTaskId");
            receiptId = Objects.requireNonNull(receiptId, "receiptId");
            receiptDigest = hash(receiptDigest, "receiptDigest");
            receiptVerifierId = token(receiptVerifierId, "receiptVerifierId");
            verificationId = token(verificationId, "verificationId");
            verificationEvidenceHash = hash(
                    verificationEvidenceHash, "verificationEvidenceHash");
            verifiedAt = Objects.requireNonNull(verifiedAt, "verifiedAt");
        }
    }

    public record ParentArtifactSet(
            List<ParentArtifactReference> references,
            String setHash
    ) {
        public ParentArtifactSet {
            references = List.copyOf(references == null ? List.of() : references).stream()
                    .sorted(Comparator.comparing(value -> value.artifactId().toString()))
                    .toList();
            if (references.size() > 256 || references.stream().anyMatch(Objects::isNull)
                    || new HashSet<>(references.stream()
                    .map(ParentArtifactReference::artifactId).toList()).size() != references.size()) {
                throw new IllegalArgumentException("parent artifact references must be bounded and unique");
            }
            setHash = hash(setHash, "setHash");
            if (!setHash.equals(parentSetHash(references))) {
                throw new IllegalArgumentException("parent artifact set hash is invalid");
            }
        }

        public static ParentArtifactSet exact(List<ParentArtifactReference> references) {
            List<ParentArtifactReference> values = List.copyOf(
                    references == null ? List.of() : references);
            return new ParentArtifactSet(values, parentSetHash(values));
        }
    }

    public record Command(
            UUID workspaceId,
            UUID runId,
            UUID stepId,
            String stepKey,
            Binding binding,
            Scope scope,
            Optional<Authority> authority,
            ParentArtifactSet parentArtifacts,
            String inputHash,
            Map<String, Object> input,
            List<String> expectedArtifacts,
            List<String> requiredChecks
    ) {
        public Command {
            workspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
            runId = Objects.requireNonNull(runId, "runId");
            stepId = Objects.requireNonNull(stepId, "stepId");
            stepKey = token(stepKey, "stepKey");
            binding = Objects.requireNonNull(binding, "binding");
            scope = Objects.requireNonNull(scope, "scope");
            authority = authority == null ? Optional.empty() : authority;
            parentArtifacts = Objects.requireNonNull(parentArtifacts, "parentArtifacts");
            inputHash = hash(inputHash, "inputHash");
            input = AgentRuntimeImmutableMaps.copyNestedNullableValues(input == null ? Map.of() : input);
            expectedArtifacts = tokens(expectedArtifacts, "expectedArtifacts", true);
            requiredChecks = tokens(requiredChecks, "requiredChecks", false);
        }
    }

    public record Result(
            String summary,
            Map<String, Object> artifacts,
            Map<String, Object> checks
    ) {
        public Result {
            summary = text(summary, "summary", 4_000);
            artifacts = AgentRuntimeImmutableMaps.copyNestedNullableValues(
                    artifacts == null ? Map.of() : artifacts);
            checks = AgentRuntimeImmutableMaps.copyNestedNullableValues(
                    checks == null ? Map.of() : checks);
        }
    }

    private static List<String> tokens(List<String> values, String field, boolean required) {
        List<String> result = List.copyOf(values == null ? List.of() : values).stream()
                .map(value -> token(value, field))
                .toList();
        if (required && result.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be empty");
        }
        if (result.size() > 64 || result.stream().distinct().count() != result.size()) {
            throw new IllegalArgumentException(field + " must be bounded and unique");
        }
        return result;
    }

    private static String token(String value, String field) {
        String result = text(value, field, 160);
        if (!TOKEN.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " contains unsupported characters");
        }
        return result;
    }

    private static String hash(String value, String field) {
        String result = text(value, field, 64).toLowerCase(java.util.Locale.ROOT);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be a SHA-256 hash");
        }
        return result;
    }

    private static String text(String value, String field, int limit) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > limit) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }

    private static String parentSetHash(List<ParentArtifactReference> references) {
        StringBuilder canonical = new StringBuilder("workspace-parent-artifacts-v1\n");
        List.copyOf(references == null ? List.of() : references).stream()
                .sorted(Comparator.comparing(value -> value.artifactId().toString()))
                .forEach(value -> canonical
                        .append(value.artifactId()).append('\u0000')
                        .append(value.artifactType()).append('\u0000')
                        .append(value.contentHash()).append('\u0000')
                        .append(value.size()).append('\u0000')
                        .append(value.parentStepId()).append('\u0000')
                        .append(value.parentTaskId()).append('\u0000')
                        .append(value.receiptId()).append('\u0000')
                        .append(value.receiptDigest()).append('\u0000')
                        .append(value.receiptVerifierId()).append('\u0000')
                        .append(value.verificationId()).append('\u0000')
                        .append(value.verificationEvidenceHash()).append('\u0000')
                        .append(value.verifiedAt()).append('\n'));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
