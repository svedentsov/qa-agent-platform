package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditScopeType;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.audit.infrastructure.AgentRuntimeAuditProjectionRow;
import com.svedentsov.qa.shared.privacy.SensitiveValueRedactor;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Privacy-minimal projection of native orchestration checkpoints. It reads no
 * prompt, answer, rationale, observation summary or tool payload.
 */
@Component
public class AgentRuntimeAuditEventMapper {

    private static final String RUNTIME_AGENT_ID = "orchestration-runtime";
    private static final Pattern STABLE_AGENT_ID =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:@-]{0,119}");

    private final AuditTrustedContextResolver contextResolver;

    public AgentRuntimeAuditEventMapper(AuditTrustedContextResolver contextResolver) {
        this.contextResolver = contextResolver;
    }

    public List<AgentRuntimeAuditProjection> map(AgentRuntimeAuditProjectionRow row) {
        if (row == null || row.eventType() == null) {
            return List.of();
        }
        List<AgentRuntimeAuditProjection> result = new ArrayList<>();
        switch (row.eventType()) {
            case "RUN_STARTED" -> {
                result.add(runEvent(row, 0, "agent.run.requested", AuditOutcome.SUCCESS,
                        "NONE", "REQUESTED", null));
                result.add(runEvent(row, 1, "agent.run.started", AuditOutcome.SUCCESS,
                        "REQUESTED", "RUNNING", null));
            }
            case "RUN_TERMINAL" -> mapTerminal(row, result);
            case "DECISION_PENDING" -> {
                if (completeDelegation(row)) {
                    result.add(delegationEvent(row, 0, "agent.delegation.started",
                            AuditOutcome.SUCCESS, "NONE", "RUNNING"));
                }
            }
            case "OBSERVATION_COMMITTED" -> mapObservation(row, result);
            default -> {
                // Model/provider/repair spans remain in the transcript and tracing systems.
            }
        }
        return List.copyOf(result);
    }

    private void mapTerminal(
            AgentRuntimeAuditProjectionRow row,
            List<AgentRuntimeAuditProjection> target
    ) {
        String status = normalizedStatus(row.outcomeStatus(), "FAILED");
        String eventType;
        AuditOutcome outcome;
        if ("COMPLETED".equals(status)) {
            eventType = "agent.run.completed";
            outcome = AuditOutcome.SUCCESS;
        } else if ("CANCELLED".equals(status) || "CONTROLLED_STOP".equals(status)) {
            eventType = "agent.run.cancelled";
            outcome = AuditOutcome.CANCELLED;
        } else if ("TIMEOUT".equals(status)) {
            eventType = "agent.run.timed_out";
            outcome = AuditOutcome.TIMEOUT;
        } else {
            eventType = "agent.run.failed";
            outcome = AuditOutcome.FAILURE;
        }
        target.add(runEvent(row, 0, eventType, outcome, "RUNNING", status,
                outcome == AuditOutcome.SUCCESS ? null : machineCode(row.failureCode(), status)));

        if (row.toolCallId() == null) {
            return;
        }
        if ("CONTROLLED_STOP".equals(status)) {
            target.add(approvalEvent(row, 1, "agent.approval.rejected",
                    AuditOutcome.DENIED, "PENDING", "REJECTED"));
            return;
        }
        if ("COMPLETED".equals(status) || "FAILED".equals(status)) {
            target.add(approvalEvent(row, 1, "agent.approval.approved",
                    AuditOutcome.SUCCESS, "PENDING", "APPROVED"));
            target.add(sideEffectEvent(row, 2,
                    "COMPLETED".equals(status)
                            ? "agent.side_effect.completed"
                            : "agent.side_effect.failed",
                    "COMPLETED".equals(status) ? AuditOutcome.SUCCESS : AuditOutcome.FAILURE,
                    "RUNNING", "COMPLETED".equals(status) ? "COMPLETED" : "FAILED"));
        }
    }

    private void mapObservation(
            AgentRuntimeAuditProjectionRow row,
            List<AgentRuntimeAuditProjection> target
    ) {
        String status = normalizedStatus(row.outcomeStatus(), "UNKNOWN");
        if ("PENDING_APPROVAL".equals(status)) {
            target.add(approvalEvent(row, 0, "agent.approval.requested",
                    AuditOutcome.SUCCESS, "NONE", "PENDING"));
            return;
        }
        String delegationStatus = normalizedStatus(row.delegationStatus(), status);
        boolean success = "SUCCESS".equals(delegationStatus)
                || "COMPLETED".equals(delegationStatus)
                || "SUCCEEDED".equals(delegationStatus);
        if (completeDelegation(row) && terminalDelegationStatus(delegationStatus)) {
            target.add(delegationEvent(row, 1,
                    success ? "agent.delegation.completed" : "agent.delegation.failed",
                    success ? AuditOutcome.SUCCESS : AuditOutcome.FAILURE,
                    "RUNNING", success ? "COMPLETED" : "FAILED"));
        }
        if ("SIDE_EFFECT".equals(row.decisionActionSafety())) {
            target.add(sideEffectEvent(row, 2,
                    success ? "agent.side_effect.completed" : "agent.side_effect.failed",
                    success ? AuditOutcome.SUCCESS : AuditOutcome.FAILURE,
                    "RUNNING", success ? "COMPLETED" : "FAILED"));
        }
    }

    private AgentRuntimeAuditProjection runEvent(
            AgentRuntimeAuditProjectionRow row,
            long sourceSequence,
            String eventType,
            AuditOutcome outcome,
            String before,
            String after,
            String reasonCode
    ) {
        return projection(row, sourceSequence, eventType, outcome, reasonCode,
                new AuditTarget("AGENT_RUN", row.runId().toString(), null),
                List.of(diff("runStatus", before, after)),
                baseMetadata(row),
                RUNTIME_AGENT_ID,
                null);
    }

    private AgentRuntimeAuditProjection delegationEvent(
            AgentRuntimeAuditProjectionRow row,
            long sourceSequence,
            String eventType,
            AuditOutcome outcome,
            String before,
            String after
    ) {
        String delegatedAgent = stableAgentId(row.decisionTarget());
        return projection(row, sourceSequence, eventType, outcome,
                outcome == AuditOutcome.FAILURE ? machineCode(row.failureCode(), "DELEGATION_FAILED") : null,
                new AuditTarget("AGENT", delegatedAgent, null),
                List.of(diff("delegationStatus", before, after)),
                delegationMetadata(row),
                delegatedAgent,
                RUNTIME_AGENT_ID.equals(delegatedAgent) ? null : RUNTIME_AGENT_ID);
    }

    private AgentRuntimeAuditProjection approvalEvent(
            AgentRuntimeAuditProjectionRow row,
            long sourceSequence,
            String eventType,
            AuditOutcome outcome,
            String before,
            String after
    ) {
        String approvalId = row.toolCallId() == null ? row.eventId().toString() : row.toolCallId().toString();
        return projection(row, sourceSequence, eventType, outcome,
                outcome == AuditOutcome.DENIED ? "APPROVAL_REJECTED" : null,
                new AuditTarget("APPROVAL", approvalId, null),
                List.of(diff("approvalStatus", before, after)),
                metadata(row, "approvalId", approvalId),
                RUNTIME_AGENT_ID,
                null);
    }

    private AgentRuntimeAuditProjection sideEffectEvent(
            AgentRuntimeAuditProjectionRow row,
            long sourceSequence,
            String eventType,
            AuditOutcome outcome,
            String before,
            String after
    ) {
        String targetId = row.toolCallId() == null ? row.eventId().toString() : row.toolCallId().toString();
        return projection(row, sourceSequence, eventType, outcome,
                outcome == AuditOutcome.FAILURE ? machineCode(row.failureCode(), "SIDE_EFFECT_FAILED") : null,
                new AuditTarget("TOOL_CALL", targetId, null),
                List.of(diff("sideEffectStatus", before, after)),
                metadata(row, "toolType", row.decisionType()),
                RUNTIME_AGENT_ID,
                null);
    }

    private AgentRuntimeAuditProjection projection(
            AgentRuntimeAuditProjectionRow row,
            long sourceSequence,
            String eventType,
            AuditOutcome outcome,
            String reasonCode,
            AuditTarget target,
            Object changes,
            Map<String, Object> metadata,
            String effectiveAgentId,
            String parentAgentId
    ) {
        AuditEventDraft draft = new AuditEventDraft(
                eventType,
                (short) 1,
                row.occurredAt(),
                outcome,
                reasonCode,
                "agent-runtime-event:" + row.eventId(),
                target,
                new AuditSource(
                        "agent-runtime",
                        "agent_runtime_native_events",
                        row.eventId().toString(),
                        sourceSequence,
                        AuditProvenance.NATIVE
                ),
                changes,
                metadata
        );
        AuditPrincipal initiator = row.initiatorUserId() == null
                ? new AuditPrincipal(AuditActorType.SYSTEM, "agent-runtime", null)
                : new AuditPrincipal(AuditActorType.HUMAN, row.initiatorUserId().toString(), null);
        AuditPrincipal parent = parentAgentId == null
                ? null
                : new AuditPrincipal(AuditActorType.AGENT, parentAgentId, null);
        TrustedAuditContext context = contextResolver.agentContext(
                new AuditPrincipal(AuditActorType.AGENT, effectiveAgentId, null),
                initiator,
                parent,
                scope(row.resourceScopeType(), row.resourceScopeId()),
                correlation(row, eventType)
        );
        return new AgentRuntimeAuditProjection(draft, context);
    }

    private AuditCorrelation correlation(AgentRuntimeAuditProjectionRow row, String eventType) {
        boolean delegationEvent = eventType != null && eventType.startsWith("agent.delegation.");
        return new AuditCorrelation(
                null,
                row.runId().toString(),
                null,
                null,
                null,
                null,
                row.sessionId(),
                row.branchId(),
                row.turnId(),
                row.taskId(),
                delegationEvent ? row.childRunId() : row.runId(),
                delegationEvent ? row.childExecutionId() : row.executionId(),
                null,
                row.toolCallId(),
                delegationEvent ? row.parentRunId() : null
        );
    }

    private AuditResourceScope scope(String type, String id) {
        String normalizedType = type == null ? "INSTANCE" : type.trim().toUpperCase(Locale.ROOT);
        if ("PROJECT".equals(normalizedType)) {
            UUID projectId = uuid(id);
            if (projectId != null) {
                return new AuditResourceScope(AuditScopeType.PROJECT, projectId.toString(), null, projectId);
            }
        }
        if ("TENANT".equals(normalizedType)) {
            UUID tenantId = uuid(id);
            if (tenantId != null) {
                return new AuditResourceScope(AuditScopeType.TENANT, tenantId.toString(), tenantId, null);
            }
        }
        if ("OWNER".equals(normalizedType)) {
            return new AuditResourceScope(AuditScopeType.RESOURCE, safeScopeId("owner", id), null, null);
        }
        if (!"INSTANCE".equals(normalizedType)) {
            return new AuditResourceScope(AuditScopeType.RESOURCE,
                    safeScopeId(normalizedType.toLowerCase(Locale.ROOT), id), null, null);
        }
        return AuditResourceScope.instance();
    }

    private Map<String, Object> baseMetadata(AgentRuntimeAuditProjectionRow row) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (row.capabilityProfile() != null && !row.capabilityProfile().isBlank()) {
            result.put("agentLevel", bounded(row.capabilityProfile(), 80));
        }
        return Map.copyOf(result);
    }

    private Map<String, Object> metadata(
            AgentRuntimeAuditProjectionRow row,
            String key,
            String value
    ) {
        Map<String, Object> result = new LinkedHashMap<>(baseMetadata(row));
        if (value != null && !value.isBlank()) {
            result.put(key, bounded(value, 160));
        }
        return Map.copyOf(result);
    }

    private Map<String, Object> delegationMetadata(AgentRuntimeAuditProjectionRow row) {
        Map<String, Object> result = new LinkedHashMap<>(baseMetadata(row));
        if (row.decisionType() != null && !row.decisionType().isBlank()) {
            result.put("toolType", bounded(row.decisionType(), 160));
        }
        result.put("parentExecutionId", row.parentExecutionId().toString());
        return Map.copyOf(result);
    }

    private Map<String, Object> diff(String field, String before, String after) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("field", field);
        result.put("before", before);
        result.put("after", after);
        return Map.copyOf(result);
    }

    private boolean delegation(AgentRuntimeAuditProjectionRow row) {
        return "CALL_AGENT".equals(row.decisionType()) || "DELEGATE_TASK".equals(row.decisionType());
    }

    private boolean completeDelegation(AgentRuntimeAuditProjectionRow row) {
        return delegation(row)
                && row.parentRunId() != null
                && row.parentExecutionId() != null
                && row.childRunId() != null
                && row.childExecutionId() != null
                && row.parentRunId().equals(row.runId())
                && !row.parentRunId().equals(row.childRunId())
                && !row.parentExecutionId().equals(row.childExecutionId())
                && !row.childRunId().equals(row.childExecutionId());
    }

    private boolean terminalDelegationStatus(String status) {
        return "SUCCESS".equals(status)
                || "COMPLETED".equals(status)
                || "SUCCEEDED".equals(status)
                || "FAILURE".equals(status)
                || "FAILED".equals(status)
                || "CANCELLED".equals(status)
                || "REJECTED".equals(status);
    }

    private String stableAgentId(String value) {
        if (value == null) {
            return RUNTIME_AGENT_ID;
        }
        String normalized = value.trim();
        return STABLE_AGENT_ID.matcher(normalized).matches()
                && normalized.equals(SensitiveValueRedactor.redactText(normalized))
                ? normalized
                : RUNTIME_AGENT_ID;
    }

    private String normalizedStatus(String value, String fallback) {
        return value == null || value.isBlank()
                ? fallback
                : bounded(value.trim().toUpperCase(Locale.ROOT), 80);
    }

    private String machineCode(String value, String fallback) {
        String source = value == null || value.isBlank() ? fallback : value.trim();
        String normalized = source.replaceAll("[^A-Za-z0-9_.:-]", "_");
        if (normalized.isBlank()) {
            normalized = fallback;
        }
        if (!Character.isLetterOrDigit(normalized.charAt(0))) {
            normalized = "E_" + normalized;
        }
        return bounded(normalized, 160);
    }

    private String safeScopeId(String type, String id) {
        String value = id == null ? "unknown" : id.trim();
        if (value.matches("[A-Za-z0-9][A-Za-z0-9_.:@-]{0,159}")) {
            return type + ":" + value;
        }
        return type + ":sha256:" + sha256(value).substring(0, 24);
    }

    private UUID uuid(String value) {
        try {
            return value == null ? null : UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String bounded(String value, int maximum) {
        return value.length() <= maximum ? value : value.substring(0, maximum);
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte item : digest) {
                result.append(String.format("%02x", item));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
