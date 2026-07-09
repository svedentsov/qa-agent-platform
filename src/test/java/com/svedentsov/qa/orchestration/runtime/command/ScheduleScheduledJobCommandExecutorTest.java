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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ScheduleScheduledJobCommandExecutorTest {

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
}
