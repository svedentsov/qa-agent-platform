package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticLlmRequestSecurityGuard.SecuredRequest;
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
