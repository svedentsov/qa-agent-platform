package com.svedentsov.qa.orchestration.runtime.delegation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContext;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeContextKeys;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadline;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentSubtaskService;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacket;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentDurableContextPacketSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import org.springframework.stereotype.Component;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrant;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Collection;
import java.util.UUID;

/**
 * Maps a live delegation to a redacted, versioned, restart-safe invocation and restores only after
 * both the durable command and the signed ContextPacket have been revalidated.
 */
@Component
public class AgentDurableDelegationInvocationMapper {

    static final int COMMAND_SCHEMA_VERSION = 3;
    private static final int LEGACY_COMMAND_SCHEMA_VERSION_V2 = 2;
    private static final int LEGACY_COMMAND_SCHEMA_VERSION_V1 = 1;
    private static final String INVOCATION_SCHEMA_VERSION = "3.0";
    private static final String KEY_SCHEMA_VERSION = "delegation:v1";

    private final ObjectMapper objectMapper;
    private final AgentContextPacketService contextPacketService;
    @Nullable
    private final WorkflowAclGrantResolver workflowAclGrantResolver;

    public AgentDurableDelegationInvocationMapper(
            ObjectMapper objectMapper,
            AgentContextPacketService contextPacketService
    ) {
        this(objectMapper, contextPacketService, null);
    }

    @Autowired
    public AgentDurableDelegationInvocationMapper(
            ObjectMapper objectMapper,
            AgentContextPacketService contextPacketService,
            WorkflowAclGrantResolver workflowAclGrantResolver
    ) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper")
                .copy()
                .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.contextPacketService = Objects.requireNonNull(contextPacketService, "contextPacketService");
        this.workflowAclGrantResolver = workflowAclGrantResolver;
    }

    public StableInvocationCoordinates stableCoordinates(
            AgentRuntimeState state,
            DelegationKind kind,
            Integer parallelIndex
    ) {
        DelegationKind delegationKind = Objects.requireNonNull(kind, "kind");
        AgentRuntimeCorrelationIds correlation = requireParentCorrelation(state);
        String slot = stableSlot(delegationKind, parallelIndex);
        String identity = String.join("|",
                correlation.sessionId().toString(),
                correlation.branchId().toString(),
                correlation.turnId().toString(),
                correlation.taskId().toString(),
                correlation.runId().toString(),
                Objects.requireNonNull(correlation.executionId(), "parent executionId").toString(),
                Objects.requireNonNull(correlation.toolCallId(), "parent toolCallId").toString(),
                delegationKind.name(),
                slot);
        String stableKey = KEY_SCHEMA_VERSION + ":" + sha256(identity) + ":"
                + delegationKind.name() + ":" + slot;
        UUID childExecutionId = delegationKind == DelegationKind.PARALLEL_GROUP
                ? null
                : deterministicCoordinate("delegation-child-execution-v1", stableKey, correlation);
        UUID childRunId = delegationKind == DelegationKind.PARALLEL_GROUP
                ? null
                : deterministicCoordinate(
                        "delegation-child-run-v1", stableKey, correlation, childExecutionId);
        return new StableInvocationCoordinates(stableKey, childRunId, childExecutionId);
    }

    public DelegationCommand childCommand(
            DelegationKind kind,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID parentExecutionId,
            UUID childExecutionId,
            AgentContext childContext,
            String runtimeQuery,
            String requestContext,
            String subtask,
            UUID parentHandleId,
            UUID groupHandleId,
            Integer parallelIndex,
            Instant availableAt,
            int maxAttempts
    ) {
        if (kind == DelegationKind.PARALLEL_GROUP) {
            throw new IllegalArgumentException("childCommand does not support PARALLEL_GROUP");
        }
        AgentRuntimeCorrelationIds parentCorrelation = requireParentCorrelation(state);
        validateParentExecution(parentCorrelation, parentExecutionId);
        StableInvocationCoordinates stable = stableCoordinates(state, kind, parallelIndex);
        if (!stable.childExecutionId().equals(childExecutionId)) {
            throw new IllegalArgumentException("childExecutionId must be derived from stable invocation identity");
        }
        String target = requireText(decision == null ? null : decision.target(), "target");
        AgentRuntimeCorrelationIds childCorrelation = AgentRuntimeCorrelationIds.from(childContext);
        validateChildCorrelation(
                parentCorrelation, childCorrelation, stable.childRunId(), childExecutionId);

        AgentContextPacket rawPacket = contextPacketService.verifyChildContext(childContext, target);
        if (rawPacket == null) {
            throw new IllegalStateException("durable delegation requires a signed ContextPacket");
        }
        AgentDurableContextPacketSnapshot packet = contextPacketService.durableSnapshot(rawPacket);
        validatePacket(rawPacket, parentCorrelation, parentExecutionId, childExecutionId, target);

        UniversalRequest parentRequest = state == null ? null : state.request();
        AgentRuntimeIsolationEnvelope isolation = isolation(childContext);
        InvocationPayload payload = new InvocationPayload(
                INVOCATION_SCHEMA_VERSION,
                kind.name(),
                parallelIndex,
                target,
                decision.type().name(),
                AgentRuntimeRedactor.redactNullableMap(
                        AgentRuntimeDecisionArgumentsSnapshot.from(decision).values()),
                AgentRuntimeRedactor.redactText(decision.rationale()),
                AgentRuntimeRedactor.redactText(requireText(runtimeQuery, "runtimeQuery")),
                AgentRuntimeRedactor.redactText(requireText(requestContext, "requestContext")),
                AgentRuntimeRedactor.redactText(requireText(subtask, "subtask")),
                parentRequest == null ? null : AgentRuntimeRedactor.redactText(parentRequest.modelName()),
                parentRequest == null || parentRequest.ragOptions() == null
                        ? null : parentRequest.ragOptions().topK(),
                parentRequest == null || parentRequest.ragOptions() == null
                        ? null : parentRequest.ragOptions().similarityThreshold(),
                parentRequest == null || parentRequest.ragOptions() == null
                        ? null : parentRequest.ragOptions().projectId(),
                childContext == null ? null : AgentRuntimeRedactor.redactText(childContext.traceId()),
                parentCorrelation.sessionId(),
                parentCorrelation.branchId(),
                parentCorrelation.turnId(),
                parentCorrelation.taskId(),
                parentCorrelation.runId(),
                parentExecutionId,
                parentCorrelation.toolCallId(),
                parentCorrelation.workspaceId(),
                stable.childRunId(),
                childExecutionId,
                integer(childContext, AgentSubtaskService.DELEGATION_DEPTH_KEY, 1),
                integer(childContext, AgentSubtaskService.MAX_DELEGATION_DEPTH_KEY, 1),
                bool(childContext, AgentSubtaskService.DELEGATED_APPROVAL_SATISFIED_KEY),
                text(childContext, AgentSubtaskService.DELEGATED_APPROVAL_ID_KEY),
                AgentRuntimeRedactor.redactValue(value(childContext, "inputRefs")),
                map(value(childContext, "subagentBudget")),
                isolation == null || isolation.mode() == null ? null : isolation.mode().name(),
                isolation == null ? "" : isolation.runtimeModeId(),
                isolation == null ? "" : isolation.runtimeModeFingerprint(),
                isolation == null ? "" : isolation.runtimeModeSelectedBy(),
                accessLease(state)
        );
        String commandJson = write(payload);
        String commandFingerprint = fingerprint(payload);
        DelegationContextEnvelope context = new DelegationContextEnvelope(
                packet.canonicalJson(),
                packet.digest(),
                packet.keyId(),
                packet.expiresAt(),
                packet.schemaVersion());
        DelegationTopology topology = kind == DelegationKind.PARALLEL_CHILD
                ? DelegationTopology.parallel(
                        childExecutionId,
                        parentHandleId,
                        Objects.requireNonNull(groupHandleId, "groupHandleId"),
                        Objects.requireNonNull(parallelIndex, "parallelIndex"))
                : DelegationTopology.child(childExecutionId, parentHandleId);
        return new DelegationCommand(
                stable.stableKey(),
                sha256(stable.stableKey() + "|" + commandFingerprint + "|" + packet.digest()),
                kind,
                parent(parentCorrelation, parentExecutionId),
                topology,
                target,
                commandJson,
                COMMAND_SCHEMA_VERSION,
                commandFingerprint,
                context,
                Objects.requireNonNull(availableAt, "availableAt"),
                maxAttempts);
    }

    public DelegationCommand parallelGroupCommand(
            AgentRuntimeState state,
            UUID parentExecutionId,
            int expectedChildCount,
            Instant availableAt,
            int maxAttempts
    ) {
        AgentRuntimeCorrelationIds correlation = requireParentCorrelation(state);
        validateParentExecution(correlation, parentExecutionId);
        StableInvocationCoordinates stable = stableCoordinates(
                state,
                DelegationKind.PARALLEL_GROUP,
                null);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("schemaVersion", INVOCATION_SCHEMA_VERSION);
        payload.put("kind", DelegationKind.PARALLEL_GROUP.name());
        payload.put("expectedChildCount", expectedChildCount);
        payload.put("sessionId", correlation.sessionId());
        payload.put("branchId", correlation.branchId());
        payload.put("turnId", correlation.turnId());
        payload.put("taskId", correlation.taskId());
        payload.put("parentRunId", correlation.runId());
        payload.put("parentExecutionId", parentExecutionId);
        payload.put("parentToolCallId", correlation.toolCallId());
        if (correlation.workspaceId() != null) {
            payload.put("workspaceId", correlation.workspaceId());
        }
        String commandJson = write(payload);
        String commandFingerprint = fingerprint(payload);
        return new DelegationCommand(
                stable.stableKey(),
                sha256(stable.stableKey() + "|" + commandFingerprint),
                DelegationKind.PARALLEL_GROUP,
                parent(correlation, parentExecutionId),
                DelegationTopology.parallelGroup(expectedChildCount),
                null,
                commandJson,
                COMMAND_SCHEMA_VERSION,
                commandFingerprint,
                null,
                Objects.requireNonNull(availableAt, "availableAt"),
                maxAttempts);
    }

    RestoredInvocation restore(DelegationClaim claim) {
        DelegationClaim durable = Objects.requireNonNull(claim, "claim");
        boolean currentCommand = durable.commandSchemaVersion() == COMMAND_SCHEMA_VERSION;
        boolean legacyCommand = durable.commandSchemaVersion() == LEGACY_COMMAND_SCHEMA_VERSION_V2
                || durable.commandSchemaVersion() == LEGACY_COMMAND_SCHEMA_VERSION_V1;
        if (!currentCommand && !legacyCommand) {
            throw new IllegalArgumentException("unsupported durable delegation command version");
        }
        InvocationPayload payload = read(durable.commandJson(), InvocationPayload.class);
        boolean matchingPayloadVersion = invocationSchemaVersion(
                durable.commandSchemaVersion()).equals(payload.schemaVersion());
        if (!matchingPayloadVersion
                || !durable.commandFingerprint().equals(
                        fingerprint(read(durable.commandJson(), Object.class)))) {
            throw new IllegalArgumentException("durable delegation command fingerprint mismatch");
        }
        validatePayloadAgainstClaim(payload, durable);

        DelegationContextEnvelope context = durable.context();
        AgentContextPacket packet = contextPacketService.verifyClaimedDurableSnapshot(
                new AgentDurableContextPacketSnapshot(
                        context.packetJson(),
                        context.digest(),
                        context.keyId(),
                        context.schemaVersion(),
                        context.expiresAt()));
        validatePacket(
                packet,
                payload.parentCorrelation(),
                payload.parentExecutionId(),
                payload.childExecutionId(),
                payload.target());

        UUID runtimeChildRunId = currentCommand ? payload.childRunId() : payload.parentRunId();
        UUID durableResultChildRunId = currentCommand
                ? payload.childRunId() : payload.childExecutionId();
        AgentRuntimeCorrelationIds childCorrelation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(payload.sessionId()),
                        new AgentRuntimeCorrelationIds.BranchId(payload.branchId()),
                        new AgentRuntimeCorrelationIds.TurnId(payload.turnId())),
                new AgentRuntimeCorrelationIds.TaskId(payload.taskId()),
                new AgentRuntimeCorrelationIds.RunId(runtimeChildRunId),
                new AgentRuntimeCorrelationIds.ExecutionId(payload.childExecutionId()),
                payload.workspaceId() == null
                        ? null : new AgentRuntimeCorrelationIds.WorkspaceId(payload.workspaceId()));
        InteractionMode parentMode = enumValue(InteractionMode.class, payload.parentInteractionMode());
        AgentRuntimeIsolationEnvelope baseIsolation = new AgentRuntimeIsolationEnvelope(
                payload.sessionId(),
                null,
                null,
                List.of(),
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                parentMode,
                CapabilityProfile.AGENT,
                "durable-delegation",
                payload.runtimeModeId(),
                payload.runtimeModeFingerprint(),
                payload.runtimeModeSelectedBy());
        Map<String, Object> basePayload = new LinkedHashMap<>();
        WorkflowSecurityContext.withoutReserved(payload.decisionArguments())
                .forEach(basePayload::putIfAbsent);
        basePayload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, childCorrelation);
        basePayload.put(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, baseIsolation);
        basePayload.put(AgentRuntimeContextKeys.QUESTION, payload.subtask());
        basePayload.put(AgentRuntimeContextKeys.CONTEXT, payload.requestContext());
        basePayload.put(AgentRuntimeContextKeys.SUBTASK, payload.subtask());
        basePayload.put("inputRefs", payload.inputRefs());
        basePayload.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, payload.parentExecutionId().toString());
        basePayload.put(AgentRuntimeContextKeys.CHILD_EXECUTION_ID, payload.childExecutionId().toString());
        basePayload.put(AgentRuntimeContextKeys.PARENT_TRACE_ID, payload.traceId());
        basePayload.put("subagentTarget", payload.target());
        basePayload.put(AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, CapabilityProfile.AGENT.name());
        basePayload.put(AgentSubtaskService.DELEGATED_RUNTIME_KEY, true);
        basePayload.put(AgentSubtaskService.DELEGATION_DEPTH_KEY, payload.delegationDepth());
        basePayload.put(AgentSubtaskService.MAX_DELEGATION_DEPTH_KEY, payload.maxDelegationDepth());
        basePayload.put("subagentBudget", payload.subagentBudget());
        basePayload.put(AgentRuntimeDeadline.CONTEXT_KEY, packet.remainingBudget().deadline().toString());
        if (payload.accessLease() != null) {
            basePayload.put(AgentTurnContextBuilder.IAM_ACCESS_LEASE_KEY, payload.accessLease());
        }
        Map<String, Object> decisionSnapshot = new LinkedHashMap<>();
        decisionSnapshot.put("type", payload.decisionType());
        decisionSnapshot.put("target", payload.target());
        decisionSnapshot.put("rationale", payload.decisionRationale());
        basePayload.put(AgentRuntimeContextKeys.AGENT_RUNTIME_DECISION, decisionSnapshot);
        if (payload.approvalSatisfied()) {
            basePayload.put(AgentSubtaskService.DELEGATED_APPROVAL_SATISFIED_KEY, true);
            basePayload.put(AgentSubtaskService.DELEGATED_APPROVAL_TARGET_KEY, payload.target());
            putIfText(basePayload, AgentSubtaskService.DELEGATED_APPROVAL_ID_KEY, payload.approvalId());
        }
        Map<String, Object> signedPayload = contextPacketService.attachClaimedToChildPayload(basePayload, packet);
        AgentContext childContext = new AgentContext(payload.sessionId(), payload.traceId(), signedPayload);
        contextPacketService.verifyClaimedChildContext(childContext, payload.target());

        AgentRuntimeDecision decision = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.valueOf(payload.decisionType()),
                payload.target(),
                payload.decisionArguments(),
                payload.decisionRationale());
        UniversalRequest.RagOptions rag = payload.ragTopK() == null
                && payload.ragSimilarityThreshold() == null
                && payload.ragProjectId() == null
                ? null
                : new UniversalRequest.RagOptions(
                        payload.ragProjectId(), payload.ragTopK(), payload.ragSimilarityThreshold());
        UniversalRequest request = new UniversalRequest(
                payload.runtimeQuery(),
                payload.sessionId(),
                payload.turnId(),
                payload.requestContext(),
                null,
                rag,
                null,
                null,
                null,
                null,
                List.of(new AgentInvocationDto(
                        payload.target(),
                        payload.target(),
                        "durable delegated specialist",
                        null,
                        payload.modelName(),
                        null,
                        List.of(),
                        false)),
                payload.modelName(),
                InteractionMode.AGENT);
        return new RestoredInvocation(
                durable.handleId(),
                decision,
                request,
                childContext,
                payload.target(),
                payload.parentExecutionId(),
                durableResultChildRunId,
                payload.childExecutionId(),
                payload.accessLease());
    }

    Mono<RestoredInvocation> restoreClaimed(DelegationClaim claim) {
        DelegationClaim durable = Objects.requireNonNull(claim, "claim");
        DelegationContextEnvelope context = Objects.requireNonNull(durable.context(), "context");
        AgentDurableContextPacketSnapshot snapshot = new AgentDurableContextPacketSnapshot(
                context.packetJson(),
                context.digest(),
                context.keyId(),
                context.schemaVersion(),
                context.expiresAt());
        return contextPacketService.claimDurableDelegation(
                        snapshot,
                        Objects.requireNonNull(durable.topology().childExecutionId(), "childExecutionId"),
                        durable.handleId(),
                        "EXECUTE:" + durable.commandFingerprint()
                )
                .flatMap(packet -> Mono.fromCallable(() -> {
                    if (workflowAclGrantResolver == null) {
                        throw new IllegalStateException(
                                "durable delegation requires current ACL revalidation");
                    }
                    contextPacketService.revalidateCurrentAcl(packet, workflowAclGrantResolver);
                    return restore(durable);
                }));
    }

    public boolean authorityEquivalent(
            DelegationCommand requested,
            DelegationCommandSnapshot existing
    ) {
        if (requested == null || existing == null || existing.handle() == null
                || requested.context() == null || existing.context() == null) {
            return false;
        }
        if (!requested.delegationKey().equals(existing.handle().delegationKey())
                || requested.kind() != existing.handle().kind()
                || !requested.parent().equals(existing.handle().parent())
                || !Objects.equals(requested.target(), existing.handle().target())
                || !requested.commandFingerprint().equals(existing.handle().commandFingerprint())
                || !fingerprint(read(requested.commandJson(), Object.class))
                        .equals(fingerprint(read(existing.commandJson(), Object.class)))) {
            return false;
        }
        AgentContextPacket fresh = verify(requested.context());
        AgentContextPacket persisted = verify(existing.context());
        return fresh.purpose() == persisted.purpose()
                && fresh.sessionId().equals(persisted.sessionId())
                && fresh.branchId().equals(persisted.branchId())
                && fresh.turnId().equals(persisted.turnId())
                && fresh.taskId().equals(persisted.taskId())
                && fresh.parentRunId().equals(persisted.parentRunId())
                && Objects.equals(fresh.parentExecutionId(), persisted.parentExecutionId())
                && fresh.delegationParentId().equals(persisted.delegationParentId())
                && fresh.parentToolCallId().equals(persisted.parentToolCallId())
                && Objects.equals(fresh.childExecutionId(), persisted.childExecutionId())
                && Objects.equals(fresh.workspaceId(), persisted.workspaceId())
                && fresh.delegatedTarget().equals(persisted.delegatedTarget())
                && fresh.allowedSources().equals(persisted.allowedSources())
                && fresh.evidence().equals(persisted.evidence())
                && fresh.aclScope().equals(persisted.aclScope())
                && fresh.capabilityScope().equals(persisted.capabilityScope())
                && fresh.toolsetScope().equals(persisted.toolsetScope())
                && sameBudgetAuthority(fresh.remainingBudget(), persisted.remainingBudget())
                && !fresh.allowScopeExpansion()
                && !persisted.allowScopeExpansion();
    }

    public void verifyExistingAuthority(
            DelegationCommandSnapshot existing,
            AgentRuntimeState currentState
    ) {
        if (existing == null || existing.context() == null) {
            throw new IllegalArgumentException("existing executable delegation has no signed context");
        }
        AgentContextPacket packet = verify(existing.context());
        Map<String, Object> payload = currentState == null || currentState.context() == null
                ? Map.of() : currentState.context().payload();
        Map<String, Object> identityValues = stringMap(payload.get("requestIdentity"));
        List<String> basePermissions = identityValues.containsKey("basePermissions")
                ? strings(identityValues.get("basePermissions"))
                : strings(identityValues.get("permissions"));
        RequestIdentity identity = new RequestIdentity(
                nullableText(identityValues.get("username")),
                nullableText(identityValues.get("userId")),
                strings(identityValues.get("roles")),
                basePermissions,
                strings(identityValues.get("projectIds")),
                strings(identityValues.get("tenantIds")),
                trustLevel(identityValues.get("trustLevel")));
        WorkflowAclGrant grant = new WorkflowAclGrant(
                strings(identityValues.get("workflowGrantPermissions")),
                strings(payload.get("authorizedReadScopes")),
                strings(payload.get("authorizedWriteScopes")),
                strings(identityValues.get("workflowAclGrantProvenance")));
        contextPacketService.verifyCurrentAcl(packet, identity, grant);
    }

    private AgentContextPacket verify(DelegationContextEnvelope context) {
        return contextPacketService.verifyDurableSnapshot(new AgentDurableContextPacketSnapshot(
                context.packetJson(),
                context.digest(),
                context.keyId(),
                context.schemaVersion(),
                context.expiresAt()));
    }

    private static boolean sameBudgetAuthority(
            AgentContextPacket.RemainingBudget left,
            AgentContextPacket.RemainingBudget right
    ) {
        return left.maxSteps() == right.maxSteps()
                && left.maxCapabilityCalls() == right.maxCapabilityCalls()
                && left.maxDurationMs() == right.maxDurationMs()
                && left.maxEstimatedTokens() == right.maxEstimatedTokens();
    }

    private void validatePayloadAgainstClaim(InvocationPayload payload, DelegationClaim claim) {
        DelegationParentCoordinates parent = claim.parent();
        DelegationTopology topology = claim.topology();
        boolean exact = claim.kind().name().equals(payload.kind())
                && Objects.equals(claim.target(), payload.target())
                && Objects.equals(topology.parallelIndex(), payload.parallelIndex())
                && Objects.equals(topology.childExecutionId(), payload.childExecutionId())
                && parent.parentExecutionId().equals(payload.parentExecutionId())
                && parent.sessionId().equals(payload.sessionId())
                && parent.branchId().equals(payload.branchId())
                && parent.turnId().equals(payload.turnId())
                && parent.parentMessageId().equals(payload.turnId())
                && parent.parentRunId().equals(payload.parentRunId())
                && parent.taskId().equals(payload.taskId())
                && validChildRunCoordinates(payload, claim);
        if (!exact) {
            throw new IllegalArgumentException("durable delegation command coordinates mismatch");
        }
    }

    private static boolean validChildRunCoordinates(
            InvocationPayload payload,
            DelegationClaim claim
    ) {
        if (claim.commandSchemaVersion() == LEGACY_COMMAND_SCHEMA_VERSION_V1
                || claim.commandSchemaVersion() == LEGACY_COMMAND_SCHEMA_VERSION_V2) {
            return invocationSchemaVersion(claim.commandSchemaVersion()).equals(payload.schemaVersion())
                    && payload.childRunId() == null;
        }
        if (claim.commandSchemaVersion() != COMMAND_SCHEMA_VERSION
                || !INVOCATION_SCHEMA_VERSION.equals(payload.schemaVersion())
                || payload.childRunId() == null
                || payload.childExecutionId() == null
                || payload.childRunId().equals(payload.childExecutionId())
                || payload.childRunId().equals(payload.parentRunId())) {
            return false;
        }
        UUID expected = deterministicCoordinate(
                "delegation-child-run-v1",
                claim.delegationKey(),
                payload.parentCorrelation(),
                payload.childExecutionId());
        return expected.equals(payload.childRunId());
    }

    private static String invocationSchemaVersion(int commandSchemaVersion) {
        return switch (commandSchemaVersion) {
            case LEGACY_COMMAND_SCHEMA_VERSION_V1 -> "1.0";
            case LEGACY_COMMAND_SCHEMA_VERSION_V2 -> "2.0";
            case COMMAND_SCHEMA_VERSION -> INVOCATION_SCHEMA_VERSION;
            default -> throw new IllegalArgumentException(
                    "unsupported durable delegation command version");
        };
    }

    private static void validatePacket(
            AgentContextPacket packet,
            AgentRuntimeCorrelationIds parent,
            UUID parentExecutionId,
            UUID childExecutionId,
            String target
    ) {
        boolean exact = packet.purpose() == AgentContextPacket.Purpose.DELEGATION
                && packet.sessionId().equals(parent.sessionId())
                && packet.branchId().equals(parent.branchId())
                && packet.turnId().equals(parent.turnId())
                && packet.taskId().equals(parent.taskId())
                && packet.parentRunId().equals(parent.runId())
                && Objects.equals(packet.parentExecutionId(), parentExecutionId)
                && packet.delegationParentId().equals(parentExecutionId)
                && packet.parentToolCallId().equals(parent.toolCallId())
                && Objects.equals(packet.childExecutionId(), childExecutionId)
                && Objects.equals(packet.workspaceId(), parent.workspaceId())
                && packet.delegatedTarget().equals(target)
                && !packet.allowScopeExpansion();
        if (!exact) {
            throw new IllegalArgumentException("signed ContextPacket delegation coordinates mismatch");
        }
    }

    private static DelegationParentCoordinates parent(
            AgentRuntimeCorrelationIds correlation,
            UUID parentExecutionId
    ) {
        return new DelegationParentCoordinates(
                parentExecutionId,
                correlation.sessionId(),
                correlation.branchId(),
                correlation.turnId(),
                correlation.turnId(),
                correlation.runId(),
                correlation.taskId());
    }

    private static AgentRuntimeCorrelationIds requireParentCorrelation(AgentRuntimeState state) {
        AgentRuntimeCorrelationIds correlation = state == null
                ? null : AgentRuntimeCorrelationIds.from(state.context());
        if (correlation == null
                || correlation.executionId() == null
                || correlation.toolCallId() == null) {
            throw new IllegalArgumentException(
                    "durable delegation requires typed execution and tool-call correlation coordinates");
        }
        return correlation;
    }

    private static void validateParentExecution(
            AgentRuntimeCorrelationIds correlation,
            UUID parentExecutionId
    ) {
        if (!Objects.equals(correlation.executionId(), parentExecutionId)) {
            throw new IllegalArgumentException("parent execution differs from typed correlation");
        }
    }

    private static void validateChildCorrelation(
            AgentRuntimeCorrelationIds parent,
            AgentRuntimeCorrelationIds child,
            UUID childRunId,
            UUID childExecutionId
    ) {
        boolean exact = child != null
                && parent.sessionId().equals(child.sessionId())
                && parent.branchId().equals(child.branchId())
                && parent.turnId().equals(child.turnId())
                && parent.taskId().equals(child.taskId())
                && childRunId.equals(child.runId())
                && !parent.runId().equals(child.runId())
                && Objects.equals(parent.workspaceId(), child.workspaceId())
                && childExecutionId.equals(child.executionId())
                && child.toolCallId() == null;
        if (!exact) {
            throw new IllegalArgumentException("child context correlation is not an exact narrowed copy");
        }
    }

    private static String stableSlot(DelegationKind kind, Integer parallelIndex) {
        if (kind == DelegationKind.PARALLEL_CHILD) {
            if (parallelIndex == null || parallelIndex < 0) {
                throw new IllegalArgumentException("PARALLEL_CHILD requires a non-negative index");
            }
            return Integer.toString(parallelIndex);
        }
        if (parallelIndex != null) {
            throw new IllegalArgumentException("parallelIndex is reserved for PARALLEL_CHILD");
        }
        return kind == DelegationKind.PARALLEL_GROUP ? "group" : "single";
    }

    private static UUID deterministicCoordinate(
            String scope,
            String stableKey,
            AgentRuntimeCorrelationIds correlation,
            UUID... additionallyReserved
    ) {
        for (int salt = 0; salt < 8; salt++) {
            UUID candidate = UUID.nameUUIDFromBytes(
                    (scope + ":" + stableKey + ":" + salt).getBytes(StandardCharsets.UTF_8));
            Set<UUID> reserved = new java.util.LinkedHashSet<>(Set.of(
                    correlation.sessionId(),
                    correlation.branchId(),
                    correlation.turnId(),
                    correlation.taskId(),
                    correlation.runId(),
                    correlation.executionId(),
                    correlation.toolCallId()));
            if (additionallyReserved != null) {
                java.util.Collections.addAll(reserved, additionallyReserved);
            }
            if (!reserved.contains(candidate)
                    && (correlation.workspaceId() == null || !correlation.workspaceId().equals(candidate))) {
                return candidate;
            }
        }
        throw new IllegalStateException("could not derive a non-conflated child execution coordinate");
    }

    private String fingerprint(Object value) {
        return sha256(write(value));
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("durable delegation invocation cannot be serialized", error);
        }
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("durable delegation invocation cannot be deserialized", error);
        }
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static AgentRuntimeIsolationEnvelope isolation(AgentContext context) {
        Object value = value(context, AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY);
        return value instanceof AgentRuntimeIsolationEnvelope envelope ? envelope : null;
    }

    private BackgroundAuthorizationLease accessLease(AgentRuntimeState state) {
        Object value = state == null || state.context() == null || state.context().payload() == null
                ? null : state.context().payload().get(AgentTurnContextBuilder.IAM_ACCESS_LEASE_KEY);
        if (value == null) {
            return null;
        }
        if (value instanceof BackgroundAuthorizationLease lease) {
            return lease;
        }
        try {
            return objectMapper.convertValue(value, BackgroundAuthorizationLease.class);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("durable delegation contains an invalid IAM access lease", error);
        }
    }

    private static Object value(AgentContext context, String key) {
        return context == null || context.payload() == null ? null : context.payload().get(key);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        if (!(value instanceof Map<?, ?> source)) {
            return Map.of();
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, item) -> copy.put(String.valueOf(key), AgentRuntimeRedactor.redactValue(
                String.valueOf(key), item)));
        return Map.copyOf(copy);
    }

    private static Map<String, Object> stringMap(Object value) {
        if (!(value instanceof Map<?, ?> source)) {
            return Map.of();
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, item) -> copy.put(String.valueOf(key), item));
        return copy;
    }

    private static List<String> strings(Object value) {
        if (!(value instanceof Collection<?> values)) {
            return value == null ? List.of() : List.of(String.valueOf(value));
        }
        return values.stream()
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .filter(item -> !item.isBlank())
                .toList();
    }

    private static String nullableText(Object value) {
        String text = value == null ? null : value.toString().trim();
        return text == null || text.isEmpty() ? null : text;
    }

    private static RequestIdentity.TrustLevel trustLevel(Object value) {
        String text = nullableText(value);
        if (text == null) {
            return RequestIdentity.TrustLevel.CLIENT_ASSERTED;
        }
        try {
            return RequestIdentity.TrustLevel.valueOf(text);
        } catch (IllegalArgumentException ignored) {
            return RequestIdentity.TrustLevel.CLIENT_ASSERTED;
        }
    }

    private static int integer(AgentContext context, String key, int fallback) {
        Object value = value(context, key);
        if (value instanceof Number number) {
            return Math.max(0, number.intValue());
        }
        try {
            return value == null ? fallback : Math.max(0, Integer.parseInt(value.toString()));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static boolean bool(AgentContext context, String key) {
        Object value = value(context, key);
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(Objects.toString(value, "false"));
    }

    private static String text(AgentContext context, String key) {
        Object value = value(context, key);
        return value == null ? null : AgentRuntimeRedactor.redactText(value.toString());
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value.trim();
    }

    private static void putIfText(Map<String, Object> values, String key, String value) {
        if (value != null && !value.isBlank()) {
            values.put(key, value);
        }
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public record StableInvocationCoordinates(
            String stableKey,
            UUID childRunId,
            UUID childExecutionId
    ) {
        public StableInvocationCoordinates {
            stableKey = requireText(stableKey, "stableKey");
            if ((childRunId == null) != (childExecutionId == null)) {
                throw new IllegalArgumentException(
                        "child run and execution coordinates must either both be present or both be absent");
            }
            if (childRunId != null && childRunId.equals(childExecutionId)) {
                throw new IllegalArgumentException("child run and execution coordinates must be independent");
            }
        }
    }

    public record RestoredInvocation(
            UUID handleId,
            AgentRuntimeDecision decision,
            UniversalRequest request,
            AgentContext context,
            String target,
            UUID parentExecutionId,
            UUID childRunId,
            UUID childExecutionId,
            BackgroundAuthorizationLease accessLease
    ) {
        public RestoredInvocation {
            Objects.requireNonNull(handleId, "handleId");
            Objects.requireNonNull(decision, "decision");
            Objects.requireNonNull(request, "request");
            Objects.requireNonNull(context, "context");
            target = requireText(target, "target");
            Objects.requireNonNull(parentExecutionId, "parentExecutionId");
            Objects.requireNonNull(childRunId, "childRunId");
            Objects.requireNonNull(childExecutionId, "childExecutionId");
        }
    }

    private record InvocationPayload(
            String schemaVersion,
            String kind,
            Integer parallelIndex,
            String target,
            String decisionType,
            Map<String, Object> decisionArguments,
            String decisionRationale,
            String runtimeQuery,
            String requestContext,
            String subtask,
            String modelName,
            Integer ragTopK,
            Double ragSimilarityThreshold,
            UUID ragProjectId,
            String traceId,
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID taskId,
            UUID parentRunId,
            UUID parentExecutionId,
            UUID parentToolCallId,
            UUID workspaceId,
            UUID childRunId,
            UUID childExecutionId,
            int delegationDepth,
            int maxDelegationDepth,
            boolean approvalSatisfied,
            String approvalId,
            Object inputRefs,
            Map<String, Object> subagentBudget,
            String parentInteractionMode,
            String runtimeModeId,
            String runtimeModeFingerprint,
            String runtimeModeSelectedBy,
            BackgroundAuthorizationLease accessLease
    ) {
        private AgentRuntimeCorrelationIds parentCorrelation() {
            AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                    new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                            new AgentRuntimeCorrelationIds.SessionId(sessionId),
                            new AgentRuntimeCorrelationIds.BranchId(branchId),
                            new AgentRuntimeCorrelationIds.TurnId(turnId)),
                    new AgentRuntimeCorrelationIds.TaskId(taskId),
                    new AgentRuntimeCorrelationIds.RunId(parentRunId),
                    new AgentRuntimeCorrelationIds.ExecutionId(parentExecutionId),
                    workspaceId == null ? null : new AgentRuntimeCorrelationIds.WorkspaceId(workspaceId));
            return correlation.withToolCallId(new AgentRuntimeCorrelationIds.ToolCallId(parentToolCallId));
        }
    }
}
