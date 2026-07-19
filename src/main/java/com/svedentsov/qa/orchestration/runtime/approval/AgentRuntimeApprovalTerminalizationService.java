package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeApprovalContextPayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptService;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.task.TaskStatus;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Atomic durable boundary between an approval decision and runtime re-entry.
 *
 * <p>The assistant message and trajectory are projections of the result.  The
 * authoritative native run and UI task must first leave PENDING_APPROVAL together;
 * otherwise a successful-looking chat branch can coexist with a recoverable run.</p>
 */
@Service
public class AgentRuntimeApprovalTerminalizationService {

    private final AgentRuntimeTranscriptService transcriptService;
    private final TaskLifecycleService taskLifecycleService;
    private final ObjectMapper objectMapper;

    public AgentRuntimeApprovalTerminalizationService(
            AgentRuntimeTranscriptService transcriptService,
            TaskLifecycleService taskLifecycleService,
            ObjectMapper objectMapper
    ) {
        this.transcriptService = Objects.requireNonNull(transcriptService, "transcriptService");
        this.taskLifecycleService = Objects.requireNonNull(taskLifecycleService, "taskLifecycleService");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    public Mono<Void> terminalizeApproved(
            PendingApproval approval,
            AgentRuntimeObservation observation
    ) {
        return Mono.defer(() -> {
            AgentRuntimeObservation result = Objects.requireNonNull(observation, "observation");
            AgentRuntimeCorrelationIds correlation = correlation(approval, result);
            TaskStatus taskStatus = result.status() == AgentRuntimeObservation.Status.SUCCESS
                    ? TaskStatus.COMPLETED
                    : TaskStatus.FAILED;
            Mono<Void> transcript = transcriptService.enabled()
                    ? transcriptService.completeApprovedAction(correlation, result).then()
                    : Mono.empty();
            return taskLifecycleService.terminalizeApprovalTask(
                    correlation,
                    taskStatus,
                    () -> transcript);
        });
    }

    public Mono<Void> terminalizeRejected(PendingApproval approval) {
        return Mono.defer(() -> {
            AgentRuntimeCorrelationIds correlation = correlation(approval, null);
            String finalAnswer = "Approval rejected; the gated side effect was not executed.";
            Mono<Void> transcript = transcriptService.enabled()
                    ? transcriptService.completeRejectedAction(correlation, finalAnswer)
                    : Mono.empty();
            return taskLifecycleService.terminalizeApprovalTask(
                    correlation,
                    TaskStatus.CONTROLLED_STOP,
                    () -> transcript);
        });
    }

    /** Owner-side acknowledgement after an approval heartbeat observes cancellation. */
    public Mono<Void> acknowledgeCancellation(UUID taskId) {
        if (taskId == null) {
            return Mono.error(new IllegalArgumentException(
                    "Approval cancellation requires taskId."));
        }
        return taskLifecycleService.acknowledgeCancellation(taskId);
    }

    private AgentRuntimeCorrelationIds correlation(
            PendingApproval approval,
            AgentRuntimeObservation execution
    ) {
        if (approval == null) {
            throw new IllegalArgumentException("Approval is required for runtime terminalization.");
        }
        AgentRuntimeApprovalReentryContext context = AgentRuntimeApprovalReentryContext.from(
                approvalContext(approval),
                execution
        );
        if (context.runtimeCorrelation() == null) {
            throw new IllegalArgumentException(
                    "Persisted approval has no authoritative resume.runtimeCorrelation."
            );
        }
        AgentRuntimeCorrelationIds correlation = context.runtimeCorrelation().toCorrelationIds();
        if (correlation.toolCallId() == null) {
            throw new IllegalArgumentException(
                    "Persisted approval runtimeCorrelation has no authoritative toolCallId."
            );
        }
        return correlation;
    }

    private Map<String, Object> approvalContext(PendingApproval approval) {
        try {
            return AgentRuntimeApprovalContextPayload.parse(approval, objectMapper).values();
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Approval context is not valid JSON.", error);
        }
    }
}
