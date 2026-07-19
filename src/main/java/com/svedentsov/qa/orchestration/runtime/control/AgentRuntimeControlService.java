package com.svedentsov.qa.orchestration.runtime.control;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionExecutionGuard;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionRequest;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeWorkClass;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptService;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.task.TaskStatus;
import com.svedentsov.qa.shared.task.model.AsyncTask;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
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
public class AgentRuntimeControlService {

    private final AgentPipelineExecutionService orchestratorService;
    private final TaskLifecycleService taskLifecycleService;
    private final AgentWorkflowProperties workflowProperties;
    private final AgentRuntimeControlInbox controlInbox;
    @Nullable
    private final AgentRuntimeTranscriptService transcriptService;
    @Nullable
    private final RuntimeAdmissionExecutionGuard admissionGuard;
    private final String resumeOwnerId = "control-resume:" + UUID.randomUUID();

    @Autowired
    public AgentRuntimeControlService(
            AgentPipelineExecutionService orchestratorService,
            TaskLifecycleService taskLifecycleService,
            AgentWorkflowProperties workflowProperties,
            AgentRuntimeControlInbox controlInbox,
            @Nullable AgentRuntimeTranscriptService transcriptService,
            @Nullable RuntimeAdmissionExecutionGuard admissionGuard
    ) {
        this.orchestratorService = orchestratorService;
        this.taskLifecycleService = taskLifecycleService;
        this.workflowProperties = workflowProperties;
        this.controlInbox = controlInbox;
        this.transcriptService = transcriptService;
        this.admissionGuard = admissionGuard;
    }

    public AgentRuntimeControlService(
            AgentPipelineExecutionService orchestratorService,
            TaskLifecycleService taskLifecycleService,
            AgentWorkflowProperties workflowProperties,
            AgentRuntimeControlInbox controlInbox
    ) {
        this(orchestratorService, taskLifecycleService, workflowProperties, controlInbox, null, null);
    }

    public AgentRuntimeControlService(
            AgentPipelineExecutionService orchestratorService,
            TaskLifecycleService taskLifecycleService,
            AgentWorkflowProperties workflowProperties,
            AgentRuntimeControlInbox controlInbox,
            @Nullable AgentRuntimeTranscriptService transcriptService
    ) {
        this(orchestratorService, taskLifecycleService, workflowProperties, controlInbox, transcriptService, null);
    }

    public Mono<AgentRuntimeControlResponse> handle(AgentRuntimeControlCommand command) {
        if (!workflowProperties.isControlPlaneEnabled()) {
            return Mono.just(response(command, false, "DISABLED", "Панель управления агентским режимом отключена."));
        }
        Mono<Void> acceptance = admissionGuard == null
                ? Mono.empty()
                : admissionGuard.acceptControl(controlWorkClass(command.type()));
        return acceptance.then(Mono.defer(() -> switch (command.type()) {
            case STATUS -> status(command);
            case CANCEL -> cancel(command, "CANCELLATION_REQUESTED", "Запрошена отмена выполнения агентского режима.");
            case INTERRUPT -> cancel(command, "CANCELLATION_REQUESTED", "Запрошено прерывание выполнения агентского режима.");
            case REJECT -> cancel(command, "CANCELLATION_REQUESTED", "Выполнение агентского режима отклонено, запрошена отмена.");
            case RESUME, APPROVE -> resume(command, "RESUMED", "Запрошено возобновление выполнения агентского режима.");
            case STEER -> enqueue(command, "STEERED", "Уточняющая команда принята и поставлена в очередь активного цикла агентского режима.");
        }));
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
                    .flatMap(currentStatus -> isCancellable(currentStatus)
                            ? performCancel(command, status, message)
                            : inactiveTaskResponse(command, currentStatus));
        }
        return performCancel(command, status, message);
    }

    private Mono<AgentRuntimeControlResponse> performCancel(AgentRuntimeControlCommand command, String status, String message) {
        UUID executionId = executionId(command);
        Mono<Void> taskCancel = command.taskId() == null
                ? taskLifecycleService.getActiveTaskForSession(command.sessionId())
                        .flatMap(task -> taskLifecycleService.cancel(task.getId()))
                        .then()
                : Mono.defer(() -> taskLifecycleService.cancel(command.taskId()));
        Mono<Void> queueClear = Mono.fromRunnable(() -> taskLifecycleService.clearQueuedStreamTasks(command.sessionId(), message));
        return taskCancel
                .then(emitTerminalControlTrace(command, status))
                .then(queueClear)
                .then(orchestratorService.cancelExecution(executionId))
                .then(cancelNativeTranscript(command, message))
                .doOnSuccess(ignored -> controlInbox.enqueue(command))
                .thenReturn(response(command, true, status, message));
    }

    private Mono<Void> cancelNativeTranscript(AgentRuntimeControlCommand command, String message) {
        if (transcriptService == null || command.taskId() == null) {
            return Mono.empty();
        }
        return transcriptService.cancelByTaskId(command.taskId(), message);
    }

    private Mono<AgentRuntimeControlResponse> resume(AgentRuntimeControlCommand command, String status, String message) {
        if (command.taskId() != null) {
            return taskStatusName(command)
                    .flatMap(currentStatus -> isResumable(currentStatus)
                            ? performResume(command, status, message)
                            : inactiveTaskResponse(command, currentStatus));
        }
        return performResume(command, status, message);
    }

    private Mono<AgentRuntimeControlResponse> performResume(AgentRuntimeControlCommand command, String status, String message) {
        Mono<Void> accepted = Mono.fromRunnable(() -> controlInbox.enqueue(command));
        if (admissionGuard == null) {
            return accepted
                    .then(Mono.defer(() -> orchestratorService.resumeExecution(executionId(command))))
                    .thenReturn(response(command, true, status, message));
        }
        return accepted.then(resolveSessionId(command)
                        .switchIfEmpty(Mono.error(new IllegalStateException(
                                "Resume command cannot resolve its interactive session")))
                        .flatMap(sessionId -> Mono.deferContextual(contextView -> admissionGuard.execute(
                                interactiveResumeRequest(command, sessionId, contextView),
                                ignored -> Mono.defer(() -> orchestratorService.resumeExecution(executionId(command))),
                                (lease, signal) -> terminalizeResumeSignal(command, lease, signal)))))
                .thenReturn(response(command, true, status, message));
    }

    private Mono<Void> terminalizeResumeSignal(
            AgentRuntimeControlCommand command,
            com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionLease lease,
            RuntimeAdmissionExecutionGuard.TerminalSignal<Void> signal
    ) {
        if (signal.isCancellation() && command.taskId() != null) {
            return taskLifecycleService.acknowledgeCancellation(command.taskId());
        }
        return admissionGuard.releaseTerminal(lease);
    }

    private Mono<AgentRuntimeControlResponse> enqueue(AgentRuntimeControlCommand command, String status, String message) {
        return Mono.fromRunnable(() -> controlInbox.enqueue(command))
                .thenReturn(response(command, true, status, message));
    }

    private UUID executionId(AgentRuntimeControlCommand command) {
        return command.taskId() != null ? command.taskId() : command.sessionId();
    }

    private Mono<UUID> resolveSessionId(AgentRuntimeControlCommand command) {
        if (command.sessionId() != null) {
            return Mono.just(command.sessionId());
        }
        return command.taskId() == null
                ? Mono.empty()
                : taskLifecycleService.getTaskSessionId(command.taskId());
    }

    private RuntimeAdmissionRequest interactiveResumeRequest(
            AgentRuntimeControlCommand command,
            UUID sessionId,
            reactor.util.context.ContextView contextView
    ) {
        RequestIdentity identity = contextView.getOrDefault(RequestIdentity.CONTEXT_KEY, null);
        String tenantId = null;
        String principalId = null;
        if (identity != null && identity.trustedForWorkflow()) {
            tenantId = identity.tenantIds().stream().findFirst().orElse(null);
            principalId = identity.userId();
        }
        return new RuntimeAdmissionRequest(
                executionId(command),
                sessionId,
                tenantId,
                principalId,
                RuntimeWorkClass.INTERACTIVE,
                resumeOwnerId);
    }

    private RuntimeWorkClass controlWorkClass(AgentRuntimeControlCommandType type) {
        return switch (type) {
            case STATUS -> RuntimeWorkClass.STATUS;
            case CANCEL, REJECT -> RuntimeWorkClass.CANCEL;
            case INTERRUPT -> RuntimeWorkClass.INTERRUPT;
            case APPROVE -> RuntimeWorkClass.APPROVE;
            case RESUME -> RuntimeWorkClass.RESUME;
            case STEER -> RuntimeWorkClass.STEER;
        };
    }

    private boolean isCancellable(String status) {
        return "RUNNING".equals(status)
                || "PENDING_APPROVAL".equals(status)
                || "CANCELLATION_REQUESTED".equals(status);
    }

    private boolean isResumable(String status) {
        return "RUNNING".equals(status) || "PENDING_APPROVAL".equals(status);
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
        return AgentRuntimeTraceEvent.RUNTIME_CANCELLATION_REQUESTED;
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
            case "CANCELLATION_REQUESTED" -> "отмена запрошена";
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
