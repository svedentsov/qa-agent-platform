package com.svedentsov.qa.orchestration.runtime.source.ingestion;

/** Read-only configuration boundary used outside the worker implementation. */
public interface SourceIngestionWorkerSettings {

    boolean isEnabled();

    void validate();
}
