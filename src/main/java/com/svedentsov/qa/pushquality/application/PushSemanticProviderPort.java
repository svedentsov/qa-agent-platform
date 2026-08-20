package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import reactor.core.publisher.Mono;

import java.util.Objects;

/**
 * Raw, single-response provider boundary for one secured semantic task.
 *
 * <p>The raw envelope must be consumed immediately by
 * {@link PushSemanticProviderResponseGuard}; it is never a domain result and
 * must not be logged or persisted.</p>
 */
@FunctionalInterface
public interface PushSemanticProviderPort {

    Mono<String> execute(SecuredRequest request);

    /**
     * Stable server-owned provider identity used by durable telemetry.
     *
     * <p>A null value means that the adapter cannot prove its provider
     * identity. Callers must preserve that state as unavailable and must not
     * substitute a guessed provider.</p>
     */
    default String providerName() {
        return null;
    }

    enum Failure {
        UNAVAILABLE,
        TIMEOUT,
        RESPONSE_TOO_LARGE,
        HTTP_ERROR
    }

    final class ProviderCallException extends RuntimeException {

        private final Failure failure;

        public ProviderCallException(
            Failure failure,
            Throwable cause
        ) {
            super("semantic provider call failed: "
                    + Objects.requireNonNull(failure, "failure").name(),
                cause);
            this.failure = failure;
        }

        public Failure failure() {
            return failure;
        }
    }
}
