package com.svedentsov.qa.orchestration.runtime.delegation;

import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;

/** Shared multi-replica clock sourced from the lease database. */
@Component
public class DelegationDatabaseClock {

    private final DatabaseClient databaseClient;

    public DelegationDatabaseClock(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    public Mono<Instant> now() {
        return databaseClient.sql("SELECT clock_timestamp() AS database_now")
                .map((Row row, io.r2dbc.spi.RowMetadata ignored) ->
                        row.get("database_now", OffsetDateTime.class).toInstant())
                .one();
    }
}
