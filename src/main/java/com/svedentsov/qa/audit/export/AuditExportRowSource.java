package com.svedentsov.qa.audit.export;

import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryFilter;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
public final class AuditExportRowSource {

    private final Optional<AuditQueryRepository> repository;

    public AuditExportRowSource(Optional<AuditQueryRepository> repository) {
        this.repository = repository;
    }

    public Mono<List<AuditQueryEvent>> page(
            AuditQueryFilter filter,
            AuditAuthorizedScope scope,
            Instant snapshotAt,
            Instant afterOccurredAt,
            UUID afterEventId,
            int pageSize
    ) {
        return Mono.defer(() -> repository
                .orElseThrow(AuditExportException::unavailable)
                .findPage(new AuditQueryRepository.PageRequest(
                        filter, snapshotAt, afterOccurredAt, afterEventId, pageSize
                ), scope));
    }

    public Mono<Long> count(AuditQueryFilter filter, AuditAuthorizedScope scope) {
        return Mono.defer(() -> repository
                .orElseThrow(AuditExportException::unavailable)
                .summary(filter, scope)
                .map(summary -> summary.total()));
    }
}
