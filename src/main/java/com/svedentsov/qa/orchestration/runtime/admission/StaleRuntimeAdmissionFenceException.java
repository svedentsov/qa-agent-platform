package com.svedentsov.qa.orchestration.runtime.admission;

/** Returned when an owner mutation presents an expired or superseded token/generation. */
public final class StaleRuntimeAdmissionFenceException extends RuntimeException {
    public StaleRuntimeAdmissionFenceException() {
        super("Runtime admission lease is expired or owned by a newer fence");
    }
}
