package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrant;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceLedgerService;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Backward-compatible public facade for ContextPacket issuance and verification.
 * Assembly, canonical encoding, signing, verification, scope and durable replay protection
 * are deliberately implemented by separate package components.
 */
@Component
public class AgentContextPacketService {

    public static final String CONTEXT_KEY = "agentRuntimeContextPacket";

    private final ContextPacketCodec codec;
    private final ContextPacketSigner signer;
    private final ContextPacketAssembler assembler;
    private final ContextScopePolicy scope;
    private final ContextPacketVerifier verifier;
    private final Clock clock;
    @Nullable
    private volatile ContextPacketConsumptionPort consumptionPort;

    @Autowired
    public AgentContextPacketService(
            AgentWorkflowProperties properties,
            ObjectMapper objectMapper,
            java.util.Optional<AgentRuntimeEvidenceLedgerService> evidenceLedger,
            OrchestrationIdSource idSource,
            ContextPacketConsumptionPort consumptionPort
    ) {
        this(properties, objectMapper,
                evidenceLedger == null ? null : evidenceLedger.orElse(null), Clock.systemUTC(), idSource);
        this.consumptionPort = Objects.requireNonNull(consumptionPort, "consumptionPort");
    }

    AgentContextPacketService(
            AgentWorkflowProperties properties,
            ObjectMapper objectMapper,
            @Nullable AgentRuntimeEvidenceLedgerService evidenceLedger,
            Clock clock
    ) {
        this(
                properties,
                objectMapper,
                evidenceLedger,
                clock,
                new SystemOrchestrationIdSource());
    }

    AgentContextPacketService(
            AgentWorkflowProperties properties,
            ObjectMapper objectMapper,
            @Nullable AgentRuntimeEvidenceLedgerService evidenceLedger,
            Clock clock,
            OrchestrationIdSource idSource
    ) {
        AgentWorkflowProperties configuration = Objects.requireNonNull(properties, "properties");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.codec = new ContextPacketCodec(objectMapper);
        this.signer = new ContextPacketSigner(configuration, codec);
        ContextPacketLimitPolicy limits = new ContextPacketLimitPolicy(configuration);
        this.assembler = new ContextPacketAssembler(codec, limits, evidenceLedger, clock, idSource);
        this.scope = new ContextScopePolicy(codec);
        this.verifier = new ContextPacketVerifier(codec, signer, scope, assembler);
    }

    void configureConsumptionPort(ContextPacketConsumptionPort consumptionPort) {
        this.consumptionPort = Objects.requireNonNull(consumptionPort, "consumptionPort");
    }
    public boolean enabled() {
        return signer.enabled();
    }

    public boolean replayProtectionReady() {
        return consumptionPort != null;
    }

    public void validateConfiguration() {
        signer.requireConfiguration();
        if (enabled() && consumptionPort == null) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_REPLAY_PROTECTION_UNAVAILABLE,
                    "Signed ContextPacket support requires durable consumption receipts");
        }
    }

    public Mono<AgentContextPacket> issueForDelegation(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID delegationParentId,
            UUID childExecutionId,
            String requestedDeliverable
    ) {
        return Mono.defer(() -> {
            if (!enabled()) {
                return Mono.empty();
            }
            return assembler.delegation(
                            signer.activeKeyId(), decision, state, delegationParentId,
                            childExecutionId, requestedDeliverable)
                    .map(this::signAndVerify);
        });
    }

    /** Legacy model-bound issuer retained for already persisted callers. New persistence uses approvalId binding. */
    public Mono<AgentContextPacket> issueForApproval(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
        return Mono.defer(() -> {
            if (!enabled()) {
                return Mono.empty();
            }
            return assembler.legacyApproval(signer.activeKeyId(), decision, state, taskId, "", false)
                    .map(this::signAndVerify);
        });
    }

    /** Legacy v3 issuer retained for compatibility; it must not be used for a newly persisted approval. */
    public Mono<AgentContextPacket> issueForApproval(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            String approvalCheckpointDigest
    ) {
        return Mono.defer(() -> {
            if (!enabled()) {
                return Mono.empty();
            }
            return assembler.legacyApproval(
                            signer.activeKeyId(), decision, state, taskId, approvalCheckpointDigest, true)
                    .map(this::signAndVerify);
        });
    }

    /** Issues a hardened packet bound to the exact preallocated approval row id and checkpoint. */
    public Mono<AgentContextPacket> issueForApproval(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            UUID approvalId,
            String approvalCheckpointDigest
    ) {
        return Mono.defer(() -> {
            if (!enabled()) {
                return Mono.empty();
            }
            return assembler.approval(
                            signer.activeKeyId(), decision, state, taskId, approvalId,
                            approvalCheckpointDigest)
                    .map(this::signAndVerify);
        });
    }

    /** Issues a recovery-only packet bound to the packet-free native transcript seed digest. */
    public Mono<AgentContextPacket> issueForRecovery(
            AgentRuntimeState state,
            String recoverySeedDigest
    ) {
        return Mono.defer(() -> {
            if (!enabled()) {
                return Mono.empty();
            }
            return assembler.recovery(signer.activeKeyId(), state, recoverySeedDigest)
                    .map(this::signAndVerify);
        });
    }

    public Map<String, Object> attachToChildPayload(
            Map<String, Object> sourcePayload,
            AgentContextPacket packet
    ) {
        AgentContextPacket verified = verify(packet, clock.instant());
        return scope.attachToChildPayload(sourcePayload, verified);
    }

    public Map<String, Object> attachToApprovalResumePayload(
            Map<String, Object> sourcePayload,
            AgentContextPacket packet
    ) {
        if (packet == null) {
            return sourcePayload == null ? Map.of()
                    : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(sourcePayload));
        }
        return scope.attachToApprovalPayload(sourcePayload, verifier.verifyIntegrity(packet));
    }

    public AgentContext attachToRecoveryContext(AgentContext source, AgentContextPacket packet) {
        return scope.attachToRecoveryContext(source, verifier.verifyIntegrity(packet));
    }

    public AgentContextPacket verifyChildContext(AgentContext context, String expectedTarget) {
        return verifier.verifyChild(context, expectedTarget, clock.instant(), enabled(), true);
    }

    public AgentContextPacket verifyClaimedChildContext(AgentContext context, String expectedTarget) {
        return verifier.verifyChild(context, expectedTarget, clock.instant(), true, false);
    }

    @Deprecated(forRemoval = false)
    public AgentContextPacket verifyApproval(
            Object rawPacket,
            AgentRuntimeDecision decision,
            UUID expectedTaskId,
            UUID expectedSessionId
    ) {
        return verifyApproval(rawPacket, decision, expectedTaskId, expectedSessionId, null);
    }

    public AgentContextPacket verifyApproval(
            Object rawPacket,
            AgentRuntimeDecision decision,
            UUID expectedTaskId,
            UUID expectedSessionId,
            @Nullable String expectedModelName
    ) {
        return verifier.verifyApproval(
                rawPacket, decision, expectedTaskId, expectedSessionId, expectedModelName,
                null, null, enabled(), clock.instant(), true);
    }

    public AgentContextPacket verifyApproval(
            Object rawPacket,
            AgentRuntimeDecision decision,
            UUID expectedTaskId,
            UUID expectedSessionId,
            @Nullable String expectedModelName,
            String expectedApprovalCheckpointDigest
    ) {
        return verifier.verifyApproval(
                rawPacket, decision, expectedTaskId, expectedSessionId, expectedModelName,
                expectedApprovalCheckpointDigest, null, enabled(), clock.instant(), true);
    }

    /** Production approval verifier: v4 packet must name the exact persisted approval id. */
    public AgentContextPacket verifyApproval(
            Object rawPacket,
            AgentRuntimeDecision decision,
            UUID expectedTaskId,
            UUID expectedSessionId,
            @Nullable String expectedModelName,
            String expectedApprovalCheckpointDigest,
            UUID expectedApprovalId
    ) {
        return verifier.verifyApproval(
                rawPacket, decision, expectedTaskId, expectedSessionId, expectedModelName,
                expectedApprovalCheckpointDigest, expectedApprovalId, true, clock.instant(), false);
    }

    public void verifyCurrentAcl(AgentContextPacket packet, @Nullable RequestIdentity identity) {
        scope.verifyCurrentAcl(packet, identity);
    }

    public void verifyCurrentAcl(
            AgentContextPacket packet,
            @Nullable RequestIdentity identity,
            @Nullable WorkflowAclGrant workflowGrant
    ) {
        scope.verifyCurrentAcl(packet, identity, workflowGrant);
    }

    public void revalidateCurrentAcl(
            AgentContextPacket packet,
            WorkflowAclGrantResolver resolver
    ) {
        scope.revalidateCurrentAcl(packet, resolver);
    }

    public AgentContextPacket parse(Object raw) {
        return codec.parse(raw);
    }

    public String approvalCheckpointDigest(Map<String, Object> persistedContext) {
        return codec.approvalCheckpointDigest(persistedContext, CONTEXT_KEY);
    }

    public AgentDurableContextPacketSnapshot durableSnapshot(Object rawPacket) {
        AgentContextPacket packet = verify(parse(rawPacket), clock.instant());
        return codec.snapshot(packet);
    }

    public AgentContextPacket verifyDurableSnapshot(AgentDurableContextPacketSnapshot snapshot) {
        return verifier.verifySnapshot(snapshot, clock.instant());
    }

    public AgentContextPacket verifyClaimedDurableSnapshot(AgentDurableContextPacketSnapshot snapshot) {
        return verifier.verifySnapshotIntegrity(snapshot);
    }

    public Map<String, Object> attachClaimedToChildPayload(
            Map<String, Object> sourcePayload,
            AgentContextPacket packet
    ) {
        return scope.attachToChildPayload(sourcePayload, verifier.verifyIntegrity(packet));
    }

    /** Compatibility/test hook. Production paths use the service clock and database-clock consumption claim. */
    @Deprecated(forRemoval = false)
    public AgentContextPacket verify(AgentContextPacket packet, Instant now) {
        return verifier.verify(packet, now);
    }

    public Mono<AgentContextPacket> claimDurableDelegation(
            AgentDurableContextPacketSnapshot snapshot,
            UUID childExecutionId,
            UUID handleId,
            String operation
    ) {
        AgentContextPacket packet = verifyClaimedDurableSnapshot(snapshot);
        if (packet.purpose() != AgentContextPacket.Purpose.DELEGATION
                || !Objects.equals(packet.childExecutionId(), childExecutionId)
                || operation == null
                || !operation.matches("EXECUTE:[0-9a-f]{64}")) {
            return Mono.error(failure(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH,
                    "Delegation consumer or exact command digest differs from signed ContextPacket boundary"));
        }
        return claim(packet, snapshot, "DURABLE_DELEGATION", childExecutionId, handleId, operation);
    }

    public Mono<AgentContextPacket> claimApproval(
            AgentContextPacket packet,
            UUID approvalId,
            UUID taskId,
            String operation
    ) {
        AgentContextPacket verified = verifier.verifyIntegrity(packet);
        String expectedOperation = "APPROVE:" + verified.decisionDigest();
        if (verified.purpose() != AgentContextPacket.Purpose.APPROVAL_RESUME
                || !approvalId.equals(verified.delegationParentId())
                || !taskId.equals(verified.taskId())
                || !expectedOperation.equals(operation)) {
            return Mono.error(failure(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH,
                    "Approval receipt coordinates or decision digest differ from signed ContextPacket"));
        }
        AgentDurableContextPacketSnapshot snapshot = codec.snapshot(verified);
        return claim(verified, snapshot, "APPROVAL_RESUME", approvalId, taskId, operation);
    }

    public Mono<AgentContextPacket> claimRecovery(
            AgentDurableContextPacketSnapshot snapshot,
            UUID runId,
            UUID taskId,
            UUID sessionId,
            String recoverySeedDigest
    ) {
        AgentContextPacket packet = verifier.verifyRecovery(
                snapshot, runId, taskId, sessionId, recoverySeedDigest);
        return claim(packet, snapshot, "NATIVE_TRANSCRIPT_RECOVERY", runId, runId, "RESUME");
    }

    private Mono<AgentContextPacket> claim(
            AgentContextPacket packet,
            AgentDurableContextPacketSnapshot snapshot,
            String consumerType,
            UUID consumerId,
            UUID handleId,
            String operation
    ) {
        ContextPacketConsumptionPort port = consumptionPort;
        if (port == null) {
            return Mono.error(failure(
                    AgentContextPacketFailureCode.CONTEXT_PACKET_REPLAY_PROTECTION_UNAVAILABLE,
                    "Durable ContextPacket consumption receipt store is unavailable"));
        }
        ContextPacketConsumptionClaim claim = new ContextPacketConsumptionClaim(
                packet.packetId(), snapshot.digest(), packet.keyId(), packet.schemaVersion(),
                packet.purpose().name(), consumerType, consumerId, handleId, operation,
                packet.issuedAt(), packet.expiresAt());
        return port.claim(claim).thenReturn(packet);
    }

    private AgentContextPacket signAndVerify(AgentContextPacket unsigned) {
        return verifier.verify(signer.sign(unsigned), clock.instant());
    }

    private AgentContextPacketException failure(AgentContextPacketFailureCode code, String message) {
        return new AgentContextPacketException(code, message);
    }
}
