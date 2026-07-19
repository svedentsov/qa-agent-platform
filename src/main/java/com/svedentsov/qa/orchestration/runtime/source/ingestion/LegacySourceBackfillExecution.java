package com.svedentsov.qa.orchestration.runtime.source.ingestion;

public record LegacySourceBackfillExecution(
        Outcome outcome,
        LegacySourceBackfillDiagnostics diagnostics
) {
    public enum Outcome {
        EXECUTED,
        LOCK_UNAVAILABLE,
        TIMED_OUT,
        MANUAL_DISABLED
    }
}
