package com.svedentsov.qa.orchestration.runtime.control;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.task.TaskStatus;
import com.svedentsov.qa.shared.task.model.AsyncTask;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/**
 * Обрабатывает управляющие команды активного агентского выполнения: статус, отмену, подтверждение,
 * возобновление и steer-сообщения.
 *
 * <p>Команды с побочным эффектом фиксируются в lifecycle-задаче и control inbox, чтобы основной
 * агентский цикл мог увидеть их детерминированно между итерациями.</p>
 */
@Service
@RequiredArgsConstructor
public class AgentRuntimeControlService {

    private final AgentPipelineExecutionService orchestratorService;
    private final TaskLifecycleService taskLifecycleService;
    private final AgentWorkflowProperties workflowProperties;
    private final AgentRuntimeControlInbox controlInbox;

    public Mono<AgentRuntimeControlResponse> handle(AgentRuntimeControlCommand command) {
        if (!workflowProperties.isControlPlaneEnabled()) {
            return Mono.just(response(command, false, "DISABLED", "Панель управления агентским режимом отключена."));
        }
        return switch (command.type()) {
            case STATUS -> status(command);
            case CANCEL -> cancel(command, "CANCELLED", "Запрошена отмена выполнения агентского режима.");
            case INTERRUPT -> cancel(command, "CANCELLED", "Запрошено прерывание выполнения агентского режима.");
            case REJECT -> cancel(command, "REJECTED", "Выполнение агентского режима отклонено, запрошена отмена.");
            case RESUME, APPROVE -> resume(command, "RESUMED", "Запрошено возобновление выполнения агентского режима.");
            case STEER -> enqueue(command, "STEERED", "Уточняющая команда принята и поставлена в очередь активного цикла агентского режима.");
        };
    }

    private Mono<AgentRuntimeControlResponse> status(AgentRuntimeControlCommand command) {
        Mono<String> taskStatus = command.taskId() != null
                ? taskLifecycleService.getTaskStatus(command.taskId())
                .map(Enum::name)
                .defaultIfEmpty("NOT_FOUND")
                : taskLifecycleService.getActiveTaskForSession(command.sessionId())
                .map(AsyncTask::getStatus)
                .map(Enum::name)
                .defaultIfEmpty("NO_ACTIVE_TASK");

        return taskStatus.flatMap(status -> emitStatusTrace(command, status)
                .thenReturn(response(command, true, status, "Статус агентского режима: " + statusText(status) + ".")));
    }

    private Mono<AgentRuntimeControlResponse> cancel(AgentRuntimeControlCommand command, String status, String message) {
        if (command.taskId() != null) {
            return taskStatusName(command)
                    .flatMap(currentStatus -> "RUNNING".equals(currentStatus)
                            ? performCancel(command, status, message)
                            : inactiveTaskResponse(command, currentStatus));
        }
        return performCancel(command, status, message);
    }

    private Mono<AgentRuntimeControlResponse> performCancel(AgentRuntimeControlCommand command, String status, String message) {
        UUID executionId = executionId(command);
        Mono<Void> taskCancel = command.taskId() == null
                ? Mono.empty()
                : Mono.defer(() -> taskLifecycleService.cancel(command.taskId()));
        Mono<Void> queueClear = Mono.fromRunnable(() -> taskLifecycleService.clearQueuedStreamTasks(command.sessionId(), message));
        return emitTerminalControlTrace(command, status)
                .then(taskCancel)
                .then(queueClear)
                .then(orchestratorService.cancelExecution(executionId))
                .doOnSuccess(ignored -> controlInbox.enqueue(command))
                .thenReturn(response(command, true, status, message));
    }

    private Mono<AgentRuntimeControlResponse> resume(AgentRuntimeControlCommand command, String status, String message) {
        if (command.taskId() != null) {
            return taskStatusName(command)
                    .flatMap(currentStatus -> "RUNNING".equals(currentStatus)
                            ? performResume(command, status, message)
                            : inactiveTaskResponse(command, currentStatus));
        }
        return performResume(command, status, message);
    }

    private Mono<AgentRuntimeControlResponse> performResume(AgentRuntimeControlCommand command, String status, String message) {
        return Mono.fromRunnable(() -> {
                    controlInbox.enqueue(command);
                    orchestratorService.resumeExecution(executionId(command)).subscribe();
                })
                .thenReturn(response(command, true, status, message));
    }

    private Mono<AgentRuntimeControlResponse> enqueue(AgentRuntimeControlCommand command, String status, String message) {
        return Mono.fromRunnable(() -> controlInbox.enqueue(command))
                .thenReturn(response(command, true, status, message));
    }

    private UUID executionId(AgentRuntimeControlCommand command) {
        return command.taskId() != null ? command.taskId() : command.sessionId();
    }

    private Mono<String> taskStatusName(AgentRuntimeControlCommand command) {
        return taskLifecycleService.getTaskStatus(command.taskId())
                .map(TaskStatus::name)
                .defaultIfEmpty("NOT_FOUND");
    }

    private Mono<AgentRuntimeControlResponse> inactiveTaskResponse(AgentRuntimeControlCommand command, String status) {
        return Mono.just(response(
                command,
                false,
                status,
                "Управляющая команда " + commandText(command.type()) + " проигнорирована: задача находится в статусе " + statusText(status) + "."
        ));
    }

    private Mono<Void> emitTerminalControlTrace(AgentRuntimeControlCommand command, String status) {
        if (command.taskId() == null) {
            return Mono.empty();
        }
        return Mono.fromRunnable(() -> taskLifecycleService.emitEvent(
                command.taskId(),
                new UniversalResponse.WorkflowTrace(
                        terminalControlEvent(command.type()),
                        terminalControlMessage(command.type()),
                        AgentRuntimeControlTraceDetails.terminal(command, status).toMap()
                )
        ));
    }

    private Mono<Void> emitStatusTrace(AgentRuntimeControlCommand command, String status) {
        if (command.taskId() == null) {
            return Mono.empty();
        }
        return Mono.fromRunnable(() -> taskLifecycleService.emitEvent(
                command.taskId(),
                new UniversalResponse.WorkflowTrace(
                        AgentRuntimeTraceEvent.RUNTIME_STATUS,
                        "Статус агентского режима: " + statusText(status) + ".",
                        AgentRuntimeControlTraceDetails.status(command, status).toMap()
                )
        ));
    }

    private String terminalControlEvent(AgentRuntimeControlCommandType type) {
        return switch (type) {
            case INTERRUPT -> AgentRuntimeTraceEvent.RUNTIME_INTERRUPTED;
            case REJECT -> AgentRuntimeTraceEvent.RUNTIME_REJECTED;
            default -> AgentRuntimeTraceEvent.RUNTIME_CANCELLED;
        };
    }

    private String terminalControlMessage(AgentRuntimeControlCommandType type) {
        return switch (type) {
            case INTERRUPT -> "Пользователь запросил прерывание агентского режима.";
            case REJECT -> "Пользователь отклонил выполнение агентского режима.";
            default -> "Пользователь запросил отмену агентского режима.";
        };
    }

    private String commandText(AgentRuntimeControlCommandType type) {
        return switch (type) {
            case APPROVE -> "подтверждения";
            case REJECT -> "отклонения";
            case RESUME -> "возобновления";
            case STATUS -> "проверки статуса";
            case STEER -> "уточнения инструкции";
            case CANCEL -> "отмены";
            case INTERRUPT -> "прерывания";
        };
    }

    private String statusText(String status) {
        return switch (status == null ? "" : status) {
            case "RUNNING" -> "выполняется";
            case "COMPLETED" -> "завершена";
            case "FAILED" -> "ошибка";
            case "CANCELLED", "CANCELED" -> "отменена";
            case "REJECTED" -> "отклонена";
            case "RESUMED" -> "возобновлена";
            case "DISABLED" -> "отключен";
            case "STEERED" -> "инструкция принята";
            case "NOT_FOUND" -> "задача не найдена";
            case "NO_ACTIVE_TASK" -> "нет активной задачи";
            default -> status == null || status.isBlank() ? "неизвестен" : status;
        };
    }

    private AgentRuntimeControlResponse response(
            AgentRuntimeControlCommand command,
            boolean accepted,
            String status,
            String message
    ) {
        return new AgentRuntimeControlResponse(
                command.type(),
                command.taskId(),
                command.sessionId(),
                accepted,
                status,
                message,
                Instant.now()
        );
    }
}
