package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.TASK_SCHEMA;

@Component
final class WorkspaceChangeSetCaptureTaskExecutionHandler implements AgentTaskExecutionHandler {

    private final ObjectMapper objectMapper;
    private final WorkspaceChangeSetScmResolver resolver;
    private final WorkspaceChangeSetCaptureArtifactCodec artifacts;

    WorkspaceChangeSetCaptureTaskExecutionHandler(
            ObjectMapper objectMapper,
            WorkspaceChangeSetScmResolver resolver,
            WorkspaceChangeSetCaptureArtifactCodec artifacts
    ) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
    }

    @Override
    public boolean supports(AgentTask task) {
        String payload = task == null ? null : task.getInputPayload();
        return payload != null && payload.contains("\"schemaVersion\": \"" + TASK_SCHEMA + "\"")
                || payload != null && payload.contains("\"schemaVersion\":\"" + TASK_SCHEMA + "\"");
    }

    @Override
    public Mono<AgentRuntimeResult> execute(AgentTask task, String workerId) {
        return Mono.fromCallable(() -> WorkspaceChangeSetCaptureTaskEnvelope.parse(objectMapper, task))
                .flatMap(envelope -> resolver.resolve(envelope)
                        .map(resolved -> new AgentRuntimeResult(
                                artifacts.success(resolved), false, List.of(),
                                List.of(Map.of(
                                        "eventType", "WORKSPACE_CHANGE_SET_CONTEXT_CAPTURED",
                                        "captureId", envelope.captureId().toString(),
                                        "repositoryId", envelope.repositoryId(),
                                        "baseCommit", resolved.baseCommit(),
                                        "headCommit", resolved.headCommit(),
                                        "workerIdPresent", workerId != null && !workerId.isBlank())),
                                AgentRuntimeStatus.COMPLETED,
                                java.util.List.of())));
    }
}
