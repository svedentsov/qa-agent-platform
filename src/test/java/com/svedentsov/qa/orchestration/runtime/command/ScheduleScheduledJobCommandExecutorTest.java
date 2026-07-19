package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.schedule.dto.UpdateScheduledJobRequest;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.service.ScheduleService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Map;
import java.util.LinkedHashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ScheduleScheduledJobCommandExecutorTest {

    @Test
    void supportsOnlyExactScheduleJobMutationCommandsAndValidatesIdentifiers() {
        ScheduleScheduledJobCommandExecutor executor = new ScheduleScheduledJobCommandExecutor(
                mock(ScheduleService.class));

        assertThat(executor.supports(null)).isFalse();
        assertThat(executor.supports(command(DeterministicCommandIntent.UPDATE_FIELD,
                "name", "new"))).isTrue();
        assertThat(executor.supports(command(DeterministicCommandIntent.DISABLE, "", ""))).isTrue();
        assertThat(executor.supports(command(DeterministicCommandIntent.DELETE, "", ""))).isTrue();
        assertThat(executor.supports(new DeterministicCommandExtraction(
                DeterministicCommandDomain.TMS, DeterministicCommandIntent.UPDATE_FIELD,
                "scheduledJob", "42", "name", "new", DeterministicCommandRisk.HIGH,
                true, 1, "test", "test", Map.of()))).isFalse();
        assertThat(executor.supports(new DeterministicCommandExtraction(
                DeterministicCommandDomain.SCHEDULE, DeterministicCommandIntent.UPDATE_FIELD,
                "other", "42", "name", "new", DeterministicCommandRisk.HIGH,
                true, 1, "test", "test", Map.of()))).isFalse();

        DeterministicCommandExtraction blankId = command(
                DeterministicCommandIntent.DISABLE, "", "").withTargetId("");
        DeterministicCommandExtraction badId = command(
                DeterministicCommandIntent.DISABLE, "", "").withTargetId("not-a-number");
        assertThat(executor.validate(new DeterministicCommandExecutionRequest(blankId)).message())
                .contains("id is required");
        assertThat(executor.validate(new DeterministicCommandExecutionRequest(badId)).message())
                .contains("must be a number");
    }

    @Test
    void validatesAndExecutesEverySupportedUpdateField() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("name", "New Nightly");
        values.put("description", "new description");
        values.put("triggerType", "interval");
        values.put("cronExpression", "*/10 * * * *");
        values.put("intervalMs", "1_000");
        values.put("executeAt", "2026-07-15T10:00:00Z");
        values.put("timeZone", "UTC");
        values.put("handlerClass", "example.Handler");
        values.put("parameters", "{\"safe\":true}");
        values.put("executionMode", "agent");
        values.put("deterministicHandlerClass", "example.Deterministic");
        values.put("deterministicParameters", "{}");
        values.put("gateHandlerClass", "example.Gate");
        values.put("gateParameters", "{}");
        values.put("maxRetries", "3");
        values.put("timeoutMs", "30_000");
        values.put("enabled", "yes");
        values.put("projectId", "10000000-0000-0000-0000-000000000001");
        values.put("pipelineName", "qa-pipeline");
        values.put("targetType", "pipeline");
        values.put("targetName", "regression");
        values.put("mappingLevel", "warn");
        values.put("owner", "qa-team");
        values.put("parameterSchemaId", "schema-v1");
        values.put("retryStrategy", "exponential");
        values.put("retryInitialDelayMs", "500");
        values.put("retryMultiplier", "1,5");
        values.put("retryMaxDelayMs", "60_000");
        values.put("retryDelaySequence", "500,1000,2000");

        for (Map.Entry<String, String> entry : values.entrySet()) {
            ScheduleService service = mock(ScheduleService.class);
            ScheduleScheduledJobCommandExecutor executor =
                    new ScheduleScheduledJobCommandExecutor(service);
            ScheduledJob value = populatedJob();
            when(service.findJobById(42L)).thenReturn(Mono.just(value));
            when(service.updateJob(eq(42L), any(UpdateScheduledJobRequest.class)))
                    .thenReturn(Mono.just(value));
            DeterministicCommandExecutionRequest request = new DeterministicCommandExecutionRequest(
                    command(DeterministicCommandIntent.UPDATE_FIELD, entry.getKey(), entry.getValue()));

            assertThat(executor.validate(request).valid()).as(entry.getKey()).isTrue();
            StepVerifier.create(executor.execute(request))
                    .assertNext(result -> {
                        assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                        assertThat(result.details()).containsEntry("field", entry.getKey());
                    })
                    .verifyComplete();
        }
    }

    @Test
    void rejectsInvalidTypedValuesAndReportsMissingJobsForEveryAction() {
        ScheduleScheduledJobCommandExecutor executor = new ScheduleScheduledJobCommandExecutor(
                mock(ScheduleService.class));
        Map<String, String> invalid = Map.of(
                "name", " ",
                "intervalMs", "many",
                "retryMultiplier", "many",
                "enabled", "perhaps",
                "executionMode", "unknown",
                "triggerType", "unknown"
        );
        invalid.forEach((field, value) -> assertThat(executor.validate(
                new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.UPDATE_FIELD, field, value))).valid())
                .as(field).isFalse());

        for (DeterministicCommandIntent intent : List.of(
                DeterministicCommandIntent.UPDATE_FIELD,
                DeterministicCommandIntent.DISABLE,
                DeterministicCommandIntent.DELETE)) {
            ScheduleService missing = mock(ScheduleService.class);
            when(missing.findJobById(42L)).thenReturn(Mono.empty());
            ScheduleScheduledJobCommandExecutor missingExecutor =
                    new ScheduleScheduledJobCommandExecutor(missing);
            DeterministicCommandExtraction command = command(intent,
                    intent == DeterministicCommandIntent.UPDATE_FIELD ? "name" : "",
                    intent == DeterministicCommandIntent.UPDATE_FIELD ? "new" : "");
            StepVerifier.create(missingExecutor.execute(new DeterministicCommandExecutionRequest(command)))
                    .expectErrorMessage("Scheduled job not found: 42")
                    .verify();
        }
    }

    @Test
    void deleteSnapshotOmitsAbsentOptionalFields() {
        ScheduleService service = mock(ScheduleService.class);
        ScheduleScheduledJobCommandExecutor executor = new ScheduleScheduledJobCommandExecutor(service);
        ScheduledJob existing = job(42L, null, false);
        existing.setTriggerType(null);
        when(service.findJobById(42L)).thenReturn(Mono.just(existing));
        when(service.deleteJob(42L)).thenReturn(Mono.empty());

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.DELETE, "", ""))))
                .assertNext(result -> {
                    Map<?, ?> snapshot = (Map<?, ?>) result.oldValue();
                    assertThat(snapshot).hasSize(2);
                    assertThat(snapshot.get("id")).isEqualTo(42L);
                    assertThat(snapshot.get("enabled")).isEqualTo(false);
                })
                .verifyComplete();
    }

    @Test
    void updatesSingleFieldThroughScheduleServiceDto() {
        ScheduleService scheduleService = mock(ScheduleService.class);
        ScheduleScheduledJobCommandExecutor executor = new ScheduleScheduledJobCommandExecutor(scheduleService);
        ScheduledJob existing = job(42L, "Nightly", true);
        existing.setCronExpression("0 0 * * * *");
        ScheduledJob updated = job(42L, "Nightly", true);
        updated.setCronExpression("*/5 * * * *");

        when(scheduleService.findJobById(42L)).thenReturn(Mono.just(existing));
        when(scheduleService.updateJob(eq(42L), any(UpdateScheduledJobRequest.class))).thenReturn(Mono.just(updated));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "cron",
                        "*/5 * * * *"
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo("0 0 * * * *");
                    assertThat(result.newValue()).isEqualTo("*/5 * * * *");
                    assertThat(result.details()).containsEntry("field", "cronExpression");
                })
                .verifyComplete();

        ArgumentCaptor<UpdateScheduledJobRequest> requestCaptor = ArgumentCaptor.forClass(UpdateScheduledJobRequest.class);
        verify(scheduleService).updateJob(eq(42L), requestCaptor.capture());
        assertThat(requestCaptor.getValue().cronExpression()).isEqualTo("*/5 * * * *");
        assertThat(requestCaptor.getValue().name()).isNull();
    }

    @Test
    void disablesScheduledJobThroughScheduleService() {
        ScheduleService scheduleService = mock(ScheduleService.class);
        ScheduleScheduledJobCommandExecutor executor = new ScheduleScheduledJobCommandExecutor(scheduleService);
        ScheduledJob existing = job(42L, "Nightly", true);
        ScheduledJob updated = job(42L, "Nightly", false);

        when(scheduleService.findJobById(42L)).thenReturn(Mono.just(existing));
        when(scheduleService.disableJob(42L)).thenReturn(Mono.just(updated));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.DISABLE,
                        "",
                        ""
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo(true);
                    assertThat(result.newValue()).isEqualTo(false);
                    assertThat(result.details()).containsEntry("action", "disable");
                })
                .verifyComplete();

        verify(scheduleService).disableJob(42L);
    }

    @Test
    void deletesScheduledJobThroughScheduleService() {
        ScheduleService scheduleService = mock(ScheduleService.class);
        ScheduleScheduledJobCommandExecutor executor = new ScheduleScheduledJobCommandExecutor(scheduleService);
        ScheduledJob existing = job(42L, "Nightly", true);

        when(scheduleService.findJobById(42L)).thenReturn(Mono.just(existing));
        when(scheduleService.deleteJob(42L)).thenReturn(Mono.empty());

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.DELETE,
                        "",
                        ""
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.newValue()).isNull();
                    assertThat(result.oldValue()).isInstanceOf(Map.class);
                    assertThat(result.details()).containsEntry("action", "delete");
                })
                .verifyComplete();

        verify(scheduleService).deleteJob(42L);
    }

    @Test
    void rejectsUnsupportedFieldBeforeExecution() {
        ScheduleService scheduleService = mock(ScheduleService.class);
        ScheduleScheduledJobCommandExecutor executor = new ScheduleScheduledJobCommandExecutor(scheduleService);

        DeterministicCommandValidationResult result = executor.validate(new DeterministicCommandExecutionRequest(command(
                DeterministicCommandIntent.UPDATE_FIELD,
                "unknownField",
                "value"
        )));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Unsupported scheduled job field");
    }

    private DeterministicCommandExtraction command(
            DeterministicCommandIntent intent,
            String field,
            String value
    ) {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.SCHEDULE,
                intent,
                "scheduledJob",
                "42",
                field,
                value,
                DeterministicCommandRisk.HIGH,
                true,
                0.94d,
                "test",
                "test command",
                Map.of()
        );
    }

    private ScheduledJob job(Long id, String name, boolean enabled) {
        ScheduledJob job = new ScheduledJob();
        job.setId(id);
        job.setName(name);
        job.setEnabled(enabled);
        job.setTriggerType(JobTriggerType.CRON);
        return job;
    }

    private ScheduledJob populatedJob() {
        ScheduledJob job = job(42L, "Nightly", true);
        job.setDescription("description");
        job.setCronExpression("0 0 * * * *");
        job.setIntervalMs(60_000L);
        job.setExecuteAt(java.time.Instant.parse("2026-07-15T10:00:00Z"));
        job.setTimeZone("Europe/Moscow");
        job.setHandlerClass("example.Handler");
        job.setParameters("{}");
        job.setExecutionMode(com.svedentsov.qa.schedule.model.ScheduledExecutionMode.AGENT);
        job.setDeterministicHandlerClass("example.Deterministic");
        job.setDeterministicParameters("{}");
        job.setGateHandlerClass("example.Gate");
        job.setGateParameters("{}");
        job.setMaxRetries(2L);
        job.setTimeoutMs(10_000L);
        job.setProjectId(java.util.UUID.fromString("10000000-0000-0000-0000-000000000001"));
        job.setPipelineName("pipeline");
        job.setTargetType(com.svedentsov.qa.schedule.model.ScheduleTargetType.AGENT);
        job.setTargetName("target");
        job.setMappingLevel(com.svedentsov.qa.schedule.model.ScheduleMappingLevel.INFO);
        job.setOwner("owner");
        job.setParameterSchemaId("schema");
        job.setRetryStrategy(com.svedentsov.qa.schedule.model.RetryStrategy.FIXED);
        job.setRetryInitialDelayMs(100L);
        job.setRetryMultiplier(2.0);
        job.setRetryMaxDelayMs(1_000L);
        job.setRetryDelaySequence("100,200");
        return job;
    }
}
