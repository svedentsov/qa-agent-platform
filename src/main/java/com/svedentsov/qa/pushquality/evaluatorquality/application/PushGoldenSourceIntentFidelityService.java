package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushGoldenSourceIntentFidelityRepository;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;

/**
 * Application gate for human source-intent decisions.  It has no model or
 * oracle dependency and fails closed when PostgreSQL does not prove the gate.
 */
@Service
public final class PushGoldenSourceIntentFidelityService {
    private final PushGoldenSourceIntentFidelityPort port;

    public PushGoldenSourceIntentFidelityService(
        PushGoldenSourceIntentFidelityPort port
    ) {
        this.port = Objects.requireNonNull(port, "port");
    }

    /**
     * The native readiness coordinator is also constructed directly by the
     * server-owned worker fixtures.  The worker always supplies the platform's
     * R2DBC transaction manager, so this creates the same PostgreSQL port
     * without adding a compatibility constructor or a bypass branch.
     */
    public static PushGoldenSourceIntentFidelityService from(
        ReactiveTransactionManager manager
    ) {
        if (!(Objects.requireNonNull(manager, "manager")
            instanceof R2dbcTransactionManager r2dbc)) {
            throw new IllegalStateException(
                "Source-intent fidelity requires the platform R2DBC transaction manager"
            );
        }
        return new PushGoldenSourceIntentFidelityService(
            new PostgresPushGoldenSourceIntentFidelityRepository(
                DatabaseClient.create(r2dbc.getConnectionFactory()), r2dbc
            )
        );
    }

    public Mono<Void> require(PushGoldenSourceIntentFidelity.Scope scope) {
        return port.check(scope)
            .switchIfEmpty(Mono.just(new PushGoldenSourceIntentFidelity.Assessment(false)))
            .flatMap(result -> result.passed()
                ? Mono.empty()
                : Mono.error(notReached()));
    }

    public Mono<Void> record(
        PushGoldenSourceIntentFidelity.Observation observation
    ) {
        return port.record(observation);
    }

    public Mono<PushGoldenSourceIntentFidelity.ReviewerRole>
        findActiveLocalHumanReviewerRole(
            PushGoldenSourceIntentFidelity.Scope scope,
            UUID observerUserId
        ) {
        return port.findActiveLocalHumanReviewerRole(scope, observerUserId);
    }

    public static PushQualityFailure notReached() {
        return new PushQualityFailure(CONFLICT, PushGoldenSourceIntentFidelity.FAILURE_CODE);
    }
}
