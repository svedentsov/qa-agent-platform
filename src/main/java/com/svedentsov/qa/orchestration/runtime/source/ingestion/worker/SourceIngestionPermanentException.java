package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

public final class SourceIngestionPermanentException extends RuntimeException {

    public SourceIngestionPermanentException(String message) {
        super(message);
    }

    public SourceIngestionPermanentException(String message, Throwable cause) {
        super(message, cause);
    }
}
