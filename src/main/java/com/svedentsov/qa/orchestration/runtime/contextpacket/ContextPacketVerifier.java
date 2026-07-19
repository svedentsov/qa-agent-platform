package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.springframework.lang.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Performs strict cryptographic, lifetime, coordinate and purpose verification. */
final class ContextPacketVerifier {

    private final ContextPacketCodec codec;
    private final ContextPacketSigner signer;
    private final ContextScopePolicy scope;
    private final ContextPacketAssembler assembler;

    ContextPacketVerifier(
            ContextPacketCodec codec,
            ContextPacketSigner signer,
            ContextScopePolicy scope,
            ContextPacketAssembler assembler
    ) {
        this.codec = Objects.requireNonNull(codec, "codec");
        this.signer = Objects.requireNonNull(signer, "signer");
        this.scope = Objects.requireNonNull(scope, "scope");
        this.assembler = Objects.requireNonNull(assembler, "assembler");
    }

    AgentContextPacket verify(AgentContextPacket packet, Instant now) {
        AgentContextPacket value = verifyIntegrity(packet);
        if (!value.expiresAt().isAfter(Objects.requireNonNull(now, "now"))) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_EXPIRED,
                    "ContextPacket has expired");
        }
        return value;
    }

    AgentContextPacket verifyIntegrity(AgentContextPacket packet) {
        AgentContextPacket value = Objects.requireNonNull(packet, "packet");
        if (!supported(value.schemaVersion())) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_UNSUPPORTED_VERSION,
                    "Unsupported ContextPacket schema version");
        }
        if (AgentContextPacket.CURRENT_SCHEMA_VERSION.equals(value.schemaVersion())
                && value.requestModelName() != null
                && !value.requestModelName().isEmpty()) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    "Legacy ContextPacket must not carry an unsigned request model");
        }
        if (value.purpose() == AgentContextPacket.Purpose.RECOVERY_RESUME
                && !AgentContextPacket.HARDENED_SCHEMA_VERSION.equals(value.schemaVersion())) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_UNSUPPORTED_VERSION,
                    "Recovery ContextPacket requires hardened schema 4.0");
        }
        signer.verify(value);
        scope.verifyInternal(value);
        return value;
    }

    AgentContextPacket verifySnapshot(AgentDurableContextPacketSnapshot snapshot, Instant now) {
        return verify(codec.readSnapshot(snapshot), now);
    }

    AgentContextPacket verifySnapshotIntegrity(AgentDurableContextPacketSnapshot snapshot) {
        return verifyIntegrity(codec.readSnapshot(snapshot));
    }

    AgentContextPacket verifyChild(
            AgentContext context,
            String expectedTarget,
            Instant now,
            boolean required,
            boolean checkLocalExpiry
    ) {
        Object raw = context == null || context.payload() == null
                ? null : context.payload().get(AgentContextPacketService.CONTEXT_KEY);
        if (raw == null) {
            if (required) {
                throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_MISSING,
                        "Signed ContextPacket is required for child execution");
            }
            return null;
        }
        AgentContextPacket packet = checkLocalExpiry
                ? verify(codec.parse(raw), now) : verifyIntegrity(codec.parse(raw));
        if (packet.purpose() != AgentContextPacket.Purpose.DELEGATION
                || !Objects.equals(packet.delegatedTarget(), expectedTarget)) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH,
                    "ContextPacket target or purpose does not match child execution");
        }
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.from(context);
        if (correlation == null
                || !packet.sessionId().equals(context.sessionId())
                || !packet.sessionId().equals(correlation.sessionId())
                || !packet.branchId().equals(correlation.branchId())
                || !packet.turnId().equals(correlation.turnId())
                || !packet.taskId().equals(correlation.taskId())
                || packet.childExecutionId() != null
                && !packet.childExecutionId().equals(correlation.executionId())
                || !Objects.equals(packet.workspaceId(), correlation.workspaceId())
                || correlation.toolCallId() != null) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH,
                    "Child runtime coordinates differ from signed ContextPacket");
        }
        scope.verifyContextScopes(context.payload(), packet);
        return packet;
    }

    AgentContextPacket verifyApproval(
            Object rawPacket,
            AgentRuntimeDecision decision,
            UUID expectedTaskId,
            UUID expectedSessionId,
            @Nullable String expectedModelName,
            @Nullable String expectedCheckpointDigest,
            @Nullable UUID expectedApprovalId,
            boolean required,
            Instant now,
            boolean checkLocalExpiry
    ) {
        if (rawPacket == null) {
            if (required) {
                throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_MISSING,
                        "Signed ContextPacket is required for approval resume");
            }
            return null;
        }
        AgentContextPacket packet = checkLocalExpiry
                ? verify(codec.parse(rawPacket), now) : verifyIntegrity(codec.parse(rawPacket));
        boolean modelBound = AgentContextPacket.MODEL_BOUND_APPROVAL_SCHEMA_VERSION.equals(packet.schemaVersion())
                || AgentContextPacket.AUTHORITY_BOUND_SCHEMA_VERSION.equals(packet.schemaVersion())
                || AgentContextPacket.HARDENED_SCHEMA_VERSION.equals(packet.schemaVersion());
        String expectedDigest = modelBound
                ? assembler.approvalDecisionDigest(decision, expectedModelName)
                : assembler.decisionDigest(decision);
        if (packet.purpose() != AgentContextPacket.Purpose.APPROVAL_RESUME
                || !Objects.equals(packet.taskId(), expectedTaskId)
                || !Objects.equals(packet.sessionId(), expectedSessionId)
                || !packet.decisionDigest().equals(expectedDigest)
                || modelBound
                && !Objects.equals(packet.requestModelName(), normalizedModelName(expectedModelName))) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH,
                    "Approval decision, model, or coordinates differ from signed ContextPacket");
        }
        boolean authorityBound = AgentContextPacket.AUTHORITY_BOUND_SCHEMA_VERSION.equals(packet.schemaVersion())
                || AgentContextPacket.HARDENED_SCHEMA_VERSION.equals(packet.schemaVersion());
        if (authorityBound && (expectedCheckpointDigest == null
                || !constantTimeEquals(packet.approvalCheckpointDigest(), expectedCheckpointDigest))) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH,
                    "Approval checkpoint differs from signed ContextPacket");
        }
        if (expectedApprovalId != null
                && (!AgentContextPacket.HARDENED_SCHEMA_VERSION.equals(packet.schemaVersion())
                || !expectedApprovalId.equals(packet.delegationParentId()))) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH,
                    "Approval id differs from hardened signed ContextPacket");
        }
        return packet;
    }

    AgentContextPacket verifyRecovery(
            AgentDurableContextPacketSnapshot snapshot,
            UUID expectedRunId,
            UUID expectedTaskId,
            UUID expectedSessionId,
            String expectedSeedDigest
    ) {
        AgentContextPacket packet = verifySnapshotIntegrity(snapshot);
        if (packet.purpose() != AgentContextPacket.Purpose.RECOVERY_RESUME
                || !ContextPacketAssembler.RECOVERY_TARGET.equals(packet.delegatedTarget())
                || !Objects.equals(expectedRunId, packet.parentRunId())
                || !Objects.equals(expectedRunId, packet.delegationParentId())
                || !Objects.equals(expectedTaskId, packet.taskId())
                || !Objects.equals(expectedSessionId, packet.sessionId())
                || !constantTimeEquals(expectedSeedDigest, packet.decisionDigest())) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH,
                    "Recovery seed or coordinates differ from signed ContextPacket");
        }
        return packet;
    }

    private boolean supported(String version) {
        return AgentContextPacket.CURRENT_SCHEMA_VERSION.equals(version)
                || AgentContextPacket.MODEL_BOUND_APPROVAL_SCHEMA_VERSION.equals(version)
                || AgentContextPacket.AUTHORITY_BOUND_SCHEMA_VERSION.equals(version)
                || AgentContextPacket.HARDENED_SCHEMA_VERSION.equals(version);
    }

    private String normalizedModelName(@Nullable String modelName) {
        return modelName == null || modelName.isBlank() ? "" : modelName.trim();
    }

    private boolean constantTimeEquals(String first, String second) {
        byte[] left = first == null ? new byte[0] : first.getBytes(StandardCharsets.US_ASCII);
        byte[] right = second == null ? new byte[0] : second.getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(left, right);
    }

    private AgentContextPacketException failure(AgentContextPacketFailureCode code, String message) {
        return new AgentContextPacketException(code, message);
    }
}
