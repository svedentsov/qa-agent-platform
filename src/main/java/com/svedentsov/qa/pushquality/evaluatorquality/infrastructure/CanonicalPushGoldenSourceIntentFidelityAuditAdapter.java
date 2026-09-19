package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditScopeType;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenSourceIntentFidelityAuditPort;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Emits content-free denial evidence using only the server's trusted actor context. */
@Component
public final class CanonicalPushGoldenSourceIntentFidelityAuditAdapter
    implements PushGoldenSourceIntentFidelityAuditPort {

    private static final String REFUSED =
        "pushquality.golden_source_intent_fidelity.refused";

    private final AuditOutboxWriter outbox;
    private final AuditTrustedContextResolver contexts;

    public CanonicalPushGoldenSourceIntentFidelityAuditAdapter(
        AuditOutboxWriter outbox,
        AuditTrustedContextResolver contexts
    ) {
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.contexts = Objects.requireNonNull(contexts, "contexts");
    }

    @Override
    public Mono<Void> refused(Refusal refusal) {
        Objects.requireNonNull(refusal, "refusal");
        Objects.requireNonNull(refusal.projectId(), "refusal.projectId");
        Objects.requireNonNull(refusal.goldenDatasetId(), "refusal.goldenDatasetId");
        Objects.requireNonNull(refusal.commandId(), "refusal.commandId");
        Objects.requireNonNull(refusal.reasonCode(), "refusal.reasonCode");
        Objects.requireNonNull(refusal.occurredAt(), "refusal.occurredAt");

        AuditResourceScope scope = new AuditResourceScope(
            AuditScopeType.PROJECT,
            refusal.projectId().toString(),
            null,
            refusal.projectId()
        );
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("goldenDatasetId", refusal.goldenDatasetId().toString());
        if (refusal.waveId() != null) {
            metadata.put("waveId", refusal.waveId().toString());
        }
        if (refusal.sourceItemId() != null) {
            metadata.put("sourceItemId", refusal.sourceItemId().toString());
        }
        AuditEventDraft draft = new AuditEventDraft(
            REFUSED,
            (short) 1,
            refusal.occurredAt(),
            AuditOutcome.DENIED,
            refusal.reasonCode(),
            null,
            new AuditTarget(
                "GOLDEN_SOURCE_INTENT_FIDELITY_COMMAND",
                refusal.commandId().toString(),
                null
            ),
            new AuditSource(
                "pushquality",
                "push_golden_source_intent_fidelity_refusal",
                refusal.commandId() + ":REFUSED",
                0L,
                AuditProvenance.NATIVE
            ),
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
