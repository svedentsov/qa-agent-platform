package com.svedentsov.qa.orchestration.runtime.contextpacket;

import java.util.Objects;

public final class AgentContextPacketException extends RuntimeException {

    private final AgentContextPacketFailureCode failureCode;

    public AgentContextPacketException(AgentContextPacketFailureCode failureCode, String message) {
        this(failureCode, message, null);
    }

    public AgentContextPacketException(
            AgentContextPacketFailureCode failureCode,
            String message,
            Throwable cause
    ) {
        super(message, cause);
        this.failureCode = Objects.requireNonNull(failureCode, "failureCode");
    }

    public AgentContextPacketFailureCode failureCode() {
        return failureCode;
    }
}
