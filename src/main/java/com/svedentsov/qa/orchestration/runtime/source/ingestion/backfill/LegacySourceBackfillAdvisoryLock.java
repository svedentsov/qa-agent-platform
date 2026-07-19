package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** Holds a PostgreSQL session advisory lock on one dedicated connection for the whole run. */
@Service
@RequiredArgsConstructor
@Slf4j
public class LegacySourceBackfillAdvisoryLock {

    private final ConnectionFactory connectionFactory;

    public <T> Mono<T> withLock(long lockKey, Supplier<? extends Mono<T>> operation) {
        Objects.requireNonNull(operation, "operation");
        return Mono.defer(() -> {
            AtomicBoolean acquired = new AtomicBoolean(false);
            return Mono.usingWhen(
                    Mono.from(connectionFactory.create()),
                    connection -> queryBoolean(
                                    connection,
                                    "SELECT pg_try_advisory_lock(" + lockKey + ")"
                            )
                            .switchIfEmpty(Mono.error(new IllegalStateException(
                                    "PostgreSQL advisory lock query returned no row"
                            )))
                            .flatMap(locked -> {
                                acquired.set(locked);
                                return locked ? Mono.defer(operation) : Mono.empty();
                            }),
                    connection -> releaseAndClose(connection, lockKey, acquired.get()),
                    (connection, error) -> releaseAndClose(connection, lockKey, acquired.get()),
                    connection -> releaseAndClose(connection, lockKey, acquired.get())
            );
        });
    }

    private Mono<Void> releaseAndClose(Connection connection, long lockKey, boolean acquired) {
        Mono<Void> release = acquired
                ? queryBoolean(
                        connection,
                        "SELECT pg_advisory_unlock(" + lockKey + ")"
                ).doOnNext(unlocked -> {
                    if (!unlocked) {
                        log.warn("Legacy source backfill advisory lock was not owned during release");
                    }
                }).then()
                : Mono.empty();
        return release
                .onErrorResume(error -> {
                    log.warn(
                            "Could not release legacy source backfill advisory lock: {}",
                            AgentRuntimeLogSanitizer.errorSummary(error)
                    );
                    return Mono.empty();
                })
                .then(close(connection));
    }

    private Mono<Boolean> queryBoolean(Connection connection, String sql) {
        return Mono.from(connection.createStatement(sql).execute())
                .flatMap(result -> Mono.from(result.map((row, metadata) ->
                        Boolean.TRUE.equals(row.get(0, Boolean.class))
                )));
    }

    private Mono<Void> close(Connection connection) {
        return Mono.from(connection.close()).onErrorResume(error -> {
            log.warn(
                    "Could not close legacy source backfill lock connection: {}",
                    AgentRuntimeLogSanitizer.errorSummary(error)
            );
            return Mono.empty();
        });
    }
}
