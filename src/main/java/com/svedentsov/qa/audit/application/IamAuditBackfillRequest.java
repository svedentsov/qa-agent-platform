package com.svedentsov.qa.audit.application;

public record IamAuditBackfillRequest(
        boolean dryRun,
        int batchSize,
        int maxBatches,
        IamAuditBackfillCheckpoint checkpoint
) {

    public static final int MAX_BATCH_SIZE = 1_000;
    public static final int MAX_BATCHES_PER_RUN = 10_000;

    public IamAuditBackfillRequest {
        if (batchSize < 1 || batchSize > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("IAM Audit backfill batchSize must be between 1 and 1000");
        }
        if (maxBatches < 1 || maxBatches > MAX_BATCHES_PER_RUN) {
            throw new IllegalArgumentException("IAM Audit backfill maxBatches must be between 1 and 10000");
        }
    }
}
