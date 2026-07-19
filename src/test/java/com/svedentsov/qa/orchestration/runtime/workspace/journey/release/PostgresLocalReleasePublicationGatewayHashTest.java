package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.ReleaseOutcome;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PostgresLocalReleasePublicationGatewayHashTest {

    @Test
    void requestHashMatchesV404Utf8LengthFramingAndFieldOrder() {
        String requestHash = PostgresLocalReleasePublicationGateway.requestHash(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            UUID.fromString("00000000-0000-0000-0000-000000000002"),
            UUID.fromString("00000000-0000-0000-0000-000000000003"),
            "AB".repeat(32),
            "CD".repeat(32),
            "EF".repeat(32),
            ReleaseOutcome.CONDITIONAL,
            "  журнал-релизов  ",
            "  ключ:ё  ");

        assertEquals("902f43d3ba770e20b91ea21fa0c60f487cd816fe4da23b3cf9adc0a9afa8c996", requestHash);
    }
}
