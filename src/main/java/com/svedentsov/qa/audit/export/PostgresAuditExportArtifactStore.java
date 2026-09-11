package com.svedentsov.qa.audit.export;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/** Atomic, key-free PostgreSQL storage. No files, partial files or filesystem fallback. */
@Component
public final class PostgresAuditExportArtifactStore implements AuditExportArtifactStore {
    private final AuditExportProperties properties;
    private final DatabaseClient database;

    public PostgresAuditExportArtifactStore(AuditExportProperties properties, DatabaseClient database) {
        this.properties = Objects.requireNonNull(properties);
        this.database = Objects.requireNonNull(database);
    }

    @Override
    public Mono<StoredArtifact> write(UUID jobId, ArtifactWriter writer) {
        return Mono.fromCallable(() -> prepare(jobId, writer))
            .subscribeOn(Schedulers.boundedElastic())
            .flatMap(prepared -> database.sql("""
                INSERT INTO audit_export_artifacts(job_id, payload, payload_sha256, row_count, byte_count)
                SELECT job_id, :payload, :digest, :rows, :bytes FROM audit_export_jobs
                WHERE job_id = :jobId AND status = 'RUNNING' AND lease_until > clock_timestamp()
                ON CONFLICT (job_id) DO NOTHING
                """)
                .bind("jobId", jobId).bind("payload", prepared.payload())
                .bind("digest", prepared.artifact().digest())
                .bind("rows", prepared.artifact().rowCount()).bind("bytes", prepared.artifact().byteCount())
                .fetch().rowsUpdated()
                .flatMap(inserted -> inserted == 1 ? Mono.just(prepared.artifact())
                    : existing(jobId).filter(saved -> saved.artifact().equals(prepared.artifact())
                            && Arrays.equals(saved.payload(), prepared.payload()))
                        .switchIfEmpty(Mono.error(new IllegalStateException("AUDIT_EXPORT_ARTIFACT_CONFLICT_OR_JOB_INACTIVE")))
                        .thenReturn(prepared.artifact())));
    }

    @Override
    public Mono<byte[]> read(UUID jobId, String artifactRef) {
        return Mono.defer(() -> {
            properties.requireEnabled();
            requireReference(jobId, artifactRef);
            return existing(jobId).map(saved -> {
                if (saved.payload().length > properties.maxBytes()) throw AuditExportException.limitExceeded();
                if (saved.payload().length != saved.artifact().byteCount()
                        || !digest(saved.payload()).equals(saved.artifact().digest())) {
                    throw new IllegalStateException("AUDIT_EXPORT_ARTIFACT_INTEGRITY_FAILED");
                }
                return saved.payload();
            }).switchIfEmpty(Mono.error(new IllegalStateException("AUDIT_EXPORT_DATABASE_ARTIFACT_MISSING")));
        });
    }

    @Override
    public Mono<Void> delete(UUID jobId, String artifactRef) {
        return Mono.defer(() -> {
            requireReference(jobId, artifactRef);
            return database.sql("DELETE FROM audit_export_artifacts WHERE job_id = :jobId")
                .bind("jobId", jobId).fetch().rowsUpdated().then();
        });
    }

    @Override
    public Mono<Long> cleanupPartialsBefore(Instant cutoff) {
        // A failed writer never commits payload; there are no partial objects to sweep.
        return Mono.fromSupplier(() -> { Objects.requireNonNull(cutoff); return 0L; });
    }

    private Mono<Prepared> existing(UUID jobId) {
        return database.sql("""
            SELECT payload, payload_sha256, row_count, byte_count
            FROM audit_export_artifacts WHERE job_id = :jobId
            """).bind("jobId", jobId).map((row, metadata) -> new Prepared(
                Objects.requireNonNull(row.get("payload", byte[].class)),
                new StoredArtifact(reference(jobId), row.get("payload_sha256", String.class),
                    Objects.requireNonNull(row.get("row_count", Integer.class)),
                    Objects.requireNonNull(row.get("byte_count", Long.class)))))
            .one();
    }

    private Prepared prepare(UUID jobId, ArtifactWriter writer) throws Exception {
        properties.requireEnabled();
        Objects.requireNonNull(jobId);
        Objects.requireNonNull(writer);
        var bytes = new ByteArrayOutputStream();
        OutputStream bounded = new OutputStream() {
            @Override public void write(int value) {
                requireCapacity(1);
                bytes.write(value);
            }
            @Override public void write(byte[] values, int offset, int length) {
                Objects.checkFromIndexSize(offset, length, values.length);
                requireCapacity(length);
                bytes.write(values, offset, length);
            }
            private void requireCapacity(int additional) {
                if ((long) bytes.size() + additional > properties.maxBytes())
                    throw AuditExportException.limitExceeded();
            }
        };
        ContentSummary summary = Objects.requireNonNull(writer.write(bounded));
        if (summary.rowCount() < 0 || summary.rowCount() > properties.maxRows()
                || summary.byteCount() != bytes.size()) {
            throw new IllegalStateException("AUDIT_EXPORT_ARTIFACT_SUMMARY_MISMATCH");
        }
        byte[] payload = bytes.toByteArray();
        return new Prepared(payload, new StoredArtifact(reference(jobId), digest(payload),
            summary.rowCount(), summary.byteCount()));
    }

    private static String digest(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (java.security.NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }

    private static String reference(UUID jobId) { return Objects.requireNonNull(jobId) + ".audx"; }

    private static void requireReference(UUID jobId, String artifactRef) {
        if (!reference(jobId).equals(artifactRef))
            throw new IllegalArgumentException("Invalid Audit export artifact reference");
    }

    private record Prepared(byte[] payload, StoredArtifact artifact) {}
}
