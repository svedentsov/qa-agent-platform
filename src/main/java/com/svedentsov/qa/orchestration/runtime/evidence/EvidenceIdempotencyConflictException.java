package com.svedentsov.qa.orchestration.runtime.evidence;

/** Stable failure for reuse of an evidence fact key with a different immutable payload. */
public final class EvidenceIdempotencyConflictException extends IllegalStateException {

    public static final String CODE = "EVIDENCE_IDEMPOTENCY_CONFLICT";

    public EvidenceIdempotencyConflictException() {
        super(CODE);
    }
}
