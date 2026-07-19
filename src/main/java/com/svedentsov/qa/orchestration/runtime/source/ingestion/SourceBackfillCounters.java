package com.svedentsov.qa.orchestration.runtime.source.ingestion;

/** CAS-applied counter delta for a durable backfill run. */
public record SourceBackfillCounters(
        long discovered,
        long migrated,
        long reconciled,
        long quarantined,
        long failed
) {

    public static SourceBackfillCounters none() {
        return new SourceBackfillCounters(0, 0, 0, 0, 0);
    }

    public SourceBackfillCounters {
        if (discovered < 0 || migrated < 0 || reconciled < 0 || quarantined < 0 || failed < 0) {
            throw new IllegalArgumentException("backfill counters must be non-negative");
        }
    }

    public SourceBackfillCounters plus(SourceBackfillCounters delta) {
        if (delta == null) {
            throw new IllegalArgumentException("delta must not be null");
        }
        return new SourceBackfillCounters(
                Math.addExact(discovered, delta.discovered),
                Math.addExact(migrated, delta.migrated),
                Math.addExact(reconciled, delta.reconciled),
                Math.addExact(quarantined, delta.quarantined),
                Math.addExact(failed, delta.failed)
        );
    }
}
