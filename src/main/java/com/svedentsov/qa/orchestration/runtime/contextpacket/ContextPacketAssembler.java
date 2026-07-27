package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeBudget;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceLedgerService;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceRecord;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedEvidenceCoordinator;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import org.springframework.lang.Nullable;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/** Builds unsigned, bounded authority envelopes from typed runtime state. */
final class ContextPacketAssembler {

    static final String RECOVERY_TARGET = "runtime-recovery";
    private static final Set<String> READ_ONLY_CHILD_CAPABILITIES = Set.of(
            "CALL_RAG", "SOURCE_LIST", "SOURCE_RESOLVE", "SOURCE_READ", "SOURCE_SEARCH",
            "SESSION_SEARCH", "CAPABILITY_SEARCH", "CAPABILITY_DESCRIBE", "SKILL_VIEW"
    );

    private final ContextPacketCodec codec;
    private final ContextPacketLimitPolicy limits;
    @Nullable
    private final AgentRuntimeEvidenceLedgerService evidenceLedger;
    private final Clock clock;
    private final OrchestrationIdSource idSource;

    ContextPacketAssembler(
            ContextPacketCodec codec,
            ContextPacketLimitPolicy limits,
            @Nullable AgentRuntimeEvidenceLedgerService evidenceLedger,
            Clock clock,
            OrchestrationIdSource idSource
    ) {
        this.codec = Objects.requireNonNull(codec, "codec");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.evidenceLedger = evidenceLedger;
        this.clock = Objects.requireNonNull(clock, "clock");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    Mono<AgentContextPacket> delegation(
            String keyId,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID delegationParentId,
            UUID childExecutionId,
            String requestedDeliverable
    ) {
        return assemble(
                keyId,
                AgentContextPacket.HARDENED_SCHEMA_VERSION,
                AgentContextPacket.Purpose.DELEGATION,
                decision,
                state,
                delegationParentId,
                childExecutionId,
                requestedDeliverable,
                limits.delegationTtl(),
                "",
                ""
        );
    }

    Mono<AgentContextPacket> approval(
            String keyId,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            UUID approvalId,
            String approvalCheckpointDigest
    ) {
        AgentRuntimeCorrelationIds correlation = correlation(state);
        UUID childExecution = correlation == null || correlation.executionId() == null
                ? taskId : correlation.executionId();
        return assemble(
                keyId,
                AgentContextPacket.HARDENED_SCHEMA_VERSION,
                AgentContextPacket.Purpose.APPROVAL_RESUME,
                decision,
                state,
                approvalId,
                childExecution,
                decision == null ? "approved runtime action" : firstText(decision.rationale(), decision.target()),
                limits.approvalTtl(),
                approvalCheckpointDigest,
                ""
        );
    }

    Mono<AgentContextPacket> legacyApproval(
            String keyId,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            String approvalCheckpointDigest,
            boolean authorityBound
    ) {
        AgentRuntimeCorrelationIds correlation = correlation(state);
        UUID childExecution = correlation == null || correlation.executionId() == null
                ? taskId : correlation.executionId();
        return assemble(
                keyId,
                authorityBound
                        ? AgentContextPacket.AUTHORITY_BOUND_SCHEMA_VERSION
                        : AgentContextPacket.MODEL_BOUND_APPROVAL_SCHEMA_VERSION,
                AgentContextPacket.Purpose.APPROVAL_RESUME,
                decision,
                state,
                taskId,
                childExecution,
                decision == null ? "approved runtime action" : firstText(decision.rationale(), decision.target()),
                limits.approvalTtl(),
                authorityBound ? approvalCheckpointDigest : "",
                ""
        );
    }

    Mono<AgentContextPacket> recovery(
            String keyId,
            AgentRuntimeState state,
            String recoverySeedDigest
    ) {
        String digest = requireSha256(recoverySeedDigest, "recoverySeedDigest");
        AgentRuntimeCorrelationIds correlation = requireCorrelation(state, false);
        return assemble(
                keyId,
                AgentContextPacket.HARDENED_SCHEMA_VERSION,
                AgentContextPacket.Purpose.RECOVERY_RESUME,
                null,
                state,
                correlation.runId(),
                correlation.executionId(),
                "resume exact durable runtime transcript",
                limits.recoveryTtl(),
                "",
                digest
        );
    }

    String decisionDigest(AgentRuntimeDecision decision) {
        Map<String, Object> snapshot = new TreeMap<>();
        snapshot.put("type", decision == null || decision.type() == null ? "" : decision.type().name());
        snapshot.put("target", decision == null ? "" : Objects.toString(decision.target(), ""));
        snapshot.put("arguments", decision == null ? Map.of()
                : AgentRuntimeDecisionArgumentsSnapshot.from(decision).values());
        snapshot.put("rationale", decision == null ? "" : Objects.toString(decision.rationale(), ""));
        return codec.sha256(codec.canonicalBytes(snapshot));
    }

    String approvalDecisionDigest(AgentRuntimeDecision decision, @Nullable String modelName) {
        Map<String, Object> snapshot = new TreeMap<>();
        snapshot.put("digestVersion", "approval-decision-v2");
        snapshot.put("type", decision == null || decision.type() == null ? "" : decision.type().name());
        snapshot.put("target", decision == null ? "" : Objects.toString(decision.target(), ""));
        snapshot.put("arguments", decision == null ? Map.of()
                : AgentRuntimeDecisionArgumentsSnapshot.from(decision).values());
        snapshot.put("rationale", decision == null ? "" : Objects.toString(decision.rationale(), ""));
        snapshot.put("requestModelName", normalizedModelName(modelName));
        return codec.sha256(codec.canonicalBytes(snapshot));
    }

    private Mono<AgentContextPacket> assemble(
            String keyId,
            String schemaVersion,
            AgentContextPacket.Purpose purpose,
            @Nullable AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID boundaryHandleId,
            @Nullable UUID childExecutionId,
            String requestedDeliverable,
            Duration ttl,
            String approvalCheckpointDigest,
            String recoverySeedDigest
    ) {
        return Mono.defer(() -> {
            AgentRuntimeCorrelationIds correlation = requireCorrelation(
                    state, purpose != AgentContextPacket.Purpose.RECOVERY_RESUME);
            List<SourceHandle> sources = boundSources(state);
            List<UUID> evidenceIds = committedEvidenceIds(state);
            Mono<List<AgentRuntimeEvidenceRecord>> evidence = evidenceIds.isEmpty()
                    ? Mono.just(List.of())
                    : evidenceFor(correlation, evidenceIds);
            return evidence.map(records -> packet(
                    keyId, schemaVersion, purpose, decision, state, correlation, boundaryHandleId, childExecutionId,
                    requestedDeliverable, ttl, sources, records, approvalCheckpointDigest,
                    recoverySeedDigest));
        });
    }

    private AgentContextPacket packet(
            String keyId,
            String schemaVersion,
            AgentContextPacket.Purpose purpose,
            @Nullable AgentRuntimeDecision decision,
            AgentRuntimeState state,
            AgentRuntimeCorrelationIds correlation,
            UUID boundaryHandleId,
            @Nullable UUID childExecutionId,
            String requestedDeliverable,
            Duration ttl,
            List<SourceHandle> sources,
            List<AgentRuntimeEvidenceRecord> evidence,
            String approvalCheckpointDigest,
            String recoverySeedDigest
    ) {
        Instant issuedAt = clock.instant();
        Instant expiresAt = issuedAt.plus(ttl);
        List<AgentContextPacket.SourceGrant> sourceGrants = sources.stream()
                .map(AgentContextPacket.SourceGrant::from)
                .toList();
        List<AgentContextPacket.EvidenceGrant> evidenceGrants = evidence.stream()
                .map(record -> evidenceGrant(record, correlation, sourceGrants))
                .toList();
        boolean approval = purpose == AgentContextPacket.Purpose.APPROVAL_RESUME;
        String modelName = approval
                ? normalizedModelName(state == null || state.request() == null
                ? null : state.request().modelName())
                : "";
        String target = purpose == AgentContextPacket.Purpose.RECOVERY_RESUME
                ? RECOVERY_TARGET
                : requireText(decision == null ? null : decision.target(), "delegated target");
        String subjectDigest = purpose == AgentContextPacket.Purpose.RECOVERY_RESUME
                ? recoverySeedDigest
                : approval
                ? approvalDecisionDigest(decision, modelName)
                : decisionDigest(decision);
        List<String> capabilityScope = purpose == AgentContextPacket.Purpose.RECOVERY_RESUME
                ? allCapabilities(state)
                : capabilityScope(state, decision);
        return new AgentContextPacket(
                schemaVersion,
                idSource.next("agent-context-packet"),
                purpose,
                requireText(keyId, "keyId"),
                issuedAt,
                expiresAt,
                correlation.sessionId(),
                correlation.branchId(),
                correlation.turnId(),
                correlation.taskId(),
                correlation.runId(),
                correlation.executionId(),
                Objects.requireNonNull(boundaryHandleId, "boundaryHandleId"),
                purpose == AgentContextPacket.Purpose.RECOVERY_RESUME ? correlation.toolCallId()
                        : Objects.requireNonNull(correlation.toolCallId(), "parentToolCallId"),
                childExecutionId,
                correlation.workspaceId(),
                target,
                requireText(limits.boundedDeliverable(requestedDeliverable), "requested deliverable"),
                modelName,
                subjectDigest,
                approval && !AgentContextPacket.MODEL_BOUND_APPROVAL_SCHEMA_VERSION.equals(schemaVersion)
                        ? requireSha256(approvalCheckpointDigest, "approvalCheckpointDigest") : "",
                sourceGrants,
                evidenceGrants,
                aclScope(state),
                capabilityScope,
                List.of(purpose == AgentContextPacket.Purpose.DELEGATION
                        ? "read_only_child" : purpose.name().toLowerCase(java.util.Locale.ROOT)),
                remainingBudget(state, expiresAt, schemaVersion),
                false,
                ""
        );
    }

    private Mono<List<AgentRuntimeEvidenceRecord>> evidenceFor(
            AgentRuntimeCorrelationIds correlation,
            List<UUID> evidenceIds
    ) {
        if (evidenceLedger == null) {
            return Mono.error(failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    "Durable evidence ledger is unavailable for ContextPacket issuance"));
        }
        return evidenceLedger.evidenceForSelection(correlation, evidenceIds)
                .flatMap(records -> records.size() == evidenceIds.size()
                        ? Mono.just(records)
                        : Mono.error(failure(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH,
                        "Selected evidence does not belong to parent runtime coordinates")));
    }

    private AgentContextPacket.EvidenceGrant evidenceGrant(
            AgentRuntimeEvidenceRecord record,
            AgentRuntimeCorrelationIds correlation,
            List<AgentContextPacket.SourceGrant> sources
    ) {
        boolean authorized = record != null
                && correlation.runId().equals(record.runId())
                && correlation.sessionId().equals(record.sessionId())
                && correlation.branchId().equals(record.branchId())
                && correlation.turnId().equals(record.turnId())
                && sources.stream().anyMatch(source -> source.sourceId().equals(record.sourceId())
                && source.versionId().equals(record.versionId())
                && source.contentHash().equals(record.contentHash()));
        if (!authorized) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_SCOPE_EXPANSION,
                    "Evidence is outside authorized parent source scope");
        }
        String safeExcerpt = limits.boundedExcerpt(record.excerpt());
        return AgentContextPacket.EvidenceGrant.from(
                record,
                safeExcerpt,
                codec.sha256(safeExcerpt)
        );
    }

    private AgentContextPacket.AclScope aclScope(AgentRuntimeState state) {
        Map<String, Object> payload = payload(state);
        Map<String, Object> rawIdentity = map(payload.get("requestIdentity"));
        String username = text(rawIdentity.get("username"));
        String userId = text(rawIdentity.get("userId"));
        String trustLevel = text(rawIdentity.get("trustLevel"));
        if ((username.isBlank() && userId.isBlank()) || trustLevel.isBlank()) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    "Hardened ContextPacket requires an explicit trusted request identity");
        }
        RequestIdentity.TrustLevel trust;
        try {
            trust = RequestIdentity.TrustLevel.valueOf(trustLevel);
        } catch (IllegalArgumentException error) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    "Request identity trust level is unsupported", error);
        }
        if (trust == RequestIdentity.TrustLevel.CLIENT_ASSERTED) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    "Client-asserted identity cannot authorize a process-boundary packet");
        }
        List<String> roles = stringList(rawIdentity.get("roles"));
        List<String> workflowPermissions = stringList(rawIdentity.get("workflowGrantPermissions"));
        List<String> aggregatePermissions = stringList(rawIdentity.get("permissions"));
        List<String> basePermissions = rawIdentity.containsKey("basePermissions")
                ? stringList(rawIdentity.get("basePermissions"))
                : difference(aggregatePermissions, workflowPermissions);
        List<String> signedPermissions = union(basePermissions, workflowPermissions);
        List<String> projectIds = stringList(rawIdentity.get("projectIds"));
        List<String> tenantIds = stringList(rawIdentity.get("tenantIds"));
        Object isolationRaw = payload.get(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY);
        if (isolationRaw instanceof AgentRuntimeIsolationEnvelope isolation
                && (!sameSet(roles, isolation.roles())
                || !sameSet(basePermissions, isolation.permissions())
                || !sameSet(projectIds, isolation.authorizedProjectIds())
                || !sameSet(tenantIds, isolation.authorizedTenantIds()))) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    "Typed request identity and isolation envelope disagree");
        }
        return new AgentContextPacket.AclScope(
                username,
                userId,
                trust.name(),
                roles,
                signedPermissions,
                basePermissions,
                workflowPermissions,
                stringList(rawIdentity.get("workflowAclGrantProvenance")),
                stringList(payload.get("authorizedReadScopes")),
                stringList(payload.get("authorizedWriteScopes")),
                projectIds,
                tenantIds
        );
    }

    private List<String> capabilityScope(AgentRuntimeState state, AgentRuntimeDecision decision) {
        List<String> capabilities = allCapabilities(state);
        String target = decision == null ? null : decision.target();
        boolean authorizedBuiltIn = authorizedBuiltInDecision(state, decision, target);
        if (target == null || target.isBlank() || capabilities.contains(target) || authorizedBuiltIn) {
            LinkedHashSet<String> scoped = new LinkedHashSet<>();
            capabilities.stream()
                    .filter(name -> Objects.equals(name, target)
                            || READ_ONLY_CHILD_CAPABILITIES.contains(name.toUpperCase(java.util.Locale.ROOT)))
                    .forEach(scoped::add);
            if (authorizedBuiltIn) {
                scoped.add(target);
            }
            return List.copyOf(scoped);
        }
        throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_SCOPE_EXPANSION,
                "Delegated capability is outside parent capability catalog");
    }

    private boolean authorizedBuiltInDecision(
            AgentRuntimeState state,
            AgentRuntimeDecision decision,
            String target
    ) {
        if (decision == null
                || decision.type() != AgentRuntimeDecisionType.DETERMINISTIC_COMMAND
                || !AgentRuntimeDecisionType.DETERMINISTIC_COMMAND.name().equals(target)
                || state == null
                || state.catalog() == null
                || state.catalog().runtimeMode() == null
                || state.catalog().runtimeMode().decisions() == null) {
            return false;
        }
        return state.catalog().runtimeMode().decisions().allows(decision.type());
    }

    private List<String> allCapabilities(AgentRuntimeState state) {
        return state == null || state.catalog() == null
                ? List.of() : state.catalog().allCapabilityNames();
    }

    private AgentContextPacket.RemainingBudget remainingBudget(
            AgentRuntimeState state,
            Instant deadline,
            String schemaVersion
    ) {
        Object raw = payload(state).get(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY);
        AgentRuntimeBudget budget = raw instanceof AgentRuntimeBudget value ? value : null;
        int iteration = state == null ? 0 : state.iteration();
        int calls = state == null || state.observations() == null ? 0 : state.observations().size();
        long durationMs = Math.max(0, Duration.between(clock.instant(), deadline).toMillis());
        boolean tokenLimitEnforced = AgentContextPacket.HARDENED_SCHEMA_VERSION.equals(schemaVersion)
                && budget != null && budget.maxEstimatedTokens() > 0;
        return new AgentContextPacket.RemainingBudget(
                budget == null ? 3 : Math.max(0, budget.maxIterations() - iteration),
                budget == null ? 3 : Math.max(0, budget.maxCapabilityCalls() - calls),
                Math.toIntExact(Math.min(Integer.MAX_VALUE, durationMs)),
                tokenLimitEnforced
                        ? Math.max(0, budget.maxEstimatedTokens() - budget.estimatedInputTokens()) : 0,
                tokenLimitEnforced,
                deadline
        );
    }

    private AgentRuntimeCorrelationIds requireCorrelation(AgentRuntimeState state, boolean requireToolCall) {
        AgentRuntimeCorrelationIds correlation = correlation(state);
        if (correlation == null || requireToolCall && correlation.toolCallId() == null) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATES_INCOMPLETE,
                    "ContextPacket requires authoritative runtime coordinates");
        }
        return correlation;
    }

    private AgentRuntimeCorrelationIds correlation(AgentRuntimeState state) {
        return state == null ? null : AgentRuntimeCorrelationIds.from(state.context());
    }

    private List<SourceHandle> boundSources(AgentRuntimeState state) {
        Object raw = payload(state).get(AcceptedTurnSourceContext.CONTEXT_BOUND_SOURCES);
        if (!(raw instanceof Collection<?> values)) {
            return List.of();
        }
        List<SourceHandle> handles = new ArrayList<>();
        for (Object value : values) {
            handles.add(value instanceof SourceHandle source
                    ? source : codec.convert(value, SourceHandle.class));
        }
        return List.copyOf(handles);
    }

    private List<UUID> committedEvidenceIds(AgentRuntimeState state) {
        LinkedHashSet<UUID> ids = new LinkedHashSet<>();
        if (state != null && state.observations() != null) {
            for (AgentRuntimeObservation observation : state.observations()) {
                Object raw = observation == null || observation.details() == null ? null
                        : observation.details().get(
                        AgentRuntimeGroundedEvidenceCoordinator.OBSERVATION_COMMITTED_EVIDENCE_IDS);
                if (raw instanceof Collection<?> values) {
                    for (Object value : values) {
                        if (ids.size() >= limits.maxEvidence()) {
                            break;
                        }
                        try {
                            ids.add(UUID.fromString(String.valueOf(value)));
                        } catch (IllegalArgumentException error) {
                            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                                    "Committed evidence id is not a UUID", error);
                        }
                    }
                }
            }
        }
        return List.copyOf(ids);
    }

    private Map<String, Object> payload(AgentRuntimeState state) {
        return state == null || state.context() == null || state.context().payload() == null
                ? Map.of() : state.context().payload();
    }

    private Map<String, Object> map(Object raw) {
        if (!(raw instanceof Map<?, ?> values)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        values.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    private List<String> stringList(Object raw) {
        if (!(raw instanceof Collection<?> values)) {
            return List.of();
        }
        return values.stream().filter(Objects::nonNull).map(String::valueOf)
                .map(String::trim).filter(value -> !value.isEmpty()).distinct().toList();
    }

    private List<String> union(List<String> first, List<String> second) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        if (first != null) {
            values.addAll(first);
        }
        if (second != null) {
            values.addAll(second);
        }
        return List.copyOf(values);
    }

    private List<String> difference(List<String> first, List<String> excluded) {
        LinkedHashSet<String> values = new LinkedHashSet<>(first == null ? List.of() : first);
        values.removeAll(excluded == null ? List.of() : excluded);
        return List.copyOf(values);
    }

    private boolean sameSet(List<String> first, List<String> second) {
        return new LinkedHashSet<>(first == null ? List.of() : first)
                .equals(new LinkedHashSet<>(second == null ? List.of() : second));
    }

    private String normalizedModelName(@Nullable String modelName) {
        return modelName == null || modelName.isBlank() ? "" : modelName.trim();
    }

    private String text(Object value) {
        return Objects.toString(value, "").trim();
    }

    private String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    name + " is required");
        }
        return value.trim();
    }

    private String requireSha256(String value, String name) {
        String text = requireText(value, name).toLowerCase(java.util.Locale.ROOT);
        if (!text.matches("[0-9a-f]{64}")) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    name + " must be a SHA-256 hash");
        }
        return text;
    }

    private String firstText(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "runtime action";
    }

    private AgentContextPacketException failure(AgentContextPacketFailureCode code, String message) {
        return new AgentContextPacketException(code, message);
    }

    private AgentContextPacketException failure(
            AgentContextPacketFailureCode code,
            String message,
            Throwable cause
    ) {
        return new AgentContextPacketException(code, message, cause);
    }
}
