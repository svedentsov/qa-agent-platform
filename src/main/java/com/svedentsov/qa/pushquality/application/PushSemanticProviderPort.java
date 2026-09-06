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
public interface PushSemanticProviderPort {

    Mono<String> execute(SecuredRequest request);

    /**
     * Stable server-owned provider identity used by durable telemetry.
     *
     * <p>An adapter that cannot prove its provider identity must return
     * {@code null} explicitly. Callers preserve that state as unavailable and
     * must not substitute a guessed provider.</p>
     */
    String providerName();

    /**
     * Immutable settings used by this concrete adapter, captured before execute.
     * Unknown/custom adapters return null explicitly; callers must not use live
     * configuration from another client to manufacture historical facts. No
     * provider I/O occurs here.
     */
    PushSemanticTransportSnapshot transportSnapshot();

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
