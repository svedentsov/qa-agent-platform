package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.assistant.contract.AssistantError;

import java.util.Map;
import java.util.Objects;

/**
 * Public failure envelope plus restricted, already-redacted operator diagnostics.
 *
 * <p>The public error is projected to SSE. Technical diagnostics are written only to the
 * restricted assistant event journal column and must never be copied into a public envelope.</p>
 */
public record AssistantFailureDetails(
        AssistantError publicError,
        Map<String, Object> technicalDiagnostics
) {

    public AssistantFailureDetails {
        publicError = Objects.requireNonNull(publicError, "publicError");
        technicalDiagnostics = ConversationContractSupport.immutableMap(
                technicalDiagnostics,
                "technicalDiagnostics"
        );
    }
}
