package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.infrastructure.ScheduleAuditProjectionRow;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class ScheduleAuditEventMapper {

    private final AuditTrustedContextResolver contextResolver;

    public ScheduleAuditEventMapper(AuditTrustedContextResolver contextResolver) {
        this.contextResolver = contextResolver;
    }

    public AgentRuntimeAuditProjection map(ScheduleAuditProjectionRow row) {
        String action = row.action() == null ? "fail" : row.action().trim().toLowerCase(Locale.ROOT);
        String eventType;
        AuditOutcome outcome;
        String reasonCode = null;
        switch (action) {
            case "execute", "retry" -> {
                eventType = "system.scheduler.job_started";
                outcome = AuditOutcome.SUCCESS;
            }
            case "complete" -> {
                eventType = "system.scheduler.job_completed";
                outcome = AuditOutcome.SUCCESS;
            }
            case "complete_with_warnings" -> {
                eventType = "system.scheduler.job_completed";
                outcome = AuditOutcome.PARTIAL;
                reasonCode = "COMPLETED_WITH_WARNINGS";
            }
            case "cancel" -> {
                eventType = "system.scheduler.job_failed";
                outcome = AuditOutcome.CANCELLED;
                reasonCode = "CANCELLED";
            }
            case "retry_exhausted" -> {
                eventType = "system.scheduler.job_failed";
                outcome = AuditOutcome.FAILURE;
                reasonCode = "RETRY_EXHAUSTED";
            }
            default -> {
                eventType = "system.scheduler.job_failed";
                outcome = AuditOutcome.FAILURE;
                reasonCode = "EXECUTION_FAILED";
            }
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (row.source() != null && !row.source().isBlank()) {
            metadata.put("jobType", boundedCode(row.source()));
        }
        if (reasonCode != null) {
            metadata.put("failureCode", reasonCode);
        }
        String correlationId = row.jobExecutionId() == null
                ? "schedule-job:" + row.scheduledJobId()
                : "schedule-execution:" + row.jobExecutionId();
        AuditCorrelation correlation = new AuditCorrelation(
                null, correlationId, null, null, null, null,
                null, null, null, null, null, null, null, null, null
        );
        AuditEventDraft draft = new AuditEventDraft(
                eventType,
                (short) 1,
                row.occurredAt(),
                outcome,
                reasonCode,
                "schedule-audit-event:" + row.id(),
                new AuditTarget("SCHEDULED_JOB", Long.toString(row.scheduledJobId()), null),
                new AuditSource(
                        "schedule", "schedule_audit_events", Long.toString(row.id()), 0,
                        AuditProvenance.NATIVE
                ),
                List.of(),
                Map.copyOf(metadata)
        );
        return new AgentRuntimeAuditProjection(
                draft,
                contextResolver.systemContext("scheduler", AuditResourceScope.instance(), correlation)
        );
    }

    private String boundedCode(String value) {
        String normalized = value.trim().replaceAll("[^A-Za-z0-9_.:-]", "_");
        if (normalized.isBlank()) {
            return "UNKNOWN";
        }
        if (!Character.isLetterOrDigit(normalized.charAt(0))) {
            normalized = "J_" + normalized;
        }
        return normalized.length() <= 160 ? normalized : normalized.substring(0, 160);
    }
}
