package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceRecord;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Integrity-authenticated, restart-safe authority envelope for delegation and approval re-entry.
 * It intentionally contains no owner, filesystem path, storage URI, credential, or signing key.
 */
public record AgentContextPacket(
        String schemaVersion,
        UUID packetId,
        Purpose purpose,
        String keyId,
        Instant issuedAt,
        Instant expiresAt,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID taskId,
        UUID parentRunId,
        UUID parentExecutionId,
        UUID delegationParentId,
        UUID parentToolCallId,
        UUID childExecutionId,
        UUID workspaceId,
        String delegatedTarget,
        String requestedDeliverable,
        String requestModelName,
        String decisionDigest,
        String approvalCheckpointDigest,
        List<SourceGrant> allowedSources,
        List<EvidenceGrant> evidence,
        AclScope aclScope,
        List<String> capabilityScope,
        List<String> toolsetScope,
        RemainingBudget remainingBudget,
        boolean allowScopeExpansion,
        String integritySignature
) {

    public static final String CURRENT_SCHEMA_VERSION = "1.0";
    public static final String MODEL_BOUND_APPROVAL_SCHEMA_VERSION = "2.0";
    public static final String AUTHORITY_BOUND_SCHEMA_VERSION = "3.0";
    public static final String HARDENED_SCHEMA_VERSION = "4.0";
    private static final UUID NIL_UUID = new UUID(0L, 0L);

    public AgentContextPacket {
        schemaVersion = requireText(schemaVersion, "schemaVersion");
        packetId = requireUuid(packetId, "packetId");
        purpose = Objects.requireNonNull(purpose, "purpose");
        keyId = requireText(keyId, "keyId");
        issuedAt = Objects.requireNonNull(issuedAt, "issuedAt");
        expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        if (!expiresAt.isAfter(issuedAt)) {
            throw new IllegalArgumentException("expiresAt must be after issuedAt");
        }
        sessionId = requireUuid(sessionId, "sessionId");
        branchId = requireUuid(branchId, "branchId");
        turnId = requireUuid(turnId, "turnId");
        taskId = requireUuid(taskId, "taskId");
        parentRunId = requireUuid(parentRunId, "parentRunId");
        parentExecutionId = optionalUuid(parentExecutionId, "parentExecutionId");
        delegationParentId = requireUuid(delegationParentId, "delegationParentId");
        parentToolCallId = purpose == Purpose.RECOVERY_RESUME
                ? optionalUuid(parentToolCallId, "parentToolCallId")
                : requireUuid(parentToolCallId, "parentToolCallId");
        childExecutionId = optionalUuid(childExecutionId, "childExecutionId");
        workspaceId = optionalUuid(workspaceId, "workspaceId");
        delegatedTarget = requireText(delegatedTarget, "delegatedTarget");
        requestedDeliverable = requireText(requestedDeliverable, "requestedDeliverable");
        requestModelName = requestModelName == null ? "" : requestModelName.trim();
        if (MODEL_BOUND_APPROVAL_SCHEMA_VERSION.equals(schemaVersion)
                && purpose != Purpose.APPROVAL_RESUME) {
            throw new IllegalArgumentException("ContextPacket schema 2.0 is reserved for approval resume");
        }
        decisionDigest = requireSha256(decisionDigest, "decisionDigest");
        approvalCheckpointDigest = approvalCheckpointDigest == null ? "" : approvalCheckpointDigest.trim();
        if ((AUTHORITY_BOUND_SCHEMA_VERSION.equals(schemaVersion)
                || HARDENED_SCHEMA_VERSION.equals(schemaVersion))
                && purpose == Purpose.APPROVAL_RESUME) {
            approvalCheckpointDigest = requireSha256(approvalCheckpointDigest, "approvalCheckpointDigest");
        } else if (!approvalCheckpointDigest.isEmpty()) {
            approvalCheckpointDigest = requireSha256(approvalCheckpointDigest, "approvalCheckpointDigest");
        }
        allowedSources = List.copyOf(allowedSources == null ? List.of() : allowedSources);
        evidence = List.copyOf(evidence == null ? List.of() : evidence);
        aclScope = Objects.requireNonNull(aclScope, "aclScope");
        capabilityScope = immutableTextList(capabilityScope, "capabilityScope");
        toolsetScope = immutableTextList(toolsetScope, "toolsetScope");
        remainingBudget = Objects.requireNonNull(remainingBudget, "remainingBudget");
        if (allowScopeExpansion) {
            throw new IllegalArgumentException("ContextPacket never permits scope expansion");
        }
        integritySignature = integritySignature == null ? "" : integritySignature.trim();
    }

    public AgentContextPacket withSignature(String signature) {
        return new AgentContextPacket(
                schemaVersion, packetId, purpose, keyId, issuedAt, expiresAt,
                sessionId, branchId, turnId, taskId, parentRunId, parentExecutionId,
                delegationParentId, parentToolCallId, childExecutionId, workspaceId,
                delegatedTarget, requestedDeliverable,
                requestModelName, decisionDigest, approvalCheckpointDigest,
                allowedSources, evidence, aclScope, capabilityScope,
                toolsetScope, remainingBudget, false, requireText(signature, "integritySignature")
        );
    }

    public enum Purpose {
        DELEGATION,
        APPROVAL_RESUME,
        RECOVERY_RESUME
    }

    public record SourceGrant(
            UUID sourceId,
            UUID versionId,
            String displayName,
            List<String> aliases,
            String contentHash,
            String mimeType,
            long size,
            String status,
            String failureCode,
            String failureMessage,
            Instant createdAt,
            Instant readyAt
    ) {
        public SourceGrant {
            sourceId = requireUuid(sourceId, "sourceId");
            versionId = requireUuid(versionId, "versionId");
            displayName = requireText(displayName, "displayName");
            aliases = immutableTextList(aliases, "aliases");
            contentHash = requireSha256(contentHash, "contentHash");
            mimeType = requireText(mimeType, "mimeType");
            if (size < 0) {
                throw new IllegalArgumentException("size must not be negative");
            }
            status = requireText(status, "status");
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }

        public static SourceGrant from(SourceHandle handle) {
            SourceHandle source = Objects.requireNonNull(handle, "source");
            return new SourceGrant(
                    source.sourceId(), source.versionId(), source.displayName(), source.aliases(),
                    source.contentHash(), source.mimeType(), source.size(), source.status().name(),
                    source.failureCode() == null ? null : source.failureCode().name(),
                    source.failureMessage(), source.createdAt(), source.readyAt()
            );
        }

        public SourceHandle toSourceHandle() {
            return new SourceHandle(
                    sourceId, versionId, displayName, aliases, contentHash, mimeType, size,
                    SourceLifecycleStatus.valueOf(status),
                    failureCode == null || failureCode.isBlank() ? null : SourceFailureCode.valueOf(failureCode),
                    failureMessage, createdAt, readyAt
            );
        }
    }

    public record EvidenceGrant(
            UUID evidenceId,
            UUID runId,
            UUID toolCallId,
            UUID sourceId,
            UUID versionId,
            String chunkId,
            String contentHash,
            String excerpt,
            String excerptHash,
            String retrievalMethod,
            Double score
    ) {
        public EvidenceGrant {
            evidenceId = requireUuid(evidenceId, "evidenceId");
            runId = requireUuid(runId, "evidence.runId");
            toolCallId = requireUuid(toolCallId, "evidence.toolCallId");
            sourceId = requireUuid(sourceId, "evidence.sourceId");
            versionId = requireUuid(versionId, "evidence.versionId");
            chunkId = requireText(chunkId, "chunkId");
            contentHash = requireSha256(contentHash, "evidence.contentHash");
            excerpt = requireText(excerpt, "excerpt");
            excerptHash = requireSha256(excerptHash, "excerptHash");
            retrievalMethod = requireText(retrievalMethod, "retrievalMethod");
        }

        public static EvidenceGrant from(AgentRuntimeEvidenceRecord evidence, String safeExcerpt, String safeExcerptHash) {
            AgentRuntimeEvidenceRecord record = Objects.requireNonNull(evidence, "evidence");
            return new EvidenceGrant(
                    record.evidenceId(), record.runId(), record.toolCallId(), record.sourceId(),
                    record.versionId(), record.chunkId(), record.contentHash(), safeExcerpt,
                    safeExcerptHash, record.retrievalMethod().name(), record.score()
            );
        }
    }

    public record AclScope(
            String username,
            String userId,
            String trustLevel,
            List<String> roles,
            List<String> permissions,
            List<String> basePermissions,
            List<String> workflowGrantPermissions,
            List<String> workflowGrantProvenance,
            List<String> readScopes,
            List<String> writeScopes,
            List<String> projectIds,
            List<String> tenantIds
    ) {
        public AclScope {
            username = optionalText(username);
            userId = optionalText(userId);
            trustLevel = optionalText(trustLevel);
            roles = immutableTextList(roles, "roles");
            permissions = immutableTextList(permissions, "permissions");
            basePermissions = immutableTextList(basePermissions, "basePermissions");
            workflowGrantPermissions = immutableTextList(workflowGrantPermissions, "workflowGrantPermissions");
            workflowGrantProvenance = immutableTextList(workflowGrantProvenance, "workflowGrantProvenance");
            readScopes = immutableTextList(readScopes, "readScopes");
            writeScopes = immutableTextList(writeScopes, "writeScopes");
            projectIds = immutableTextList(projectIds, "projectIds");
            tenantIds = immutableTextList(tenantIds, "tenantIds");
        }
    }

    public record RemainingBudget(
            int maxSteps,
            int maxCapabilityCalls,
            int maxDurationMs,
            int maxEstimatedTokens,
            boolean tokenLimitEnforced,
            Instant deadline
    ) {
        public RemainingBudget {
            maxSteps = Math.max(0, maxSteps);
            maxCapabilityCalls = Math.max(0, maxCapabilityCalls);
            maxDurationMs = Math.max(0, maxDurationMs);
            maxEstimatedTokens = Math.max(0, maxEstimatedTokens);
            deadline = Objects.requireNonNull(deadline, "deadline");
        }
    }

    private static UUID requireUuid(UUID value, String name) {
        UUID id = Objects.requireNonNull(value, name);
        if (NIL_UUID.equals(id)) {
            throw new IllegalArgumentException(name + " must not be the nil UUID");
        }
        return id;
    }

    private static UUID optionalUuid(UUID value, String name) {
        return value == null ? null : requireUuid(value, name);
    }

    private static String requireText(String value, String name) {
        String text = Objects.requireNonNull(value, name).trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return text;
    }

    private static String optionalText(String value) {
        return value == null ? "" : value.trim();
    }

    private static String requireSha256(String value, String name) {
        String hash = requireText(value, name).toLowerCase(Locale.ROOT);
        if (!Pattern.matches("[0-9a-f]{64}", hash)) {
            throw new IllegalArgumentException(name + " must be a SHA-256 hash");
        }
        return hash;
    }

    private static List<String> immutableTextList(List<String> values, String name) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream()
                .map(value -> requireText(value, name))
                .distinct()
                .toList();
    }
}
