package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.audit.api.AuditApiDtos;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryException;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
import com.svedentsov.qa.audit.security.AuditFieldPolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

@Service
public final class AuditSensitiveViewService {

    private static final String SELF_AUDIT_EVENT = "audit.event.sensitive_viewed";

    private final Optional<AuditQueryRepository> repository;
    private final AuditEventWriter writer;
    private final AuditRuntimeSourceReceiptWriter runtimeReceipts;
    private final AuditTrustedContextResolver contexts;
    private final AuditFieldPolicy fieldPolicy;
    private final Duration timeout;
    private final Clock clock;

    @Autowired
    public AuditSensitiveViewService(
            Optional<AuditQueryRepository> repository,
            AuditEventWriter writer,
            ObjectProvider<AuditRuntimeSourceReceiptWriter> runtimeReceipts,
            AuditTrustedContextResolver contexts,
            AuditFieldPolicy fieldPolicy,
            @Value("${app.audit.query.timeout:PT5S}") Duration timeout
    ) {
        this(
                repository,
                writer,
                runtimeReceipts.getIfAvailable(
                        AuditRuntimeSourceReceiptWriter::failClosedUnconfigured
                ),
                contexts,
                fieldPolicy,
                timeout,
                Clock.systemUTC()
        );
    }

    public AuditSensitiveViewService(
            AuditQueryRepository repository,
            AuditEventWriter writer,
            AuditTrustedContextResolver contexts,
            AuditFieldPolicy fieldPolicy,
            Duration timeout,
            Clock clock
    ) {
        this(
                Optional.ofNullable(repository),
                writer,
                AuditRuntimeSourceReceiptWriter.noopForIsolatedTests(),
                contexts,
                fieldPolicy,
                timeout,
                clock
        );
    }

    public AuditSensitiveViewService(
            AuditQueryRepository repository,
            AuditEventWriter writer,
            AuditRuntimeSourceReceiptWriter runtimeReceipts,
            AuditTrustedContextResolver contexts,
            AuditFieldPolicy fieldPolicy,
            Duration timeout,
            Clock clock
    ) {
        this(
                Optional.ofNullable(repository),
                writer,
                runtimeReceipts,
                contexts,
                fieldPolicy,
                timeout,
                clock
        );
    }

    private AuditSensitiveViewService(
            Optional<AuditQueryRepository> repository,
            AuditEventWriter writer,
            AuditRuntimeSourceReceiptWriter runtimeReceipts,
            AuditTrustedContextResolver contexts,
            AuditFieldPolicy fieldPolicy,
            Duration timeout,
            Clock clock
    ) {
        this.repository = repository;
        this.writer = writer;
        this.runtimeReceipts = runtimeReceipts;
        this.contexts = contexts;
        this.fieldPolicy = fieldPolicy;
        this.timeout = timeout;
        this.clock = clock;
    }

    public Mono<AuditApiDtos.EventDetail> reveal(String rawEventId, AuditAuthorizedScope scope) {
        return Mono.defer(() -> repository.orElseThrow(AuditQueryException::unavailable)
                        .findById(eventId(rawEventId), scope)
                        .switchIfEmpty(Mono.error(AuditQueryException.notFound()))
                        .flatMap(event -> SELF_AUDIT_EVENT.equals(event.eventType())
                                ? Mono.just(AuditApiDtos.sensitiveDetail(event, fieldPolicy))
                                : selfAudit(event.eventId())
                                        .thenReturn(AuditApiDtos.sensitiveDetail(event, fieldPolicy))))
                .timeout(timeout, Mono.error(new TimeoutException("Audit sensitive query timed out")))
                .onErrorMap(error -> !(error instanceof AuditQueryException),
                        error -> AuditQueryException.unavailable());
    }

    private Mono<Void> selfAudit(UUID viewedEventId) {
        UUID sourceId = UUID.randomUUID();
        java.time.Instant occurredAt = clock.instant();
        AuditEventDraft draft = new AuditEventDraft(
                SELF_AUDIT_EVENT,
                (short) 1,
                occurredAt,
                AuditOutcome.SUCCESS,
                null,
                null,
                new AuditTarget("AUDIT_EVENT", viewedEventId.toString(), null),
                new AuditSource(
                        "audit-api", "sensitive_view", sourceId.toString(), 0, AuditProvenance.NATIVE
                ),
                List.of(),
                Map.of("eventCount", 1)
        );
        AuditRuntimeSourceReceipt receipt = new AuditRuntimeSourceReceipt(
                "audit-sensitive-view-boundary",
                SELF_AUDIT_EVENT,
                occurredAt,
                "audit-api",
                "sensitive_view",
                sourceId.toString(),
                0
        );
        return runtimeReceipts.register(receipt)
                .then(contexts.currentIdentity(
                        AuditResourceScope.instance(), AuditCorrelation.empty(), null, null
                ))
                .flatMap(context -> writer.append(draft, context));
    }

    private UUID eventId(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (RuntimeException exception) {
            throw AuditQueryException.invalidFilter();
        }
    }
}
