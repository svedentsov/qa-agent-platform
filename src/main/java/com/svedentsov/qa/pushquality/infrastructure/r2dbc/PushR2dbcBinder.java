package com.svedentsov.qa.pushquality.infrastructure.r2dbc;

import org.springframework.r2dbc.core.DatabaseClient;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

/** Typed bind operations used by Push Quality PostgreSQL adapters. */
public final class PushR2dbcBinder {

    private PushR2dbcBinder() {
    }

    public static OffsetDateTime timestamp(Instant value) {
        return Objects.requireNonNull(value, "timestamp")
                .atOffset(ZoneOffset.UTC);
    }

    public static DatabaseClient.GenericExecuteSpec nullableText(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            String value
    ) {
        return value == null
                ? spec.bindNull(name, String.class)
                : spec.bind(name, value);
    }

    public static DatabaseClient.GenericExecuteSpec nullableUuid(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            UUID value
    ) {
        return value == null
                ? spec.bindNull(name, UUID.class)
                : spec.bind(name, value);
    }
}
