package com.svedentsov.qa.audit.export;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public final class AuditExportProperties {

    private final boolean enabled;
    private final int maxRows;
    private final long maxBytes;
    private final int pageSize;
    private final Duration artifactTtl;
    private final Duration lease;
    private final Duration metadataRetention;
    private final int metadataPurgeBatch;

    @Autowired
    public AuditExportProperties(
            @Value("${app.audit.export.enabled:false}") boolean enabled,
            @Value("${app.audit.export.max-rows:50000}") int maxRows,
            @Value("${app.audit.export.max-bytes:52428800}") long maxBytes,
            @Value("${app.audit.export.page-size:100}") int pageSize,
            @Value("${app.audit.export.artifact-ttl:PT15M}") Duration artifactTtl,
            @Value("${app.audit.export.worker-lease:PT2M}") Duration lease,
            @Value("${app.audit.export.metadata-retention:P7D}")
            Duration metadataRetention,
            @Value("${app.audit.export.metadata-purge-batch:100}")
            int metadataPurgeBatch
    ) {
        if (maxRows < 1 || maxRows > 1_000_000
                || maxBytes < 1024 || maxBytes > 1_073_741_824L
                || pageSize < 1 || pageSize > 100
                || artifactTtl == null || artifactTtl.compareTo(Duration.ofMinutes(1)) < 0
                || artifactTtl.compareTo(Duration.ofHours(24)) > 0
                || lease == null || lease.isZero() || lease.isNegative()
                || lease.compareTo(Duration.ofMinutes(10)) > 0
                || metadataRetention == null || metadataRetention.compareTo(Duration.ofDays(1)) < 0
                || metadataRetention.compareTo(Duration.ofDays(30)) > 0
                || metadataPurgeBatch < 2 || metadataPurgeBatch > 500) {
            throw new IllegalArgumentException("Invalid Audit export configuration");
        }
        this.enabled = enabled;
        this.maxRows = maxRows;
        this.maxBytes = maxBytes;
        this.pageSize = pageSize;
        this.artifactTtl = artifactTtl;
        this.lease = lease;
        this.metadataRetention = metadataRetention;
        this.metadataPurgeBatch = metadataPurgeBatch;
    }

    public boolean enabled() {
        return enabled;
    }

    public AuditExportProperties(
            boolean enabled, int maxRows, long maxBytes, int pageSize,
            Duration artifactTtl, Duration lease
    ) {
        this(enabled, maxRows, maxBytes, pageSize, artifactTtl, lease, Duration.ofDays(7), 100);
    }

    public int maxRows() {
        return maxRows;
    }

    public long maxBytes() {
        return maxBytes;
    }

    public int pageSize() {
        return pageSize;
    }

    public Duration artifactTtl() {
        return artifactTtl;
    }

    public Duration lease() {
        return lease;
    }

    public Duration metadataRetention() {
        return metadataRetention;
    }

    public int metadataPurgeBatch() {
        return metadataPurgeBatch;
    }

    public void requireEnabled() {
        if (!enabled) {
            throw AuditExportException.disabled();
        }
    }

}
