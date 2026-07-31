package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application
        .PushProjectOperationalObservationPort;
import com.svedentsov.qa.pushquality.domain
        .PushProjectOperationalObservation;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Append-only storage for project operational observations.
 */
@Repository
public class PostgresPushProjectOperationalObservationAdapter
        implements PushProjectOperationalObservationPort {

    private static final int MAX_PURGE_BATCH = 5_000;

    private final DatabaseClient database;
    private final Clock clock;

    public PostgresPushProjectOperationalObservationAdapter(
            DatabaseClient database,
            Clock clock
    ) {
        this.database = database;
        this.clock = clock;
    }

    @Override
    public Mono<Void> record(
            UUID projectId,
            PushProjectOperationalObservation observation
    ) {
        OffsetDateTime occurredAt = clock.instant()
                .atOffset(ZoneOffset.UTC);
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                        INSERT INTO push_project_operational_observations (
                            id,
                            project_id,
                            kind,
                            status,
                            category,
                            duration_millis,
                            occurred_at,
                            expires_at
                        )
                        VALUES (
                            :id,
                            :projectId,
                            :kind,
                            :status,
                            :category,
                            :durationMillis,
                            :occurredAt,
                            :expiresAt
                        )
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", projectId)
                .bind("kind", observation.kind().name())
                .bind("occurredAt", occurredAt)
                .bind(
                        "expiresAt",
                        occurredAt.plus(
                                PushProjectOperationalObservation.RETENTION
                        )
                );
        insert = bindNullable(
                insert,
                "status",
                observation.status(),
                String.class
        );
        insert = bindNullable(
                insert,
                "category",
                observation.category(),
                String.class
        );
        insert = bindNullable(
                insert,
                "durationMillis",
                observation.durationMillis(),
                Long.class
        );
        return insert.fetch().rowsUpdated().then();
    }

    @Override
    public Mono<Integer> purgeExpired(int limit) {
        if (limit < 1 || limit > MAX_PURGE_BATCH) {
            return Mono.error(new IllegalArgumentException(
                    "Operational observation purge limit must be 1..5000"
            ));
        }
        return database.sql("""
                        WITH candidates AS (
                            SELECT id
                              FROM push_project_operational_observations
                             WHERE expires_at <= statement_timestamp()
                             ORDER BY expires_at, id
                             LIMIT :limit
                             FOR UPDATE SKIP LOCKED
                        )
                        DELETE
                          FROM push_project_operational_observations target
                         USING candidates
                         WHERE target.id = candidates.id
                        """)
                .bind("limit", limit)
                .fetch()
                .rowsUpdated()
                .map(Math::toIntExact);
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null
                ? spec.bindNull(name, type)
                : spec.bind(name, value);
    }
}
