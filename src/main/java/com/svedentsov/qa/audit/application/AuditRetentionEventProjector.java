package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/** Projects only immutable purge receipts; it cannot edit or synthesize arbitrary history. */
@Component
public final class AuditRetentionEventProjector {

    private final AuditEventFactory eventFactory;
    private final AuditEventStore eventStore;
    private final AuditTrustedContextResolver contextResolver;

    public AuditRetentionEventProjector(
            AuditEventFactory eventFactory,
            AuditEventStore eventStore,
            AuditTrustedContextResolver contextResolver
    ) {
        this.eventFactory = eventFactory;
        this.eventStore = eventStore;
        this.contextResolver = contextResolver;
    }

    public Mono<Void> project(AuditRetentionPurgeReceipt receipt) {
        if (receipt == null || receipt.runId() == null || receipt.manifestId() == null) {
            return Mono.error(new IllegalArgumentException("An immutable retention purge receipt is required"));
        }
        AuditEventDraft draft = new AuditEventDraft(
                "audit.retention.completed",
                (short) 1,
                receipt.executedAt(),
                AuditOutcome.SUCCESS,
                null,
                null,
                new AuditTarget("AUDIT_RETENTION_MANIFEST", receipt.manifestId().toString(), null),
                new AuditSource(
                        "audit_retention",
                        "purge_run",
                        receipt.runId().toString(),
                        0,
                        AuditProvenance.NATIVE
                ),
                List.of(),
                Map.of(
                        "eventCount", receipt.deletedCount(),
                        "retentionClass", receipt.retentionClass(),
                        "policyVersion", receipt.policyVersion(),
                        "cutoffAt", receipt.cutoffAt().toString(),
                        "manifestId", receipt.manifestId().toString(),
                        "manifestDigest", receipt.manifestDigest()
                )
        );
        return eventStore.append(eventFactory.materializeProjection(
                draft,
                contextResolver.systemContext(
                        "audit-retention",
                        AuditResourceScope.instance(),
                        AuditCorrelation.empty()
                )
        ));
    }
}
