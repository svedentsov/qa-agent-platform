package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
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
import com.svedentsov.qa.pushquality.application.PushCorrectedRunAuditPort;
import com.svedentsov.qa.pushquality.application.PushQualityAuditReceiptBoundary;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * Canonical, replay-safe audit projection for an admitted corrected run.
 */
@Component
public final class CanonicalPushCorrectedRunAuditAdapter
        implements PushCorrectedRunAuditPort {

    static final String EVENT_TYPE =
            "pushquality.corrected_run.admitted";
    static final String RECORD_TYPE = "push_corrected_run_input";
    static final String SOURCE_LABEL = "CORRECTED_RUN_ADMITTED";
    static final String TARGET_TYPE = "PUSH_EVALUATION";

    private final AuditOutboxWriter outboxWriter;
    private final AuditTrustedContextResolver contextResolver;
    private final PushQualityAuditReceiptBoundary auditReceipts;

    public CanonicalPushCorrectedRunAuditAdapter(
            AuditOutboxWriter outboxWriter,
            AuditTrustedContextResolver contextResolver,
            PushQualityAuditReceiptBoundary auditReceipts
    ) {
        this.outboxWriter = outboxWriter;
        this.contextResolver = contextResolver;
        this.auditReceipts = auditReceipts;
    }

    @Override
    public Mono<Void> correctedRunAdmitted(Event event) {
        return Mono.defer(() -> {
            AuditEventDraft draft = new AuditEventDraft(
                    EVENT_TYPE,
                    (short) 1,
                    event.occurredAt(),
                    AuditOutcome.SUCCESS,
                    null,
                    null,
                    new AuditTarget(
                            TARGET_TYPE,
                            event.childRunId().toString(),
                            null
                    ),
                    new AuditSource(
                            PushQualityAuditReceiptBoundary.SOURCE_SYSTEM,
                            RECORD_TYPE,
                            event.childRunId() + ":" + SOURCE_LABEL,
                            PushQualityAuditReceiptBoundary.SOURCE_SEQUENCE,
                            AuditProvenance.NATIVE
                    ),
                    List.of(),
                    Map.of(
                            "parentRunId",
                            event.parentRunId().toString(),
                            "sourceRowId",
                            event.sourceRowId().toString(),
                            "rowEvaluationId",
                            event.rowEvaluationId().toString(),
                            "runType",
                            "ROW_CORRECTION"
                    )
            );
            Mono<Void> canonicalProjection = contextResolver.currentIdentity(
                            scope(event),
                            correlation(event),
                            null,
                            null
                    )
                    .flatMap(context -> {
                        if (context.actor().type()
                                != AuditActorType.HUMAN
                                || !event.actorId().equals(
                                        context.actor().id()
                                )) {
                            return Mono.error(new IllegalStateException(
                                    "Corrected-run Audit actor changed"
                            ));
                        }
                        return outboxWriter.enqueueProjection(
                                draft,
                                stableContext(context, event)
                        );
                    });
            return auditReceipts.transactional(
                    PushQualityAuditReceiptBoundary.Event
                            .CORRECTED_RUN_ADMITTED,
                    event.childRunId(),
                    event.occurredAt(),
                    canonicalProjection
            );
        });
    }

    private AuditResourceScope scope(Event event) {
        return new AuditResourceScope(
                AuditScopeType.PROJECT,
                event.projectId().toString(),
                null,
                event.projectId()
        );
    }

    private AuditCorrelation correlation(Event event) {
        return new AuditCorrelation(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                event.childRunId(),
                null,
                null,
                null,
                event.parentRunId()
        );
    }

    private TrustedAuditContext stableContext(
            TrustedAuditContext resolved,
            Event event
    ) {
        AuditPrincipal actor = new AuditPrincipal(
                AuditActorType.HUMAN,
                resolved.actor().id(),
                null
        );
        return new TrustedAuditContext(
                actor,
                actor,
                null,
                null,
                resolved.authType(),
                null,
                null,
                null,
                scope(event),
                correlation(event)
        );
    }
}
