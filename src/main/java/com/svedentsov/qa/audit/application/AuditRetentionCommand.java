package com.svedentsov.qa.audit.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

/**
 * Opt-in one-shot command. It never chooses candidates during purge: the
 * operator must provide the exact id, digest and count returned by dry-run.
 */
@Component
@ConditionalOnProperty(prefix = "app.audit.retention", name = "run-on-startup", havingValue = "true")
public final class AuditRetentionCommand implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AuditRetentionCommand.class);

    private final AuditRetentionService service;
    private final String mode;
    private final String retentionClass;
    private final int hardMax;
    private final String operatorId;
    private final Duration manifestTtl;
    private final String manifestId;
    private final String expectedDigest;
    private final int expectedCount;
    private final String confirmation;
    private final Duration timeout;

    public AuditRetentionCommand(
            AuditRetentionService service,
            @Value("${app.audit.retention.mode:dry-run}") String mode,
            @Value("${app.audit.retention.retention-class:}") String retentionClass,
            @Value("${app.audit.retention.hard-max:500}") int hardMax,
            @Value("${app.audit.retention.operator-id:}") String operatorId,
            @Value("${app.audit.retention.manifest-ttl:PT1H}") Duration manifestTtl,
            @Value("${app.audit.retention.manifest-id:}") String manifestId,
            @Value("${app.audit.retention.expected-digest:}") String expectedDigest,
            @Value("${app.audit.retention.expected-count:0}") int expectedCount,
            @Value("${app.audit.retention.confirm:}") String confirmation,
            @Value("${app.audit.retention.timeout:PT2M}") Duration timeout
    ) {
        this.service = service;
        this.mode = mode;
        this.retentionClass = retentionClass;
        this.hardMax = hardMax;
        this.operatorId = operatorId;
        this.manifestTtl = manifestTtl;
        this.manifestId = manifestId;
        this.expectedDigest = expectedDigest;
        this.expectedCount = expectedCount;
        this.confirmation = confirmation;
        this.timeout = requireTimeout(timeout);
    }

    @Override
    public void run(ApplicationArguments args) {
        String normalizedMode = mode == null ? "" : mode.trim().toUpperCase(Locale.ROOT);
        switch (normalizedMode) {
            case "DRY_RUN", "DRY-RUN" -> dryRun();
            case "PURGE" -> purge();
            default -> throw new IllegalArgumentException(
                    "app.audit.retention.mode must be dry-run or purge"
            );
        }
    }

    private void dryRun() {
        AuditRetentionManifest manifest = service.dryRun(new AuditRetentionDryRunRequest(
                retentionClass, hardMax, operatorId, manifestTtl
        )).block(timeout);
        if (manifest == null) {
            throw new IllegalStateException("Audit retention dry run returned no manifest");
        }
        log.info(
                "Audit retention dry run: manifestId={}, class={}, policyVersion={}, cutoff={}, "
                        + "candidateCount={}, digest={}, expiresAt={}",
                manifest.manifestId(), manifest.retentionClass(), manifest.policyVersion(),
                manifest.cutoffAt(), manifest.candidateCount(), manifest.manifestDigest(),
                manifest.expiresAt()
        );
    }

    private void purge() {
        UUID parsedManifestId;
        try {
            parsedManifestId = UUID.fromString(manifestId == null ? "" : manifestId.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("A valid app.audit.retention.manifest-id is required", exception);
        }
        AuditRetentionPurgeReceipt receipt = service.purge(new AuditRetentionPurgeRequest(
                parsedManifestId,
                expectedDigest == null ? null : expectedDigest.trim(),
                expectedCount,
                operatorId,
                confirmation
        )).block(timeout);
        if (receipt == null) {
            throw new IllegalStateException("Audit retention purge returned no receipt");
        }
        log.info(
                "Audit retention purge completed: runId={}, manifestId={}, class={}, "
                        + "policyVersion={}, cutoff={}, deletedCount={}, digest={}",
                receipt.runId(), receipt.manifestId(), receipt.retentionClass(),
                receipt.policyVersion(), receipt.cutoffAt(), receipt.deletedCount(),
                receipt.manifestDigest()
        );
    }

    private static Duration requireTimeout(Duration value) {
        if (value == null || value.isNegative() || value.isZero()
                || value.compareTo(Duration.ofMinutes(10)) > 0) {
            throw new IllegalArgumentException("Audit retention timeout must be between 1ms and 10m");
        }
        return value;
    }
}
