package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

public enum LegacyOriginState {
    DISCOVERED,
    MIGRATED,
    RECONCILED,
    QUARANTINED,
    FAILED
}
