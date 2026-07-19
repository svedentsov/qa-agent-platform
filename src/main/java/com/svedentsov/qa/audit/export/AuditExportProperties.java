package com.svedentsov.qa.audit.export;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;

@Component
public final class AuditExportProperties {

    private final boolean enabled;
    private final Path artifactRoot;
    private final byte[] encryptionKey;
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
            @Value("${app.audit.export.artifact-root:./data/audit-exports}") String artifactRoot,
            @Value("${app.audit.export.encryption-key:}") String encryptionKey,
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
        this(enabled, Path.of(artifactRoot), decode(encryptionKey), maxRows, maxBytes, pageSize,
                artifactTtl, lease, metadataRetention, metadataPurgeBatch);
    }

    public AuditExportProperties(
            boolean enabled,
            Path artifactRoot,
            byte[] encryptionKey,
            int maxRows,
            long maxBytes,
            int pageSize,
            Duration artifactTtl,
            Duration lease
    ) {
        this(enabled, artifactRoot, encryptionKey, maxRows, maxBytes, pageSize, artifactTtl, lease,
                Duration.ofDays(7), 100);
    }

    public AuditExportProperties(
            boolean enabled,
            Path artifactRoot,
            byte[] encryptionKey,
            int maxRows,
            long maxBytes,
            int pageSize,
            Duration artifactTtl,
            Duration lease,
            Duration metadataRetention,
            int metadataPurgeBatch
    ) {
        if (artifactRoot == null || maxRows < 1 || maxRows > 1_000_000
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
        if (enabled && (encryptionKey == null || encryptionKey.length != 32)) {
            throw new IllegalStateException(
                    "APP_AUDIT_EXPORT_ENCRYPTION_KEY must be a base64-encoded 256-bit key when export is enabled"
            );
        }
        this.enabled = enabled;
        this.artifactRoot = artifactRoot.toAbsolutePath().normalize();
        this.encryptionKey = encryptionKey == null ? new byte[0] : encryptionKey.clone();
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

    public Path artifactRoot() {
        return artifactRoot;
    }

    public byte[] encryptionKey() {
        return encryptionKey.clone();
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

    private static byte[] decode(String value) {
        if (value == null || value.isBlank()) {
            return new byte[0];
        }
        try {
            return Base64.getDecoder().decode(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Audit export encryption key is not valid base64", exception);
        }
    }
}
