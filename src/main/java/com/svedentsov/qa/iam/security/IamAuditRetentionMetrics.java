package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.infrastructure.IamAuditRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Exposes only an aggregate retention backlog. Audit contents, actors, reasons,
 * addresses, and identifiers never become metric labels or samples.
 */
@Component
public final class IamAuditRetentionMetrics {

    private final IamAuditRepository auditRepository;
    private final IamSecurityProperties properties;
    private final MeterRegistry registry;
    private final AtomicLong backlog = new AtomicLong();
    private final AtomicBoolean refreshInProgress = new AtomicBoolean();

    public IamAuditRetentionMetrics(
            IamAuditRepository auditRepository,
            IamSecurityProperties properties,
            MeterRegistry registry
    ) {
        this.auditRepository = auditRepository;
        this.properties = properties;
        this.registry = registry;
        registry.gauge("iam.audit.retention.backlog", backlog, AtomicLong::doubleValue);
    }

    @Scheduled(
            fixedDelayString = "${app.security.iam.audit.monitoring-interval:PT15M}",
            initialDelayString = "${app.security.iam.audit.monitoring-initial-delay:PT1M}"
    )
    Mono<Void> refreshScheduled() {
        // Spring's reactive @Scheduled adapter owns subscription and error
        // supervision. Mono.defer makes each scheduled subscription perform a
        // fresh query while the guard prevents overlap during a slow database call.
        return Mono.defer(() -> {
            if (!refreshInProgress.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return refreshNow()
                    .doOnError(ignored -> registry.counter("iam.audit.retention.monitoring.errors").increment())
                    .doFinally(ignored -> refreshInProgress.set(false))
                    .then();
        });
    }

    Mono<Long> refreshNow() {
        Instant cutoff = Instant.now().minus(properties.getAudit().getRetentionDays(), ChronoUnit.DAYS);
        return auditRepository.countOlderThan(cutoff)
                .doOnNext(backlog::set);
    }

    long backlog() {
        return backlog.get();
    }
}
