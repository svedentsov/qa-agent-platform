package com.svedentsov.qa.audit.application;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IamAuditBackfillPropertiesTest {

    private static final Instant UPPER_OCCURRED_AT = Instant.parse("2026-07-17T08:00:00Z");
    private static final UUID UPPER_EVENT_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000921");

    @Test
    void oneShotCommandRequiresSeparateAggregateAndRestrictedOutputs() {
        IamAuditBackfillProperties properties = new IamAuditBackfillProperties();

        assertThatThrownBy(properties::request)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("report-output-path and checkpoint-output-path");

        properties.setReportOutputPath(Path.of("build/backfill.json"));
        properties.setCheckpointOutputPath(Path.of("build/backfill.json"));
        assertThatThrownBy(properties::request)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must be different");
    }

    @Test
    void mutatingRunRequiresExplicitFrozenSnapshot() {
        IamAuditBackfillProperties properties = outputs();
        properties.setDryRun(false);

        assertThatThrownBy(properties::request)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("explicit snapshot upper bound");

        properties.setSnapshotUpperOccurredAt(UPPER_OCCURRED_AT);
        properties.setSnapshotUpperEventId(UPPER_EVENT_ID);
        IamAuditBackfillRequest request = properties.request();
        assertThat(request.dryRun()).isFalse();
        assertThat(request.checkpoint().upperBound())
                .isEqualTo(new IamAuditBackfillPosition(UPPER_OCCURRED_AT, UPPER_EVENT_ID));
    }

    private IamAuditBackfillProperties outputs() {
        IamAuditBackfillProperties properties = new IamAuditBackfillProperties();
        properties.setReportOutputPath(Path.of("build/reports/audit/backfill.json"));
        properties.setCheckpointOutputPath(Path.of("build/restricted/audit/backfill.json"));
        return properties;
    }
}
