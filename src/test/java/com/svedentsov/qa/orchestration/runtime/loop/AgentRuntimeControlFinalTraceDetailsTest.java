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

class AgentRuntimeControlFinalTraceDetailsTest {

    @Test
    void exportsTerminalControlTraceDetails() {
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.INTERRUPT,
                UUID.randomUUID(),
                null,
                "qa",
                "stop",
                Instant.parse("2026-06-29T10:15:30Z")
        );

        Map<String, Object> details = AgentRuntimeControlFinalTraceDetails.from("Готово", command).toMap();

        assertThat(details)
                .containsEntry("answerLength", "Готово".length())
                .containsEntry("controlCommand", AgentRuntimeControlCommandType.INTERRUPT.name());
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsControlCommandBeforeExportingTraceDetails() {
        Map<String, Object> details = new AgentRuntimeControlFinalTraceDetails(
                1,
                "INTERRUPT TOKEN_SECRET_CONTROL_FINAL_TRACE_20260630"
        ).toMap();

        assertThat(details.toString())
                .doesNotContain("TOKEN_SECRET_CONTROL_FINAL_TRACE_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details).containsEntry("answerLength", 1);
    }
}
