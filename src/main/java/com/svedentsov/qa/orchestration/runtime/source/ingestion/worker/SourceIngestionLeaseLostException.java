package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

public final class SourceIngestionLeaseLostException extends RuntimeException {

    public SourceIngestionLeaseLostException(String message) {
        super(message);
    }
}
