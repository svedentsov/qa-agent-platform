package com.svedentsov.qa.orchestration.runtime.admission;

/** Explicit fail-closed signal after the bounded heartbeat retry window is exhausted. */
public final class RuntimeAdmissionHeartbeatException extends RuntimeException {

    public RuntimeAdmissionHeartbeatException(Throwable cause) {
        super("Runtime admission heartbeat retry window was exhausted", cause);
    }
}
