package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Mono;

@Service
public class DefaultAuditEventWriter implements AuditEventWriter {

    private final AuditEventFactory eventFactory;
    private final AuditEventStore eventStore;
    private final AuditIngestionMetrics metrics;

    @Autowired
    public DefaultAuditEventWriter(
            AuditEventFactory eventFactory,
            AuditEventStore eventStore,
            AuditIngestionMetrics metrics
    ) {
        this.eventFactory = eventFactory;
        this.eventStore = eventStore;
        this.metrics = metrics;
    }

    public DefaultAuditEventWriter(AuditEventFactory eventFactory, AuditEventStore eventStore) {
        this.eventFactory = eventFactory;
        this.eventStore = eventStore;
        this.metrics = null;
    }

    @Override
    public Mono<Void> append(AuditEventDraft draft, TrustedAuditContext trustedContext) {
        return Mono.defer(() -> {
            try {
                var event = eventFactory.materialize(draft, trustedContext);
                Mono<Void> append = eventStore.append(event)
                        .doOnSuccess(ignored -> appended(event.category()))
                        .doOnError(ignored -> appendFailed());
                return metrics == null ? append : metrics.trackAppend(append);
            } catch (RuntimeException exception) {
                rejected();
                return Mono.error(exception);
            }
        });
    }

    private void appended(com.svedentsov.qa.audit.domain.AuditCategory category) {
        if (metrics != null) {
            metrics.appended(category);
        }
    }

    private void appendFailed() {
        if (metrics != null) {
            metrics.appendFailed();
        }
    }

    private void rejected() {
        if (metrics != null) {
            metrics.rejected();
        }
    }
}
