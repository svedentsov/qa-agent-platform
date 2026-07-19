package com.svedentsov.qa.iam.security;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.util.Objects;
import java.util.UUID;

/**
 * Best-effort immediate revocation for long-lived connections on the current application instance.
 * Database stamp revalidation remains authoritative and covers missed or cross-instance events.
 */
@Component
public final class LocalAuthorizationRevocationBus {

    private final Sinks.Many<Revocation> revocations = Sinks.many().multicast().directBestEffort();

    public Mono<UUID> nextFor(UUID userId) {
        Objects.requireNonNull(userId, "userId");
        return revocations.asFlux()
                .filter(revocation -> revocation.allUsers() || userId.equals(revocation.userId()))
                .map(ignored -> userId)
                .next();
    }

    public void revokeUser(UUID userId) {
        emit(new Revocation(Objects.requireNonNull(userId, "userId"), false));
    }

    public void revokeAll() {
        emit(new Revocation(null, true));
    }

    private synchronized void emit(Revocation revocation) {
        // With no active long-lived subscribers the event is intentionally dropped. A later
        // request must authenticate again, while an already active stream is subscribed here.
        revocations.tryEmitNext(revocation);
    }

    private record Revocation(UUID userId, boolean allUsers) {
    }
}
