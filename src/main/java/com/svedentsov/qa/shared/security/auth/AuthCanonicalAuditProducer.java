package com.svedentsov.qa.shared.security.auth;

import org.springframework.security.core.Authentication;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/**
 * Typed authentication-to-canonical-Audit boundary.
 *
 * <p>The contract intentionally does not accept login names, email addresses,
 * passwords, network addresses or User-Agent values. Authentication failures
 * therefore cannot accidentally persist attacker-controlled identity data.</p>
 */
public interface AuthCanonicalAuditProducer {

    Mono<Void> loginSucceeded(UUID attemptId, Instant occurredAt, Authentication authentication);

    Mono<Void> loginFailed(UUID attemptId, Instant occurredAt);

    Mono<Void> loginThrottled(UUID attemptId, Instant occurredAt);

    Mono<Void> reauthenticationSucceeded(
            UUID attemptId,
            Instant occurredAt,
            Authentication authentication
    );

    Mono<Void> reauthenticationFailed(UUID attemptId, Instant occurredAt);

    Mono<Void> reauthenticationThrottled(UUID attemptId, Instant occurredAt);

    Mono<Void> logoutCompleted(UUID operationId, Instant occurredAt, Authentication authentication);

    static AuthCanonicalAuditProducer failClosedUnconfigured() {
        return new AuthCanonicalAuditProducer() {
            private Mono<Void> failure() {
                return Mono.error(new IllegalStateException(
                        "Canonical authentication Audit producer is required for security events"
                ));
            }

            @Override
            public Mono<Void> loginSucceeded(
                    UUID attemptId,
                    Instant occurredAt,
                    Authentication authentication
            ) {
                return failure();
            }

            @Override
            public Mono<Void> loginFailed(UUID attemptId, Instant occurredAt) {
                return failure();
            }

            @Override
            public Mono<Void> loginThrottled(UUID attemptId, Instant occurredAt) {
                return failure();
            }

            @Override
            public Mono<Void> reauthenticationSucceeded(
                    UUID attemptId,
                    Instant occurredAt,
                    Authentication authentication
            ) {
                return failure();
            }

            @Override
            public Mono<Void> reauthenticationFailed(UUID attemptId, Instant occurredAt) {
                return failure();
            }

            @Override
            public Mono<Void> reauthenticationThrottled(UUID attemptId, Instant occurredAt) {
                return failure();
            }

            @Override
            public Mono<Void> logoutCompleted(
                    UUID operationId,
                    Instant occurredAt,
                    Authentication authentication
            ) {
                return failure();
            }
        };
    }
}
