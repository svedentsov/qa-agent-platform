package com.svedentsov.qa.orchestration.runtime.source;

import java.util.Objects;
import java.util.UUID;

/**
 * Fail-closed result of resolving a source selected by the user.
 *
 * <p>The exception message and {@link #publicFailure()} are safe to return to a client. The
 * original code and source id are retained separately for audit logging and must not be copied
 * into a user-visible trace.</p>
 */
public final class SourceResolutionException extends RuntimeException {

    private final SourceFailureCode internalCode;
    private final SourceFailure publicFailure;
    private final UUID sourceId;

    public SourceResolutionException(SourceFailureCode internalCode, UUID sourceId) {
        this(internalCode, sourceId, null);
    }

    public SourceResolutionException(SourceFailureCode internalCode, UUID sourceId, Throwable cause) {
        this(SourceFailure.fromInternal(Objects.requireNonNull(internalCode, "internalCode")), internalCode, sourceId, cause);
    }

    private SourceResolutionException(
            SourceFailure publicFailure,
            SourceFailureCode internalCode,
            UUID sourceId,
            Throwable cause
    ) {
        super(publicFailure.message(), cause);
        this.internalCode = internalCode;
        this.publicFailure = publicFailure;
        this.sourceId = sourceId;
    }

    public SourceFailureCode internalCode() {
        return internalCode;
    }

    public SourceFailure publicFailure() {
        return publicFailure;
    }

    public UUID sourceId() {
        return sourceId;
    }

    public boolean retryable() {
        return publicFailure.retryable();
    }
}
