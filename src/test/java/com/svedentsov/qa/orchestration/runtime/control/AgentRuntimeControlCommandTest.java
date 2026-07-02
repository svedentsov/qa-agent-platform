package com.svedentsov.qa.orchestration.runtime.control;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeControlCommandTest {

    @Test
    void requiresTypeAndTaskOrSession() {
        assertThatThrownBy(() -> new AgentRuntimeControlCommand(null, UUID.randomUUID(), null, null, null, Instant.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("тип управляющей команды");

        assertThatThrownBy(() -> new AgentRuntimeControlCommand(AgentRuntimeControlCommandType.STATUS, null, null, null, null, Instant.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ID задачи или ID сессии");
    }

    @Test
    void classifiesStatusAndApprovalCommands() {
        AgentRuntimeControlCommand status = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.STATUS,
                UUID.randomUUID(),
                null,
                " user-1 ",
                " check ",
                null
        );
        AgentRuntimeControlCommand approve = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.APPROVE,
                UUID.randomUUID(),
                null,
                "approver",
                null,
                Instant.now()
        );

        assertThat(status.mutatesExecution()).isFalse();
        assertThat(status.actorUserId()).isEqualTo("user-1");
        assertThat(status.message()).isEqualTo("check");
        assertThat(status.requestedAt()).isNotNull();
        assertThat(approve.mutatesExecution()).isTrue();
        assertThat(approve.isApprovalDecision()).isTrue();
    }
}
