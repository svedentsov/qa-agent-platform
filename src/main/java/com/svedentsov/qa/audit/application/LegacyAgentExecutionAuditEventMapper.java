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
import com.svedentsov.qa.audit.infrastructure.LegacyAgentExecutionAuditProjectionRow;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class LegacyAgentExecutionAuditEventMapper {

    private final AuditTrustedContextResolver contextResolver;

    public LegacyAgentExecutionAuditEventMapper(AuditTrustedContextResolver contextResolver) {
        this.contextResolver = contextResolver;
    }

    public AgentRuntimeAuditProjection map(LegacyAgentExecutionAuditProjectionRow row) {
        if (row == null || row.id() == null) {
            throw new IllegalArgumentException("Legacy agent execution id is required");
        }
        boolean success = "SUCCESS".equalsIgnoreCase(row.status());
        String eventType = success ? "agent.run.completed" : "agent.run.failed";
        AuditOutcome outcome = success ? AuditOutcome.SUCCESS : AuditOutcome.FAILURE;
        String reasonCode = success ? null : "LEGACY_AGENT_EXECUTION_FAILED";
        String previous = "RUNNING";
        String current = success ? "COMPLETED" : "FAILED";
        Instant occurredAt = first(row.completedAt(), row.startedAt(), row.createdAt());
        if (occurredAt == null) {
            throw new IllegalArgumentException("Legacy agent execution timestamp is required");
        }
        AuditResourceScope scope = row.projectId() == null
                ? AuditResourceScope.instance()
                : new AuditResourceScope(
                        AuditScopeType.PROJECT, row.projectId().toString(), null, row.projectId()
                );
        String correlationId = row.executionId() == null
                ? row.id().toString()
                : row.executionId().toString();
        AuditCorrelation correlation = new AuditCorrelation(
                null, correlationId, null, null, null, null,
                null, null, null, null, row.id(), row.executionId(),
                null, null, null
        );
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("field", "runStatus");
        change.put("before", previous);
        change.put("after", current);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("agentLevel", "LEGACY");
        AuditEventDraft draft = new AuditEventDraft(
                eventType,
                (short) 1,
                occurredAt,
                outcome,
                reasonCode,
                "legacy-agent-run:" + row.id(),
                new AuditTarget("AGENT_RUN", row.id().toString(), null),
                new AuditSource(
                        "legacy-agent-history", "agent_execution_history",
                        row.id().toString(), 0, AuditProvenance.LEGACY_UNVERIFIED
                ),
                List.of(Map.copyOf(change)),
                Map.copyOf(metadata)
        );
        return new AgentRuntimeAuditProjection(
                draft,
                contextResolver.agentContext(
                        new AuditPrincipal(
                                AuditActorType.AGENT,
                                safeAgentId(row.agentName()),
                                null
                        ),
                        new AuditPrincipal(
                                AuditActorType.SYSTEM,
                                "legacy-agent-history-projector",
                                null
                        ),
                        null,
                        scope,
                        correlation
                )
        );
    }

    private Instant first(Instant... candidates) {
        for (Instant candidate : candidates) {
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    private String safeAgentId(String value) {
        String normalized = value == null ? "unknown" : value.trim().toLowerCase(Locale.ROOT);
        if (normalized.matches("[a-z0-9][a-z0-9_.:-]{0,159}")) {
            return normalized;
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8));
            return "legacy-agent-sha256:" + HexFormat.of().formatHex(digest).substring(0, 32);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
