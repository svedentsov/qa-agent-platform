package com.svedentsov.qa.orchestration.runtime.source.ingestion;

public class SourceIngestionConflictException extends IllegalStateException {

    public SourceIngestionConflictException(String message) {
        super(message);
    }
}
