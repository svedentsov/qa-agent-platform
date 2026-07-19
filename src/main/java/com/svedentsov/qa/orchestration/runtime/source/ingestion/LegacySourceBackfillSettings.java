package com.svedentsov.qa.orchestration.runtime.source.ingestion;

/** Read-only configuration boundary used outside the legacy backfill implementation. */
public interface LegacySourceBackfillSettings {

    boolean isStartupEnabled();

    void validate();
}
