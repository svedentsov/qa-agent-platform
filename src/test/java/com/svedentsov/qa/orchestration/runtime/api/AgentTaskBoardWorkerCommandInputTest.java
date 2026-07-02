package com.svedentsov.qa.orchestration.runtime.api;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentTaskBoardWorkerCommandInputTest {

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
}
