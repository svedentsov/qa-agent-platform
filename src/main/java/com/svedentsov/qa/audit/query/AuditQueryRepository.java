package com.svedentsov.qa.audit.query;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface AuditQueryRepository {

    Mono<List<AuditQueryEvent>> findPage(PageRequest request, AuditAuthorizedScope scope);

    Mono<AuditQueryEvent> findById(UUID eventId, AuditAuthorizedScope scope);

    default Mono<List<AuditRelatedEvent>> findRelated(UUID eventId, int limit, AuditAuthorizedScope scope) {
        return Mono.error(new UnsupportedOperationException("Related Audit query is unavailable"));
    }

    default Mono<List<AuditFacetCount>> facets(AuditQueryFilter filter, AuditAuthorizedScope scope) {
        return Mono.error(new UnsupportedOperationException("Audit facets query is unavailable"));
    }

    default Mono<AuditSummary> summary(AuditQueryFilter filter, AuditAuthorizedScope scope) {
        return Mono.error(new UnsupportedOperationException("Audit summary query is unavailable"));
    }

    default Mono<Instant> newestRecordedAfter(
            AuditQueryFilter filter,
            Instant sinceSnapshot,
            Instant checkedAt,
            AuditAuthorizedScope scope
    ) {
        return Mono.error(new UnsupportedOperationException("Audit new-events query is unavailable"));
    }

    /**
     * Returns the newest canonical record timestamp for the source-health banner.
     * An empty result is a successfully queried, currently empty canonical store.
     */
    default Mono<Instant> latestRecordedAt(AuditAuthorizedScope scope) {
        return Mono.empty();
    }

    record PageRequest(
            AuditQueryFilter filter,
            Instant snapshotAt,
            Instant afterOccurredAt,
            UUID afterEventId,
            int fetchSize
    ) {
        public PageRequest {
            if (filter == null || snapshotAt == null || fetchSize < 1 || fetchSize > 101
                    || ((afterOccurredAt == null) != (afterEventId == null))) {
                throw new IllegalArgumentException("Invalid Audit page request");
            }
        }
    }
}
