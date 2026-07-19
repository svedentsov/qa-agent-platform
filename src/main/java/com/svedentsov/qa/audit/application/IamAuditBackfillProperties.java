package com.svedentsov.qa.audit.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Component
@ConfigurationProperties(prefix = "app.audit.iam-backfill")
public class IamAuditBackfillProperties {

    private boolean runOnStartup;
    private boolean dryRun = true;
    private int batchSize = 250;
    private int maxBatches = 20;
    private Duration timeout = Duration.ofMinutes(5);
    private Instant cursorOccurredAt;
    private UUID cursorEventId;
    private Instant snapshotUpperOccurredAt;
    private UUID snapshotUpperEventId;
    private Path reportOutputPath;
    private Path checkpointOutputPath;

    public IamAuditBackfillRequest request() {
        IamAuditBackfillCheckpoint checkpoint = checkpoint();
        validateOperationalOutputs(checkpoint);
        return new IamAuditBackfillRequest(dryRun, batchSize, maxBatches, checkpoint);
    }

    private IamAuditBackfillCheckpoint checkpoint() {
        boolean hasCursorAt = cursorOccurredAt != null;
        boolean hasCursorId = cursorEventId != null;
        boolean hasUpperAt = snapshotUpperOccurredAt != null;
        boolean hasUpperId = snapshotUpperEventId != null;
        if (hasCursorAt != hasCursorId || hasUpperAt != hasUpperId) {
            throw new IllegalArgumentException("IAM Audit backfill checkpoint coordinates must be supplied in pairs");
        }
        if (!hasUpperAt) {
            if (hasCursorAt) {
                throw new IllegalArgumentException("A resume cursor requires the original snapshot upper bound");
            }
            return null;
        }
        IamAuditBackfillPosition cursor = hasCursorAt
                ? new IamAuditBackfillPosition(cursorOccurredAt, cursorEventId)
                : null;
        return new IamAuditBackfillCheckpoint(
                cursor,
                new IamAuditBackfillPosition(snapshotUpperOccurredAt, snapshotUpperEventId)
        );
    }

    private void validateOperationalOutputs(IamAuditBackfillCheckpoint checkpoint) {
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("IAM Audit backfill timeout must be positive");
        }
        if (reportOutputPath == null || checkpointOutputPath == null) {
            throw new IllegalArgumentException(
                    "IAM Audit backfill requires report-output-path and checkpoint-output-path"
            );
        }
        if (reportOutputPath.toAbsolutePath().normalize()
                .equals(checkpointOutputPath.toAbsolutePath().normalize())) {
            throw new IllegalArgumentException(
                    "IAM Audit backfill report and checkpoint output paths must be different"
            );
        }
        if (!dryRun && checkpoint == null) {
            throw new IllegalArgumentException(
                    "IAM Audit backfill write requires an explicit snapshot upper bound"
            );
        }
    }

    public boolean isRunOnStartup() {
        return runOnStartup;
    }

    public void setRunOnStartup(boolean runOnStartup) {
        this.runOnStartup = runOnStartup;
    }

    public boolean isDryRun() {
        return dryRun;
    }

    public void setDryRun(boolean dryRun) {
        this.dryRun = dryRun;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public int getMaxBatches() {
        return maxBatches;
    }

    public void setMaxBatches(int maxBatches) {
        this.maxBatches = maxBatches;
    }

    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public Instant getCursorOccurredAt() {
        return cursorOccurredAt;
    }

    public void setCursorOccurredAt(Instant cursorOccurredAt) {
        this.cursorOccurredAt = cursorOccurredAt;
    }

    public UUID getCursorEventId() {
        return cursorEventId;
    }

    public void setCursorEventId(UUID cursorEventId) {
        this.cursorEventId = cursorEventId;
    }

    public Instant getSnapshotUpperOccurredAt() {
        return snapshotUpperOccurredAt;
    }

    public void setSnapshotUpperOccurredAt(Instant snapshotUpperOccurredAt) {
        this.snapshotUpperOccurredAt = snapshotUpperOccurredAt;
    }

    public UUID getSnapshotUpperEventId() {
        return snapshotUpperEventId;
    }

    public void setSnapshotUpperEventId(UUID snapshotUpperEventId) {
        this.snapshotUpperEventId = snapshotUpperEventId;
    }

    public Path getReportOutputPath() {
        return reportOutputPath;
    }

    public void setReportOutputPath(Path reportOutputPath) {
        this.reportOutputPath = reportOutputPath;
    }

    public Path getCheckpointOutputPath() {
        return checkpointOutputPath;
    }

    public void setCheckpointOutputPath(Path checkpointOutputPath) {
        this.checkpointOutputPath = checkpointOutputPath;
    }
}
