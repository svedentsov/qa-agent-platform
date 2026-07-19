package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import reactor.util.context.Context;

import java.time.Duration;
import java.util.Map;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskBoardWorkerCommandInputTest {

    @Test
    void trustedWorkerIdentityOverridesClientWorkerId() {
        AgentTaskBoardWorkerCommandInput input = AgentTaskBoardWorkerCommandInput.from(
                new AgentTaskBoardApiDtos.WorkerCommand("spoofed-worker", 30L, "", Map.of())
        );
        RequestIdentity identity = RequestIdentity.authenticated(
                "worker-service", "worker-service-id", List.of(), List.of("ORCHESTRATION_WORKER"), List.of(), List.of()
        );

        assertThat(input.workerId(Context.of(RequestIdentity.CONTEXT_KEY, identity)))
                .isEqualTo("worker-service-id");
    }

    @Test
    void usesDefaultsWhenCommandIsMissing() {
        AgentTaskBoardWorkerCommandInput input = AgentTaskBoardWorkerCommandInput.from(null);

        assertThat(input.workerId()).isEqualTo("исполнитель-агентского-режима");
        assertThat(input.leaseTtl()).isEqualTo(Duration.ofMinutes(5));
        assertThat(input.reasonOr("Причина по умолчанию")).isEqualTo("Причина по умолчанию");
        assertThat(input.resultPayload("Готово"))
                .containsOnlyKeys("message")
                .containsEntry("message", "Готово");
    }

    @Test
    void keepsExplicitWorkerCommandValuesAndClampsLeaseTtl() {
        AgentTaskBoardWorkerCommandInput input = AgentTaskBoardWorkerCommandInput.from(
                new AgentTaskBoardApiDtos.WorkerCommand(
                        "worker-42",
                        90_000L,
                        "Ошибка обработки",
                        Map.of("attempt", 3)
                )
        );

        assertThat(input.workerId()).isEqualTo("worker-42");
        assertThat(input.leaseTtl()).isEqualTo(Duration.ofSeconds(86_400));
        assertThat(input.reasonOr("Причина по умолчанию")).isEqualTo("Ошибка обработки");
        assertThat(input.resultPayload("Готово")).containsEntry("attempt", 3);
    }

    @Test
    void redactsSecretsInWorkerIdentityAndReasonAtApiBoundary() {
        AgentTaskBoardWorkerCommandInput input = AgentTaskBoardWorkerCommandInput.from(
                new AgentTaskBoardApiDtos.WorkerCommand(
                        "worker token=TOKEN_SECRET_WORKER_INPUT_20260630",
                        30L,
                        "failure authorization=Bearer TOKEN_SECRET_WORKER_REASON_20260630",
                        Map.of()
                )
        );

        assertThat(input.workerId())
                .contains("[скрыто]")
                .doesNotContain("TOKEN_SECRET_WORKER_INPUT_20260630");
        assertThat(input.reasonOr("Причина по умолчанию"))
                .contains("[скрыто]")
                .doesNotContain("TOKEN_SECRET_WORKER_REASON_20260630");
    }

    @Test
    void fallsBackWhenBlankWorkerOrInvalidLeaseTtlIsProvided() {
        AgentTaskBoardWorkerCommandInput input = AgentTaskBoardWorkerCommandInput.from(
                new AgentTaskBoardApiDtos.WorkerCommand(" ", 0L, " ", Map.of())
        );

        assertThat(input.workerId()).isEqualTo("исполнитель-агентского-режима");
        assertThat(input.leaseTtl()).isEqualTo(Duration.ofMinutes(5));
        assertThat(input.reasonOr("Причина по умолчанию")).isEqualTo("Причина по умолчанию");
    }

    @Test
    void requiresPositiveFencingTokenForWorkerMutation() {
        assertThatThrownBy(() -> AgentTaskBoardWorkerCommandInput.from(null).fencingToken())
                .hasMessageContaining("fencingToken");
        assertThat(AgentTaskBoardWorkerCommandInput.from(
                new AgentTaskBoardApiDtos.WorkerCommand("worker", 30L, "", Map.of(), 12L)
        ).fencingToken()).isEqualTo(12L);
    }
}
