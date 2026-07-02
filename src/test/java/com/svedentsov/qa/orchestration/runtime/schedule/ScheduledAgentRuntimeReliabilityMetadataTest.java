package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduledAgentRuntimeReliabilityMetadataTest {

    @Test
    void exportsStableReliabilityMetadataContract() {
        UUID leaseRunId = UUID.randomUUID();
        UUID runtimeRunId = UUID.randomUUID();

        Map<String, Object> metadata = new ScheduledAgentRuntimeReliabilityMetadata(
                5_030L,
                true,
                Instant.parse("2026-06-29T10:00:00Z"),
                Instant.parse("2026-06-29T10:05:00Z"),
                leaseRunId,
                0L,
                "skip_late_duplicate_tick",
                ScheduledAgentRuntimeOutputRetention.redacted(7),
                runtimeRunId
        ).toMap();

        assertThat(metadata)
                .containsEntry("scheduledClaimTtlMs", 5_030L)
                .containsEntry("scheduledHeartbeatEnabled", true)
                .containsEntry("scheduledHeartbeatAt", "2026-06-29T10:00:00Z")
                .containsEntry("scheduledClaimExpiresAt", "2026-06-29T10:05:00Z")
                .containsEntry("scheduledDuplicateLockRunId", leaseRunId.toString())
                .containsEntry("scheduledCatchupGraceMs", 0L)
                .containsEntry("scheduledCatchupPolicy", "skip_late_duplicate_tick")
                .containsEntry("runtimeRunId", runtimeRunId.toString());
        assertThat(metadata.get("scheduledOutputRetention"))
                .isEqualTo(Map.of(
                        "retainRawOutput", false,
                        "pruneAfterDays", 7,
                        "trajectoryStorage", "redacted"
                ));
    }

    @Test
    void redactsReliabilityPolicyAndRetentionStorageBeforeExportingMap() {
        String secret = "TOKEN_SECRET_SCHEDULED_RELIABILITY_20260630";

        ScheduledAgentRuntimeOutputRetention retention = new ScheduledAgentRuntimeOutputRetention(
                false,
                7,
                "storage-" + secret
        );
        ScheduledAgentRuntimeReliabilityMetadata reliabilityMetadata = new ScheduledAgentRuntimeReliabilityMetadata(
                5_030L,
                true,
                Instant.parse("2026-06-29T10:00:00Z"),
                Instant.parse("2026-06-29T10:05:00Z"),
                UUID.randomUUID(),
                0L,
                "skip token=" + secret,
                retention,
                UUID.randomUUID()
        );

        assertThat(retention.trajectoryStorage())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
        assertThat(reliabilityMetadata.scheduledCatchupPolicy())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);

        Map<String, Object> metadata = reliabilityMetadata.toMap();

        assertThat(metadata.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @Test
    void exportsImmutableMetadataAndDefaultRetentionWhenRetentionIsMissing() {
        Map<String, Object> metadata = new ScheduledAgentRuntimeReliabilityMetadata(
                5_030L,
                true,
                null,
                null,
                null,
                0L,
                null,
                null,
                null
        ).toMap();

        assertThat(metadata)
                .containsEntry("scheduledHeartbeatAt", null)
                .containsEntry("scheduledClaimExpiresAt", null)
                .containsEntry("scheduledDuplicateLockRunId", null)
                .containsEntry("scheduledCatchupPolicy", null)
                .containsEntry("runtimeRunId", null);
        assertThat(metadata.get("scheduledOutputRetention"))
                .isEqualTo(Map.of(
                        "retainRawOutput", false,
                        "pruneAfterDays", 0,
                        "trajectoryStorage", "redacted"
                ));
        assertThatThrownBy(() -> metadata.put("later", true))
                .isInstanceOf(UnsupportedOperationException.class);

        @SuppressWarnings("unchecked")
        Map<String, Object> retention = (Map<String, Object>) metadata.get("scheduledOutputRetention");
        assertThatThrownBy(() -> retention.put("later", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
