package com.svedentsov.qa.orchestration.runtime.admission;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;

/** PostgreSQL is the time authority; replica JVM clocks never arbitrate ownership. */
@Repository
class PostgresRuntimeAdmissionDatabaseClock implements RuntimeAdmissionDatabaseClock {

    private final DatabaseClient databaseClient;

    PostgresRuntimeAdmissionDatabaseClock(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    @Override
    public Mono<Instant> now() {
        return databaseClient.sql("SELECT clock_timestamp() AS db_now")
                .map((row, metadata) -> {
                    OffsetDateTime value = row.get("db_now", OffsetDateTime.class);
                    return Objects.requireNonNull(value, "database clock result").toInstant();
                })
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Database clock returned no value")));
    }
}
