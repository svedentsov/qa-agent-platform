package com.svedentsov.qa.pushquality.dataset.application;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushDatasetRevisionAllocatorTest {

    @Test
    void commandRequiresExactPositiveRevisionAndTrustedCoordinates() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();

        assertThatThrownBy(() -> new PushDatasetRevisionAllocator.AllocateCommand(
            projectId, datasetId, 0, "writer", Instant.EPOCH
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessage("expectedRevision must be positive");
        assertThatThrownBy(() -> new PushDatasetRevisionAllocator.AllocateCommand(
            projectId, datasetId, 1, " ", Instant.EPOCH
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessage("actor must not be blank");
    }
}
