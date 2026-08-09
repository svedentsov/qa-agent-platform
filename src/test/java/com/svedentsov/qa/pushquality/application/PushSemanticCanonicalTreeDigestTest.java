package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticCanonicalTreeDigestTest {

    @Test
    void fingerprintsJavaTimeValuesDeterministically() {
        Map<String, Object> value = Map.of(
                "capturedAt", Instant.parse("2026-08-04T10:00:00Z")
        );

        assertThat(PushSemanticCanonicalTreeDigest.digest("instant-v1", value))
                .isEqualTo(
                        PushSemanticCanonicalTreeDigest.digest(
                                "instant-v1",
                                value
                        )
                );
    }
}
