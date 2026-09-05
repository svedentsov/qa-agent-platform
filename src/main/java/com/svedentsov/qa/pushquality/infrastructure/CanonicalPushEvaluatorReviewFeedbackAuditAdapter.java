package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditCategory;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditDataClassification;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditScopeType;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.pushquality.application.PushEvaluatorReviewFeedbackAuditPort;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Emits canonical, content-minimized audit events for feedback writes. */
@Component
public final class CanonicalPushEvaluatorReviewFeedbackAuditAdapter
    implements PushEvaluatorReviewFeedbackAuditPort {

    private static final String CREATED =
        "pushquality.evaluator_feedback.created";
    private static final String SUPERSEDED =
        "pushquality.evaluator_feedback.superseded";

    private final AuditOutboxWriter outbox;
    private final AuditTrustedContextResolver contexts;

    public CanonicalPushEvaluatorReviewFeedbackAuditAdapter(
        AuditOutboxWriter outbox,
        AuditTrustedContextResolver contexts
    ) {
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.contexts = Objects.requireNonNull(contexts, "contexts");
    }

    @Override
    public Mono<Void> created(FeedbackMutation event) {
        return write(CREATED, event);
    }

    @Override
    public Mono<Void> superseded(FeedbackMutation event) {
        return write(SUPERSEDED, event);
    }

    private Mono<Void> write(String eventType, FeedbackMutation event) {
        AuditResourceScope scope = new AuditResourceScope(
            AuditScopeType.PROJECT,
            event.projectId().toString(),
            null,
            event.projectId()
        );
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("evaluatorCode", event.evaluatorCode());
        metadata.put("sentiment", event.sentiment().name());
        metadata.put("linkedEvaluatorCount", event.linkedEvaluatorCount());
        if (event.supersedesFeedbackId() != null) {
            metadata.put(
                "supersedesFeedbackId",
                event.supersedesFeedbackId().toString()
            );
        }
        AuditSource source = new AuditSource(
            "pushquality",
            "push_evaluator_review_feedback",
            event.feedbackId() + ":" + eventType,
            0L,
            AuditProvenance.NATIVE
        );
        AuditEventDraft draft = new AuditEventDraft(
            eventType,
            (short) 1,
            event.occurredAt(),
            AuditOutcome.SUCCESS,
            null,
            null,
            new AuditTarget(
                "PUSH_EVALUATOR_REVIEW_FEEDBACK",
                event.feedbackId().toString(),
                null
            ),
            source,
            List.of(),
            metadata
        );
        return contexts.currentIdentity(
                scope,
                AuditCorrelation.empty(),
                null,
                null
            )
            .flatMap(context -> outbox.enqueue(draft, context));
    }
}
