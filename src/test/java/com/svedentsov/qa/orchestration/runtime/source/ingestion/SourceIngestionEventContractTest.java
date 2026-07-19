package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceIngestionEventContractTest {

    @Test
    void rejectsEventTypeThatDoesNotMatchStage() {
        assertThatThrownBy(() -> event(
                SourceIngestionStage.EXTRACTION,
                SourceIngestionEventType.INDEXING_REQUESTED,
                SourceIngestionOutboxEvent.CURRENT_EVENT_SCHEMA_VERSION
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("eventType");
    }

    @Test
    void rejectsUnknownEventSchemaVersionBeforeWorkerExecution() {
        assertThatThrownBy(() -> event(
                SourceIngestionStage.EXTRACTION,
                SourceIngestionEventType.EXTRACTION_REQUESTED,
                2
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported source ingestion event schema version");
    }

    private SourceIngestionOutboxEvent event(
            SourceIngestionStage stage,
            SourceIngestionEventType eventType,
            int schemaVersion
    ) {
        Instant now = Instant.parse("2026-07-11T00:00:00Z");
        return new SourceIngestionOutboxEvent(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), stage,
                eventType, schemaVersion, SourceOutboxStatus.PENDING,
                "source-version/test/" + stage.name().toLowerCase(), "{}", now,
                null, null, null, null, 0, 3, null, null,
                now, now, null, null, 0L
        );
    }
}
