package com.svedentsov.qa.orchestration.runtime.control;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.task.TaskStatus;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentRuntimeControlServiceTest {

    @Test
    void cancelCommandCancelsTaskAndOrchestratorExecution() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        TaskLifecycleService taskLifecycleService = mock(TaskLifecycleService.class);
        AgentRuntimeControlInbox controlInbox = mock(AgentRuntimeControlInbox.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentRuntimeControlService service = new AgentRuntimeControlService(orchestratorService, taskLifecycleService, properties, controlInbox);
        UUID taskId = UUID.randomUUID();
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.CANCEL,
                taskId,
                null,
                "qa",
                "stop",
                null
        );

        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.RUNNING));
        when(taskLifecycleService.cancel(taskId)).thenReturn(Mono.empty());
        when(orchestratorService.cancelExecution(taskId)).thenReturn(Mono.empty());

        StepVerifier.create(service.handle(command))
                .assertNext(response -> {
                    assertThat(response.accepted()).isTrue();
                    assertThat(response.status()).isEqualTo("CANCELLED");
                    assertThat(response.taskId()).isEqualTo(taskId);
                })
                .verifyComplete();

        verify(taskLifecycleService).cancel(taskId);
        verify(taskLifecycleService).emitEvent(eq(taskId), argThat(event ->
                event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("runtime.cancelled")
                        && trace.details().get("controlCommand").equals("CANCEL")
                        && trace.details().get("status").equals("CANCELLED")
        ));
        verify(orchestratorService).cancelExecution(taskId);
        verify(controlInbox).enqueue(command);
    }

    @Test
    void interruptCommandEmitsRuntimeInterruptedTraceBeforeCancellation() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        TaskLifecycleService taskLifecycleService = mock(TaskLifecycleService.class);
        AgentRuntimeControlInbox controlInbox = mock(AgentRuntimeControlInbox.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentRuntimeControlService service = new AgentRuntimeControlService(orchestratorService, taskLifecycleService, properties, controlInbox);
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.INTERRUPT,
                taskId,
                sessionId,
                "qa",
                "stop now",
                null
        );

        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.RUNNING));
        when(taskLifecycleService.cancel(taskId)).thenReturn(Mono.empty());
        when(orchestratorService.cancelExecution(taskId)).thenReturn(Mono.empty());

        StepVerifier.create(service.handle(command))
                .assertNext(response -> {
                    assertThat(response.accepted()).isTrue();
                    assertThat(response.status()).isEqualTo("CANCELLED");
                    assertThat(response.message()).isEqualTo("Запрошено прерывание выполнения агентского режима.");
                    assertThat(response.taskId()).isEqualTo(taskId);
                    assertThat(response.sessionId()).isEqualTo(sessionId);
                })
                .verifyComplete();

        var orderedTaskLifecycle = inOrder(taskLifecycleService);
        orderedTaskLifecycle.verify(taskLifecycleService).getTaskStatus(taskId);
        orderedTaskLifecycle.verify(taskLifecycleService).emitEvent(eq(taskId), argThat(event ->
                event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("runtime.interrupted")
                        && trace.message().equals("Пользователь запросил прерывание агентского режима.")
                        && trace.details().get("controlCommand").equals("INTERRUPT")
                        && trace.details().get("sessionId").equals(sessionId.toString())
                        && trace.details().get("messageLength").equals(8)
        ));
        orderedTaskLifecycle.verify(taskLifecycleService).cancel(taskId);
        verify(orchestratorService).cancelExecution(taskId);
        verify(controlInbox).enqueue(command);
    }

    @Test
    void statusCommandReturnsTaskStatusAndEmitsTraceWithoutMutatingExecution() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        TaskLifecycleService taskLifecycleService = mock(TaskLifecycleService.class);
        AgentRuntimeControlInbox controlInbox = mock(AgentRuntimeControlInbox.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentRuntimeControlService service = new AgentRuntimeControlService(orchestratorService, taskLifecycleService, properties, controlInbox);
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.STATUS,
                taskId,
                sessionId,
                "qa",
                null,
                null
        );

        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.RUNNING));

        StepVerifier.create(service.handle(command))
                .assertNext(response -> {
                    assertThat(response.accepted()).isTrue();
                    assertThat(response.status()).isEqualTo("RUNNING");
                    assertThat(response.message()).isEqualTo("Статус агентского режима: выполняется.");
                    assertThat(response.taskId()).isEqualTo(taskId);
                    assertThat(response.sessionId()).isEqualTo(sessionId);
                })
                .verifyComplete();

        verify(taskLifecycleService).getTaskStatus(taskId);
        verify(taskLifecycleService).emitEvent(eq(taskId), argThat(event ->
                event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("runtime.status")
                        && trace.message().equals("Статус агентского режима: выполняется.")
                        && trace.details().get("controlCommand").equals("STATUS")
                        && trace.details().get("status").equals("RUNNING")
                        && trace.details().get("mutatesExecution").equals(false)
        ));
        verifyNoInteractions(orchestratorService, controlInbox);
    }

    @Test
    void approveCommandResumesExecution() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        TaskLifecycleService taskLifecycleService = mock(TaskLifecycleService.class);
        AgentRuntimeControlInbox controlInbox = mock(AgentRuntimeControlInbox.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentRuntimeControlService service = new AgentRuntimeControlService(orchestratorService, taskLifecycleService, properties, controlInbox);
        UUID taskId = UUID.randomUUID();
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.APPROVE,
                taskId,
                null,
                "qa",
                "go",
                null
        );

        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.RUNNING));
        when(orchestratorService.resumeExecution(taskId)).thenReturn(Mono.empty());

        StepVerifier.create(service.handle(command))
                .assertNext(response -> {
                    assertThat(response.accepted()).isTrue();
                    assertThat(response.status()).isEqualTo("RESUMED");
                })
                .verifyComplete();

        verify(taskLifecycleService).getTaskStatus(taskId);
        verify(orchestratorService).resumeExecution(taskId);
        verify(controlInbox).enqueue(command);
    }

    @Test
    void rejectCommandIsIgnoredWhenTaskAlreadyCompleted() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        TaskLifecycleService taskLifecycleService = mock(TaskLifecycleService.class);
        AgentRuntimeControlInbox controlInbox = mock(AgentRuntimeControlInbox.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentRuntimeControlService service = new AgentRuntimeControlService(orchestratorService, taskLifecycleService, properties, controlInbox);
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.REJECT,
                taskId,
                sessionId,
                "qa",
                "too late",
                null
        );

        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.COMPLETED));

        StepVerifier.create(service.handle(command))
                .assertNext(response -> {
                    assertThat(response.accepted()).isFalse();
                    assertThat(response.status()).isEqualTo("COMPLETED");
                    assertThat(response.message()).isEqualTo("Управляющая команда отклонения проигнорирована: задача находится в статусе завершена.");
                })
                .verifyComplete();

        verify(taskLifecycleService).getTaskStatus(taskId);
        verifyNoInteractions(orchestratorService, controlInbox);
    }

    @Test
    void steerCommandIsQueuedForRuntimeLoop() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        TaskLifecycleService taskLifecycleService = mock(TaskLifecycleService.class);
        AgentRuntimeControlInbox controlInbox = mock(AgentRuntimeControlInbox.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentRuntimeControlService service = new AgentRuntimeControlService(orchestratorService, taskLifecycleService, properties, controlInbox);
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.STEER,
                null,
                sessionId,
                "qa",
                "focus on risks",
                null
        );

        StepVerifier.create(service.handle(command))
                .assertNext(response -> {
                    assertThat(response.accepted()).isTrue();
                    assertThat(response.status()).isEqualTo("STEERED");
                    assertThat(response.sessionId()).isEqualTo(sessionId);
                })
                .verifyComplete();

        verify(controlInbox).enqueue(command);
        verifyNoInteractions(orchestratorService, taskLifecycleService);
    }

    @Test
    void disabledControlPlaneRejectsCommandWithoutSideEffects() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        TaskLifecycleService taskLifecycleService = mock(TaskLifecycleService.class);
        AgentRuntimeControlInbox controlInbox = mock(AgentRuntimeControlInbox.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setControlPlaneEnabled(false);
        AgentRuntimeControlService service = new AgentRuntimeControlService(orchestratorService, taskLifecycleService, properties, controlInbox);
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.CANCEL,
                UUID.randomUUID(),
                null,
                "qa",
                "stop",
                null
        );

        StepVerifier.create(service.handle(command))
                .assertNext(response -> {
                    assertThat(response.accepted()).isFalse();
                    assertThat(response.status()).isEqualTo("DISABLED");
                })
                .verifyComplete();

        verifyNoInteractions(orchestratorService, taskLifecycleService, controlInbox);
    }
}
