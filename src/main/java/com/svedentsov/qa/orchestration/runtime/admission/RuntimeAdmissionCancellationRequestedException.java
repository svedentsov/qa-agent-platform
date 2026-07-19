package com.svedentsov.qa.orchestration.runtime.admission;

import java.util.concurrent.CancellationException;

/** Signals that the durable owner observed a remote cancellation at its heartbeat boundary. */
public final class RuntimeAdmissionCancellationRequestedException extends CancellationException {

    public RuntimeAdmissionCancellationRequestedException() {
        super("Runtime admission cancellation was requested");
    }
}
