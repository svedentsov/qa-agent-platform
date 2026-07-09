package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskLeaseRepository;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskRepository;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskStatus;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentTaskCommandExecutorTest {

    private static final UUID TASK_ID = UUID.fromString("6f8f0c5b-0d1e-4a5e-9bd2-1fb40f4c0c1a");

    @Test
    void updatesTaskStatusToCancelledAndCleansLease() {
        AgentTaskRepository taskRepository = mock(AgentTaskRepository.class);
        AgentTaskLeaseRepository leaseRepository = mock(AgentTaskLeaseRepository.class);
        AgentTaskCommandExecutor executor = new AgentTaskCommandExecutor(taskRepository, leaseRepository);
        AgentTask existing = task(AgentTaskStatus.RUNNING);

        when(taskRepository.findById(TASK_ID)).thenReturn(Mono.just(existing));
        when(taskRepository.save(any(AgentTask.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(leaseRepository.deleteById(TASK_ID)).thenReturn(Mono.empty());

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.UPDATE_STATUS,
                        "status",
                        "CANCELLED"
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo(AgentTaskStatus.RUNNING);
                    assertThat(result.newValue()).isEqualTo(AgentTaskStatus.CANCELLED);
                    assertThat(result.details()).containsEntry("field", "status");
                })
                .verifyComplete();

        ArgumentCaptor<AgentTask> taskCaptor = ArgumentCaptor.forClass(AgentTask.class);
        verify(taskRepository).save(taskCaptor.capture());
        assertThat(taskCaptor.getValue().getStatus()).isEqualTo(AgentTaskStatus.CANCELLED);
        verify(leaseRepository).deleteById(TASK_ID);
    }

    @Test
    void deletesTaskAndLease() {
        AgentTaskRepository taskRepository = mock(AgentTaskRepository.class);
        AgentTaskLeaseRepository leaseRepository = mock(AgentTaskLeaseRepository.class);
        AgentTaskCommandExecutor executor = new AgentTaskCommandExecutor(taskRepository, leaseRepository);

        when(taskRepository.findById(TASK_ID)).thenReturn(Mono.just(task(AgentTaskStatus.QUEUED)));
        when(leaseRepository.deleteById(TASK_ID)).thenReturn(Mono.empty());
        when(taskRepository.deleteById(TASK_ID)).thenReturn(Mono.empty());

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.DELETE,
                        "",
                        ""
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isInstanceOf(Map.class);
                    assertThat(result.newValue()).isNull();
                    assertThat(result.details()).containsEntry("action", "delete");
                })
                .verifyComplete();

        verify(leaseRepository).deleteById(TASK_ID);
        verify(taskRepository).deleteById(TASK_ID);
    }

    @Test
    void rejectsManualSucceededStatus() {
        AgentTaskCommandExecutor executor = new AgentTaskCommandExecutor(
                mock(AgentTaskRepository.class),
                mock(AgentTaskLeaseRepository.class)
        );

        DeterministicCommandValidationResult result = executor.validate(new DeterministicCommandExecutionRequest(command(
                DeterministicCommandIntent.UPDATE_STATUS,
                "status",
                "SUCCEEDED"
        )));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("supports only QUEUED, BLOCKED or CANCELLED");
    }

    private DeterministicCommandExtraction command(
            DeterministicCommandIntent intent,
            String field,
            String value
    ) {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.AGENT_TASK_BOARD,
                intent,
                "agentTask",
                TASK_ID.toString(),
                field,
                value,
                DeterministicCommandRisk.HIGH,
                true,
                0.9d,
                "test",
                "test command",
                Map.of()
        );
    }

    private AgentTask task(AgentTaskStatus status) {
        AgentTask task = new AgentTask();
        task.setId(TASK_ID);
        task.setStatus(status);
        task.setAssignedAgent("root-cause-analyzer");
        return task;
    }
}
