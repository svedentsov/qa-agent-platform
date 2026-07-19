package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import java.util.Objects;

/** Stable event names crossing the source-ingestion process boundary. */
public enum SourceIngestionEventType {
    EXTRACTION_REQUESTED(SourceIngestionStage.EXTRACTION),
    INDEXING_REQUESTED(SourceIngestionStage.INDEXING);

    private final SourceIngestionStage stage;

    SourceIngestionEventType(SourceIngestionStage stage) {
        this.stage = stage;
    }

    public SourceIngestionStage stage() {
        return stage;
    }

    public static SourceIngestionEventType forStage(SourceIngestionStage stage) {
        return switch (Objects.requireNonNull(stage, "stage")) {
            case EXTRACTION -> EXTRACTION_REQUESTED;
            case INDEXING -> INDEXING_REQUESTED;
        };
    }
}
