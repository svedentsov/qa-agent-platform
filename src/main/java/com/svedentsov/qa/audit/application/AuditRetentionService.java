package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AuditRetentionRepository;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Locale;
import java.util.regex.Pattern;

public final class AuditRetentionService {

    private static final Pattern RETENTION_CLASS = Pattern.compile("[A-Z][A-Z0-9_]{0,79}");
    private static final Pattern OPERATOR_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:@-]{0,199}");
    private static final Pattern DIGEST = Pattern.compile("[0-9a-f]{64}");

    private final AuditRetentionRepository repository;
    private final AuditRetentionEventProjector eventProjector;
    private final AuditOperationsMetrics metrics;

    public AuditRetentionService(
            AuditRetentionRepository repository,
            AuditRetentionEventProjector eventProjector,
            AuditOperationsMetrics metrics
    ) {
        this.repository = repository;
        this.eventProjector = eventProjector;
        this.metrics = metrics;
    }

    public Mono<AuditRetentionManifest> dryRun(AuditRetentionDryRunRequest request) {
        return Mono.defer(() -> {
            validate(request);
            return repository.prepareManifest(
                    request.retentionClass().trim().toUpperCase(Locale.ROOT),
                    request.hardMax(),
                    request.operatorId().trim(),
                    request.manifestTtl()
            );
        });
    }

    public Mono<AuditRetentionPurgeReceipt> purge(AuditRetentionPurgeRequest request) {
        return Mono.defer(() -> {
            validate(request);
            return repository.applyManifest(
                            request.manifestId(),
                            request.expectedDigest(),
                            request.expectedCount(),
                            request.operatorId().trim()
                    )
                    .flatMap(receipt -> eventProjector.project(receipt).thenReturn(receipt))
                    .doOnSuccess(receipt -> metrics.retentionCompleted(receipt.deletedCount()))
                    .doOnError(ignored -> metrics.retentionFailed());
        });
    }

    private void validate(AuditRetentionDryRunRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Audit retention dry-run request is required");
        }
        String retentionClass = request.retentionClass() == null
                ? "" : request.retentionClass().trim().toUpperCase(Locale.ROOT);
        if (!RETENTION_CLASS.matcher(retentionClass).matches()) {
            throw new IllegalArgumentException("Invalid Audit retention class");
        }
        if (request.hardMax() < 1 || request.hardMax() > 5000) {
            throw new IllegalArgumentException("Audit retention hard maximum must be between 1 and 5000");
        }
        if (!operator(request.operatorId())) {
            throw new IllegalArgumentException("Invalid Audit retention operator id");
        }
        Duration ttl = request.manifestTtl();
        if (ttl == null || ttl.compareTo(Duration.ofMinutes(5)) < 0
                || ttl.compareTo(Duration.ofHours(24)) > 0) {
            throw new IllegalArgumentException("Audit retention manifest TTL must be between 5m and 24h");
        }
    }

    private void validate(AuditRetentionPurgeRequest request) {
        if (request == null || request.manifestId() == null) {
            throw new IllegalArgumentException("Audit retention manifest id is required");
        }
        if (!AuditRetentionPurgeRequest.REQUIRED_CONFIRMATION.equals(request.confirmation())) {
            throw new IllegalArgumentException("Explicit Audit retention purge confirmation is required");
        }
        if (request.expectedDigest() == null || !DIGEST.matcher(request.expectedDigest()).matches()) {
            throw new IllegalArgumentException("Invalid Audit retention manifest digest");
        }
        if (request.expectedCount() < 1 || request.expectedCount() > 5000) {
            throw new IllegalArgumentException("Audit retention expected count must be between 1 and 5000");
        }
        if (!operator(request.operatorId())) {
            throw new IllegalArgumentException("Invalid Audit retention operator id");
        }
    }

    private boolean operator(String value) {
        return value != null && OPERATOR_ID.matcher(value.trim()).matches();
    }
}
