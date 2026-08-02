package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .QueueSnapshot;
import io.r2dbc.spi.Row;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

final class PostgresPushWorkerQueueSnapshotMapper {

    private PostgresPushWorkerQueueSnapshotMapper() {
    }

    static QueueSnapshot map(Row row) {
        return new QueueSnapshot(
                number(row.get("queue_depth")).longValue(),
                age(row.get("oldest_ready_age_seconds")),
                instant(row.get("observed_at"))
        );
    }

    private static Duration age(Object value) {
        BigDecimal seconds = value instanceof BigDecimal decimal
                ? decimal
                : BigDecimal.valueOf(number(value).doubleValue());
        long millis = seconds.max(BigDecimal.ZERO)
                .movePointRight(3)
                .longValue();
        return Duration.ofMillis(millis);
    }

    private static Number number(Object value) {
        if (value instanceof Number number) {
            return number;
        }
        return 0L;
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant();
        }
        if (value instanceof java.time.LocalDateTime local) {
            return local.toInstant(ZoneOffset.UTC);
        }
        throw new IllegalStateException("database queue time is missing");
    }
}
