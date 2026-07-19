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
import com.svedentsov.qa.audit.infrastructure.AgentOpsAuditProjectionRow;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Component
public class AgentOpsCanonicalAuditMapper {

    private final AuditTrustedContextResolver contextResolver;

    public AgentOpsCanonicalAuditMapper(AuditTrustedContextResolver contextResolver) {
        this.contextResolver = contextResolver;
    }

    public Optional<AgentRuntimeAuditProjection> mapNative(
            AgentOpsAuditProjectionRow row,
            TrustedAuditContext requestContext
    ) {
        if (requestContext == null || requestContext.actor() == null) {
            return Optional.empty();
        }
        return map(row, AuditProvenance.NATIVE, requestContext.actor());
    }

    public boolean supports(AgentOpsAuditProjectionRow row) {
        return row != null && row.action() != null
                && mapping(row.action().trim().toLowerCase(Locale.ROOT)) != null;
    }

    public Optional<AgentRuntimeAuditProjection> mapLegacy(AgentOpsAuditProjectionRow row) {
        return map(row, AuditProvenance.LEGACY_UNVERIFIED,
                new AuditPrincipal(AuditActorType.SYSTEM, "agentops-legacy-projector", null));
    }

    private Optional<AgentRuntimeAuditProjection> map(
            AgentOpsAuditProjectionRow row,
            AuditProvenance provenance,
            AuditPrincipal initiator
    ) {
        if (row == null || row.id() == null || row.entityId() == null || row.action() == null) {
            return Optional.empty();
        }
        String action = row.action().trim().toLowerCase(Locale.ROOT);
        Mapping mapping = mapping(action);
        if (mapping == null) {
            return Optional.empty();
        }
        AuditResourceScope scope = row.projectId() == null
                ? AuditResourceScope.instance()
                : new AuditResourceScope(
                        AuditScopeType.PROJECT, row.projectId().toString(), null, row.projectId()
                );
        AuditCorrelation correlation = new AuditCorrelation(
                null,
                row.entityId().toString(),
                null, null, null, null,
                null, null, null, null,
                mapping.coordinateRun() ? row.entityId() : null,
                null, null,
                mapping.coordinateTool() ? row.entityId() : null,
                null
        );
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("agentLevel", "AGENTOPS");
        if (mapping.changeField().equals("approvalStatus")) {
            metadata.put("approvalId", row.entityId().toString());
        }
        AuditEventDraft draft = new AuditEventDraft(
                mapping.eventType(),
                (short) 1,
                row.occurredAt(),
                mapping.outcome(),
                mapping.reasonCode(),
                null,
                new AuditTarget(mapping.targetType(), row.entityId().toString(), null),
                new AuditSource(
                        "agentops", "agentops_audit_events", row.id().toString(), 0, provenance
                ),
                List.of(diff(mapping.changeField(), mapping.before(), mapping.after())),
                Map.copyOf(metadata)
        );
        return Optional.of(new AgentRuntimeAuditProjection(
                draft,
                contextResolver.agentContext(
                        new AuditPrincipal(AuditActorType.AGENT, "agentops-runtime", null),
                        initiator,
                        null,
                        scope,
                        correlation
                )
        ));
    }

    private Mapping mapping(String action) {
        return switch (action) {
            case "run_requested" -> run("agent.run.requested", AuditOutcome.SUCCESS, "NONE", "REQUESTED", null);
            case "run_started" -> run("agent.run.started", AuditOutcome.SUCCESS, "REQUESTED", "RUNNING", null);
            case "run_completed" -> run("agent.run.completed", AuditOutcome.SUCCESS, "RUNNING", "COMPLETED", null);
            case "run_failed" -> run("agent.run.failed", AuditOutcome.FAILURE, "RUNNING", "FAILED", "AGENTOPS_RUN_FAILED");
            case "run_cancelled" -> run("agent.run.cancelled", AuditOutcome.CANCELLED, "RUNNING", "CANCELLED", "AGENTOPS_RUN_CANCELLED");
            case "run_timed_out" -> run("agent.run.timed_out", AuditOutcome.TIMEOUT, "RUNNING", "TIMEOUT", "AGENTOPS_RUN_TIMEOUT");
            case "delegation_started" -> agent("agent.delegation.started", AuditOutcome.SUCCESS,
                    "delegationStatus", "NONE", "RUNNING", null, false);
            case "delegation_completed" -> agent("agent.delegation.completed", AuditOutcome.SUCCESS,
                    "delegationStatus", "RUNNING", "COMPLETED", null, false);
            case "delegation_failed" -> agent("agent.delegation.failed", AuditOutcome.FAILURE,
                    "delegationStatus", "RUNNING", "FAILED", "AGENTOPS_DELEGATION_FAILED", false);
            case "approval_requested" -> approval("agent.approval.requested", AuditOutcome.SUCCESS, "NONE", "PENDING", null);
            case "approval_approved" -> approval("agent.approval.approved", AuditOutcome.SUCCESS, "PENDING", "APPROVED", null);
            case "approval_rejected" -> approval("agent.approval.rejected", AuditOutcome.DENIED, "PENDING", "REJECTED", "APPROVAL_REJECTED");
            case "side_effect_completed" -> tool("agent.side_effect.completed", AuditOutcome.SUCCESS, "RUNNING", "COMPLETED", null);
            case "side_effect_failed" -> tool("agent.side_effect.failed", AuditOutcome.FAILURE, "RUNNING", "FAILED", "AGENTOPS_SIDE_EFFECT_FAILED");
            default -> null;
        };
    }

    private Mapping run(
            String eventType, AuditOutcome outcome, String before, String after, String reason
    ) {
        return new Mapping(eventType, outcome, "runStatus", before, after, reason,
                "AGENT_RUN", true, false);
    }

    private Mapping agent(
            String eventType, AuditOutcome outcome, String field, String before, String after,
            String reason, boolean run
    ) {
        return new Mapping(eventType, outcome, field, before, after, reason, "AGENT", run, false);
    }

    private Mapping approval(
            String eventType, AuditOutcome outcome, String before, String after, String reason
    ) {
        return new Mapping(eventType, outcome, "approvalStatus", before, after, reason,
                "APPROVAL", false, true);
    }

    private Mapping tool(
            String eventType, AuditOutcome outcome, String before, String after, String reason
    ) {
        return new Mapping(eventType, outcome, "sideEffectStatus", before, after, reason,
                "TOOL_CALL", false, true);
    }

    private Map<String, Object> diff(String field, String before, String after) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("field", field);
        result.put("before", before);
        result.put("after", after);
        return Map.copyOf(result);
    }

    private record Mapping(
            String eventType,
            AuditOutcome outcome,
            String changeField,
            String before,
            String after,
            String reasonCode,
            String targetType,
            boolean coordinateRun,
            boolean coordinateTool
    ) {
    }
}
