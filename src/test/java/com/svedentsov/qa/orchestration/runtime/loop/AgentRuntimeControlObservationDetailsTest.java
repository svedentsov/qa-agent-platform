package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlCommand;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlCommandType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeControlObservationDetailsTest {

    @Test
    void exportsControlCommandDetailsWithEmptyNullFallbacks() {
        UUID taskId = UUID.randomUUID();
        Instant requestedAt = Instant.parse("2026-06-29T10:15:30Z");
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.STEER,
                taskId,
                null,
                null,
                "Продолжай без внешних провайдеров",
                requestedAt
        );

        Map<String, Object> details = new AgentRuntimeControlObservationDetails(command).toMap();

        assertThat(details)
                .containsEntry("type", AgentRuntimeControlCommandType.STEER.name())
                .containsEntry("actorUserId", "")
                .containsEntry("requestedAt", requestedAt.toString())
                .containsEntry("taskId", taskId.toString())
                .containsEntry("sessionId", "")
                .containsEntry("messageLength", "Продолжай без внешних провайдеров".length());
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsActorUserIdBeforeExportingObservationDetails() {
        UUID sessionId = UUID.randomUUID();
        Instant requestedAt = Instant.parse("2026-06-29T10:15:30Z");
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.STATUS,
                null,
                sessionId,
                "qa TOKEN_SECRET_CONTROL_OBSERVATION_20260630",
                "status",
                requestedAt
        );

        Map<String, Object> details = new AgentRuntimeControlObservationDetails(command).toMap();

        assertThat(details.toString())
                .doesNotContain("TOKEN_SECRET_CONTROL_OBSERVATION_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details)
                .containsEntry("type", AgentRuntimeControlCommandType.STATUS.name())
                .containsEntry("sessionId", sessionId.toString())
                .containsEntry("messageLength", "status".length());
    }
}
