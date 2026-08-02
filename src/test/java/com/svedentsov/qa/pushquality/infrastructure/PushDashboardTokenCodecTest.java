package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotIdentity;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.METRIC_CATALOG_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.METRIC_DEFINITION_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushDashboardTokenCodecTest {

    @Test
    void producesOpaqueDeterministicExpiryBoundTokenAndHashReference() {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 17);
        var codec = new PushDashboardTokenCodec(
                new PushQualityStorageProperties(
                        ".",
                        Base64.getEncoder().encodeToString(key)
                )
        );
        SnapshotIdentity identity = new SnapshotIdentity(
                UUID.randomUUID(),
                UUID.randomUUID(),
                7,
                Instant.parse("2026-07-28T12:00:00Z"),
                Instant.parse("2026-07-28T11:59:00Z"),
                "a".repeat(64),
                "b".repeat(64),
                METRIC_CATALOG_VERSION,
                METRIC_DEFINITION_VERSION
        );
        Instant expires = Instant.parse("2026-07-28T12:15:00.123Z");

        String first = codec.token(identity, expires);
        String second = codec.token(identity, expires);

        assertThat(first).isEqualTo(second).hasSize(54);
        assertThat(first)
                .doesNotContain(identity.projectId().toString())
                .doesNotContain(identity.runId().toString())
                .doesNotContain(identity.configFingerprint());
        assertThat(codec.hash(first)).matches("[0-9a-f]{64}");
        assertThat(codec.embeddedExpiry(first)).isEqualTo(expires);
        assertThat(codec.token(
                identity,
                expires.plusSeconds(1)
        )).isNotEqualTo(first);
        assertThatThrownBy(() -> codec.hash("not-a-token"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
