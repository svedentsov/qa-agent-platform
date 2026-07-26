package com.svedentsov.qa.orchestration.runtime.source.tool;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Emits an access event without placing the protected denial reason in the public trace. */
@Component
public final class DefaultSourceToolAccessAuditTrail implements SourceToolAccessAuditTrail {

    private final AuditOutboxWriter outboxWriter;
    private final AuditTrustedContextResolver contextResolver;
    private final OrchestrationTimeSource timeSource;

    @Autowired
    public DefaultSourceToolAccessAuditTrail(
            AuditOutboxWriter outboxWriter,
            AuditTrustedContextResolver contextResolver,
            OrchestrationTimeSource timeSource
    ) {
        this.outboxWriter = Objects.requireNonNull(outboxWriter, "outboxWriter");
        this.contextResolver = Objects.requireNonNull(contextResolver, "contextResolver");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    /** Convenience constructor for focused unit tests and non-Spring embedding. */
    public DefaultSourceToolAccessAuditTrail(
            AuditOutboxWriter outboxWriter,
            AuditTrustedContextResolver contextResolver
    ) {
        this(outboxWriter, contextResolver, new SystemOrchestrationTimeSource());
    }

    @Override
    public Mono<Void> sourceReadDenied(
            SourceToolName tool,
            AgentRuntimeCorrelationIds correlation,
            UUID sourceId
    ) {
        if (correlation == null || correlation.toolCallId() == null) {
            return Mono.empty();
        }
        String decisionId = correlation.toolCallId().toString();
        String targetId = sourceId == null ? "UNRESOLVED" : sourceId.toString();
        AuditCorrelation auditCorrelation = new AuditCorrelation(
                null,
                decisionId,
                null,
                null,
                null,
                null,
                correlation.sessionId(),
                correlation.branchId(),
                correlation.turnId(),
                correlation.taskId(),
                correlation.runId(),
                correlation.executionId(),
                correlation.workspaceId(),
                correlation.toolCallId(),
                null
        );
        AuditEventDraft draft = new AuditEventDraft(
                "authorization.request.denied",
                (short) 1,
                timeSource.now(),
                AuditOutcome.DENIED,
                "SOURCE_FORBIDDEN",
                "source-tool-denied-" + decisionId,
                new AuditTarget("SOURCE", targetId, null),
                new AuditSource(
                        "agent-runtime",
                        "source_tool_acl_decision",
                        decisionId,
                        0,
                        AuditProvenance.NATIVE
                ),
                List.of(),
                Map.of(
                        "permissionCodes", List.of("SOURCE_READ"),
                        "authorizationDecisionId", decisionId,
                        "policyCode", "SOURCE_RUNTIME_ACL_RECHECK",
                        "toolName", tool == null ? SourceToolName.SOURCE_RESOLVE.providerName() : tool.providerName()
                )
        );
        return contextResolver.currentIdentity(
                        AuditResourceScope.instance(),
                        auditCorrelation,
                        null,
                        null
                )
                .flatMap(context -> outboxWriter.enqueue(draft, context));
    }
}
