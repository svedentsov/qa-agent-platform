package com.svedentsov.qa.audit.application;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.ReactiveHealthIndicator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component("auditOperations")
public final class AuditOperationsHealthIndicator implements ReactiveHealthIndicator {

    private final AuditOperationsSnapshotProvider snapshotProvider;

    public AuditOperationsHealthIndicator(AuditOperationsSnapshotProvider snapshotProvider) {
        this.snapshotProvider = snapshotProvider;
    }

    @Override
    public Mono<Health> health() {
        return snapshotProvider.snapshot()
                .map(snapshot -> {
                    Health.Builder builder = snapshot.hardFailure() ? Health.down() : Health.up();
                    return builder
                            .withDetail("retentionBacklog", snapshot.retentionBacklog())
                            .withDetail("integrityMismatches", snapshot.integrityMismatches())
                            .withDetail("missingRetentionCompletionEvents",
                                    snapshot.missingRetentionCompletionEvents())
                            .withDetail("quarantinedOutbox", snapshot.quarantinedOutbox())
                            .withDetail("claimableOutbox", snapshot.claimableOutbox())
                            .withDetail("oldestClaimableAgeSeconds",
                                    snapshot.oldestClaimableAgeSeconds())
                            .build();
                })
                .onErrorResume(ignored -> Mono.just(Health.down()
                        .withDetail("code", "AUDIT_OPERATIONS_MONITOR_UNAVAILABLE")
                        .build()));
    }
}
