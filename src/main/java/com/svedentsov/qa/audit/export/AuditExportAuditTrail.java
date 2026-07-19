package com.svedentsov.qa.audit.export;

import com.svedentsov.qa.audit.application.AuditEventWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Component
public final class AuditExportAuditTrail {

    private final AuditEventWriter writer;
    private final AuditTrustedContextResolver contexts;

    public AuditExportAuditTrail(AuditEventWriter writer, AuditTrustedContextResolver contexts) {
        this.writer = writer;
        this.contexts = contexts;
    }

    public Mono<Void> requested(AuditExportJob job, Instant occurredAt) {
        return contexts.currentIdentity(AuditResourceScope.instance(), correlation(job), null, null)
                .flatMap(context -> writer.append(draft(
                        "audit.export.requested", job, occurredAt, AuditOutcome.SUCCESS, null, 0,
                        Map.of("exportFormat", job.format().name())
                ), context));
    }

    public Mono<Void> completed(AuditExportJob job, int eventCount, Instant occurredAt) {
        return writer.append(draft(
                "audit.export.completed", job, occurredAt, AuditOutcome.SUCCESS, null, 1,
                Map.of("exportFormat", job.format().name(), "eventCount", eventCount)
        ), workerContext(job));
    }

    public Mono<Void> failed(AuditExportJob job, String failureCode, Instant occurredAt) {
        return writer.append(draft(
                "audit.export.failed", job, occurredAt, AuditOutcome.FAILURE, failureCode, 1,
                Map.of("exportFormat", job.format().name(), "failureCode", failureCode)
        ), workerContext(job));
    }

    public Mono<Void> downloaded(AuditExportJob job, Instant occurredAt) {
        return contexts.currentIdentity(AuditResourceScope.instance(), correlation(job), null, null)
                .flatMap(context -> writer.append(draft(
                        "audit.export.downloaded", job, occurredAt, AuditOutcome.SUCCESS, null, 2,
                        Map.of("exportFormat", job.format().name(), "eventCount", job.rowCount())
                ), context));
    }

    private AuditEventDraft draft(
            String eventType,
            AuditExportJob job,
            Instant occurredAt,
            AuditOutcome outcome,
            String reasonCode,
            long sequence,
            Map<String, Object> metadata
    ) {
        return new AuditEventDraft(
                eventType,
                (short) 1,
                occurredAt,
                outcome,
                reasonCode,
                null,
                new AuditTarget("AUDIT_EXPORT_JOB", job.jobId().toString(), null),
                new AuditSource("audit-export", "export_job", job.jobId().toString(), sequence,
                        AuditProvenance.NATIVE),
                List.of(),
                metadata
        );
    }

    private TrustedAuditContext workerContext(AuditExportJob job) {
        return new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.SYSTEM, "audit-export-worker", null),
                new AuditPrincipal(AuditActorType.HUMAN, job.requesterId(), null),
                null, null, "internal", null, null, null,
                AuditResourceScope.instance(), correlation(job)
        );
    }

    private AuditCorrelation correlation(AuditExportJob job) {
        return new AuditCorrelation(
                null, job.jobId().toString(), null, null, null, null,
                null, null, null, null, null, null, null, null, null
        );
    }
}
