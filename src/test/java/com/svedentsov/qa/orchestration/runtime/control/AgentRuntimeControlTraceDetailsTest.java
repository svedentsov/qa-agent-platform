package com.svedentsov.qa.orchestration.runtime.control;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeControlTraceDetailsTest {

    @Test
    void terminalDetailsKeepExistingTraceContractWithoutMutationFlag() {
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.INTERRUPT,
                taskId,
                sessionId,
                "qa",
                "stop now",
                Instant.parse("2026-06-30T10:15:30Z")
        );

        Map<String, Object> details = AgentRuntimeControlTraceDetails.terminal(command, "CANCELLED").toMap();

        assertThat(details)
                .containsEntry("status", "CANCELLED")
                .containsEntry("controlCommand", "INTERRUPT")
                .containsEntry("taskId", taskId.toString())
                .containsEntry("sessionId", sessionId.toString())
                .containsEntry("actorUserId", "qa")
                .containsEntry("messageLength", 8)
                .containsEntry("requestedAt", "2026-06-30T10:15:30Z")
                .doesNotContainKey("mutatesExecution");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void statusDetailsAddNonMutatingMarker() {
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.STATUS,
                UUID.randomUUID(),
                null,
                null,
                null,
                Instant.parse("2026-06-30T10:15:30Z")
        );

        Map<String, Object> details = AgentRuntimeControlTraceDetails.status(command, "RUNNING").toMap();

        assertThat(details)
                .containsEntry("controlCommand", "STATUS")
                .containsEntry("status", "RUNNING")
                .containsEntry("sessionId", "")
                .containsEntry("actorUserId", "")
                .containsEntry("messageLength", 0)
                .containsEntry("mutatesExecution", false);
    }

    @Test
    void redactsControlTraceTextWithoutStoringRawMessage() {
        String secret = "TOKEN_SECRET_CONTROL_TRACE_20260630";
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.STATUS,
                UUID.randomUUID(),
                null,
                "qa token=" + secret,
                "message token=" + secret,
                Instant.parse("2026-06-30T10:15:30Z")
        );

        Map<String, Object> details = AgentRuntimeControlTraceDetails
                .status(command, "RUNNING token=" + secret)
                .toMap();

        assertThat(details.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
        assertThat(details)
                .doesNotContainKey("message")
                .containsEntry("messageLength", ("message token=" + secret).length());
    }
}
