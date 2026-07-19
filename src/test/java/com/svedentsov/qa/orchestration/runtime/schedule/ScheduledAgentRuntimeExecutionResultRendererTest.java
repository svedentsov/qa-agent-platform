package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ScheduledAgentRuntimeExecutionResultRendererTest {

    @Test
    void rendersSuccessfulRuntimeResult() {
        UUID runId = UUID.randomUUID();
        JobExecutionResult result = ScheduledAgentRuntimeExecutionResultRenderer.fromRuntimeResult(
                startedAt(),
                job(42L),
                runId,
                new AgentRuntimeResult(
                        "Готово",
                        false,
                        List.of(new AgentRuntimeObservation("CALL_RAG", AgentRuntimeObservation.Status.SUCCESS, "OK", Map.of())),
                        List.of(Map.of("event", "agent_runtime_started")),
                        null,
                        java.util.List.of()
                ),
                Map.of("scheduledCatchupPolicy", "skip_late_duplicate_tick")
        );

        assertThat(result.success()).isTrue();
        assertThat(result.message()).isEqualTo("Готово");
        assertThat(result.failureType()).isNull();
        assertThat(result.data()).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) result.data();
        assertThat(data)
                .containsEntry("scheduledJobId", 42L)
                .containsEntry("runtimeRunId", runId.toString())
                .containsEntry("completed", true)
                .containsEntry("runtimeStatus", "COMPLETED")
                .containsEntry("observationCount", 1)
                .containsEntry("scheduledCatchupPolicy", "skip_late_duplicate_tick");
    }

    @Test
    void rendersIncompleteWhenRuntimeHasNoFinalAnswerOrIncompleteFlag() {
        JobExecutionResult emptyAnswer = ScheduledAgentRuntimeExecutionResultRenderer.fromRuntimeResult(
                startedAt(),
                job(43L),
                UUID.randomUUID(),
                new AgentRuntimeResult("", false, List.of(), List.of(),
                null,
                java.util.List.of()),
                Map.of()
        );
        JobExecutionResult incomplete = ScheduledAgentRuntimeExecutionResultRenderer.fromRuntimeResult(
                startedAt(),
                job(44L),
                UUID.randomUUID(),
                new AgentRuntimeResult("Резервный ответ", true, List.of(), List.of(),
                null,
                java.util.List.of()),
                Map.of()
        );

        assertThat(emptyAnswer.success()).isFalse();
        assertThat(emptyAnswer.failureType()).isEqualTo("AGENT_RUNTIME_INCOMPLETE");
        assertThat(emptyAnswer.message()).isEqualTo("Агентский режим завершился без полного планового результата.");
        assertThat(incomplete.success()).isFalse();
        assertThat(incomplete.failureType()).isEqualTo("AGENT_RUNTIME_INCOMPLETE");
    }

    @Test
    void rendersEmptyRuntimeResultAsFailure() {
        JobExecutionResult result = ScheduledAgentRuntimeExecutionResultRenderer.fromRuntimeResult(
                startedAt(),
                job(45L),
                UUID.randomUUID(),
                null,
                Map.of()
        );

        assertThat(result.success()).isFalse();
        assertThat(result.failureType()).isEqualTo("EMPTY_RUNTIME_RESULT");
        assertThat(result.message()).isEqualTo("Агентский режим не вернул результат.");
    }

    @Test
    void rendersSafetyBlockedResult() {
        UUID sessionId = UUID.randomUUID();
        ScheduledAgentSafetyProfile.SafetyDecision decision = ScheduledAgentSafetyProfile.SafetyDecision.blocked(
                "Заблокировано",
                ScheduledAgentSafetyProfile.FAILURE_TYPE,
                Map.of("rawPromptIncluded", false)
        );

        JobExecutionResult result = ScheduledAgentRuntimeExecutionResultRenderer.safetyBlocked(
                startedAt(),
                job(46L),
                UUID.randomUUID(),
                request(sessionId),
                decision,
                Map.of("scheduledCatchupPolicy", "skip_late_duplicate_tick")
        );

        assertThat(result.success()).isFalse();
        assertThat(result.message()).isEqualTo("Заблокировано");
        assertThat(result.failureType()).isEqualTo(ScheduledAgentSafetyProfile.FAILURE_TYPE);
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) result.data();
        assertThat(data)
                .containsEntry("scheduledSafetyBlocked", true)
                .containsEntry("rawPromptIncluded", false)
                .containsEntry("scheduledCatchupPolicy", "skip_late_duplicate_tick");
    }

    @Test
    void rendersPlainFailure() {
        JobExecutionResult result = ScheduledAgentRuntimeExecutionResultRenderer.failure(
                startedAt(),
                "Плановая задача агентского режима уже выполняется.",
                "DUPLICATE_RUN_LOCK"
        );

        assertThat(result.success()).isFalse();
        assertThat(result.message()).isEqualTo("Плановая задача агентского режима уже выполняется.");
        assertThat(result.failureType()).isEqualTo("DUPLICATE_RUN_LOCK");
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) result.data();
        assertThat(data).containsEntry("error", "Плановая задача агентского режима уже выполняется.");
    }

    @Test
    void redactsSecretsInScheduledResultMessagesAndData() {
        String secret = "TOKEN_SECRET_SCHEDULED_RESULT_20260630";
        JobExecutionResult runtimeResult = ScheduledAgentRuntimeExecutionResultRenderer.fromRuntimeResult(
                startedAt(),
                job(47L),
                UUID.randomUUID(),
                new AgentRuntimeResult(
                        "Done token=" + secret,
                        false,
                        List.of(new AgentRuntimeObservation(
                                "CALL_RAG",
                                AgentRuntimeObservation.Status.SUCCESS,
                                "Observation token=" + secret,
                                Map.of("authorization", "Bearer " + secret)
                        )),
                        List.of(Map.of(
                                "event", "agent_runtime_final_answer",
                                "details", Map.of(
                                        "content", "raw token=" + secret,
                                        "token", secret
                                )
                        )),
                        null,
                        java.util.List.of()
                ),
                Map.of("scheduledSecret", secret)
        );
        JobExecutionResult failure = ScheduledAgentRuntimeExecutionResultRenderer.failure(
                startedAt(),
                "Failure token=" + secret,
                "FAILED"
        );
        ScheduledAgentSafetyProfile.SafetyDecision decision = ScheduledAgentSafetyProfile.SafetyDecision.blocked(
                "Blocked token=" + secret,
                ScheduledAgentSafetyProfile.FAILURE_TYPE,
                Map.of("token", secret)
        );
        JobExecutionResult safetyBlocked = ScheduledAgentRuntimeExecutionResultRenderer.safetyBlocked(
                startedAt(),
                job(48L),
                UUID.randomUUID(),
                request(UUID.randomUUID()),
                decision,
                Map.of("scheduledSecret", secret)
        );

        assertThat(runtimeResult.message())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(runtimeResult.data().toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(failure.message())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(failure.data().toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(safetyBlocked.message())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(safetyBlocked.data().toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    private Instant startedAt() {
        return Instant.now().minusSeconds(1);
    }

    private ScheduledJob job(Long id) {
        ScheduledJob job = new ScheduledJob();
        job.setId(id);
        return job;
    }

    private UniversalRequest request(UUID sessionId) {
        return new UniversalRequest(
                "опасный запрос",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
    }
}
