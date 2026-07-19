package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoard;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardRepository;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardService;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionResultHandler;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskResultPersistenceException;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.CompleteWorkspaceStepUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Iterator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Commits workspace worker output through the verifier-backed durable execution protocol. */
@Component
public final class WorkspaceTaskExecutionResultHandler implements AgentTaskExecutionResultHandler {

    private static final String SCHEMA = "workspace-step-task-v1";
    private static final String ARTIFACT_TYPE = "WORKSPACE_STEP_RESULT";
    private static final Set<String> FIELDS = Set.of(
            "schemaVersion", "workspaceId", "runId", "stepId", "stepKey",
            "capabilityId", "capabilityVersion", "capabilityType", "inputHash", "input");

    private final AgentTaskBoardRepository boardRepository;
    private final AgentTaskBoardService boardService;
    private final WorkspaceExecutionArtifactStore artifactStore;
    private final CompleteWorkspaceStepUseCase completeStep;
    private final ObjectMapper objectMapper;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;
    private final List<WorkspaceJourneyApprovalPauseCoordinator> pauseCoordinators;

    @Autowired
    WorkspaceTaskExecutionResultHandler(
            AgentTaskBoardRepository boardRepository,
            AgentTaskBoardService boardService,
            WorkspaceExecutionArtifactStore artifactStore,
            CompleteWorkspaceStepUseCase completeStep,
            ObjectMapper objectMapper,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource,
            List<WorkspaceJourneyApprovalPauseCoordinator> pauseCoordinators
    ) {
        this.boardRepository = Objects.requireNonNull(boardRepository, "boardRepository");
        this.boardService = Objects.requireNonNull(boardService, "boardService");
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        this.completeStep = Objects.requireNonNull(completeStep, "completeStep");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
        this.pauseCoordinators = List.copyOf(
                Objects.requireNonNull(pauseCoordinators, "pauseCoordinators"));
    }

    WorkspaceTaskExecutionResultHandler(
            AgentTaskBoardRepository boardRepository,
            AgentTaskBoardService boardService,
            WorkspaceExecutionArtifactStore artifactStore,
            CompleteWorkspaceStepUseCase completeStep,
            ObjectMapper objectMapper,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this.boardRepository = Objects.requireNonNull(boardRepository, "boardRepository");
        this.boardService = Objects.requireNonNull(boardService, "boardService");
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        this.completeStep = Objects.requireNonNull(completeStep, "completeStep");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
        this.pauseCoordinators = List.of();
    }

    @Override
    public boolean supports(AgentTask task) {
        String payload = task == null ? null : task.getInputPayload();
        return payload != null && payload.contains(SCHEMA);
    }

    @Override
    public Mono<AgentTask> persistResult(
            AgentTask task,
            String workerId,
            Long fencingToken,
            AgentRuntimeResult result,
            Map<String, Object> resultPayload
    ) {
        return persist(task, workerId, fencingToken, outcome(result), exitCode(result), resultPayload, result);
    }

    @Override
    public Mono<AgentTask> persistFailure(
            AgentTask task,
            String workerId,
            Long fencingToken,
            Throwable failure,
            Map<String, Object> failurePayload
    ) {
        WorkspaceJourneyApprovalPauseException pause = approvalPause(failure);
        if (pause != null) {
            return persistApprovalPause(task, workerId, fencingToken, failure, pause);
        }
        WorkspaceExecutionContracts.StepOutcome outcome = failureDisposition(failure)
                .map(disposition -> disposition == AgentTaskExecutionHandler.Disposition.FAILED
                        ? WorkspaceExecutionContracts.StepOutcome.FAILED
                        : WorkspaceExecutionContracts.StepOutcome.SKIPPED)
                .orElse(WorkspaceExecutionContracts.StepOutcome.FAILED);
        return persist(task, workerId, fencingToken, outcome,
                outcome == WorkspaceExecutionContracts.StepOutcome.SKIPPED ? 3 : 1,
                failurePayload, null);
    }

    private Mono<AgentTask> persistApprovalPause(
            AgentTask task,
            String workerId,
            Long fencingToken,
            Throwable failure,
            WorkspaceJourneyApprovalPauseException pause
    ) {
        return Mono.defer(() -> {
                    if (task == null || task.getId() == null || fencingToken == null) {
                        return Mono.error(new AgentTaskResultPersistenceException(
                                "Approval pause cannot be durably persisted", failure));
                    }
                    List<WorkspaceJourneyApprovalPauseCoordinator> matching = pauseCoordinators.stream()
                            .filter(coordinator -> pause.flowId().equals(coordinator.flowId()))
                            .toList();
                    if (matching.size() != 1) {
                        return Mono.error(new AgentTaskResultPersistenceException(
                                "Approval pause requires exactly one coordinator for flow "
                                        + pause.flowId() + ", found " + matching.size(),
                                failure));
                    }
                    var command = new WorkspaceJourneyApprovalPauseCoordinator.WaitCommand(
                            pause.flowId(), pause.pauseId(), task.getId(), workerId, fencingToken,
                            pause.failureCode(), pause.disposition());
                    return matching.getFirst().waitForApproval(command)
                            .then(boardService.getTask(task.getId()));
                })
                .onErrorMap(error -> error instanceof AgentTaskResultPersistenceException
                        ? error : new AgentTaskResultPersistenceException(
                        "Approval pause was not committed for flow " + pause.flowId(), error));
    }

    private WorkspaceJourneyApprovalPauseException approvalPause(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof WorkspaceJourneyApprovalPauseException pause) {
                return pause;
            }
            current = current.getCause();
        }
        return null;
    }

    private java.util.Optional<AgentTaskExecutionHandler.Disposition> failureDisposition(
            Throwable failure
    ) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof AgentTaskExecutionHandler.Failure coded) {
                return java.util.Optional.of(coded.disposition());
            }
            current = current.getCause();
        }
        return java.util.Optional.empty();
    }

    private Mono<AgentTask> persist(
            AgentTask task,
            String workerId,
            Long fencingToken,
            WorkspaceExecutionContracts.StepOutcome outcome,
            int exitCode,
            Map<String, Object> payload,
            AgentRuntimeResult runtimeResult
    ) {
        return Mono.defer(() -> {
            if (task == null || task.getId() == null || task.getBoardId() == null || fencingToken == null) {
                return Mono.error(new IllegalArgumentException(
                        "Workspace task, board and fencing token are required"));
            }
            StepEnvelope envelope = parse(task);
            PreparedOutput prepared = prepareOutput(
                    envelope, outcome, exitCode, payload, runtimeResult);
            return boardRepository.findById(task.getBoardId())
                    .switchIfEmpty(Mono.error(new IllegalArgumentException("Workspace task board is absent")))
                    .flatMap(board -> persistWithBoard(
                            task, board, envelope, workerId, fencingToken,
                            prepared));
        }).onErrorMap(error -> error instanceof AgentTaskResultPersistenceException
                ? error : new AgentTaskResultPersistenceException(
                "Verified workspace result was not committed", error));
    }

    private Mono<AgentTask> persistWithBoard(
            AgentTask task,
            AgentTaskBoard board,
            StepEnvelope envelope,
            String workerId,
            long fencingToken,
            PreparedOutput prepared
    ) {
        WorkspaceExecutionContracts.Scope scope = scope(board, envelope.workspaceId());
        return reactor.core.publisher.Flux.fromIterable(prepared.artifacts())
                .concatMap(artifact -> artifactStore.store(
                        new WorkspaceExecutionArtifactStore.StoreCommand(
                                idSource.next("workspace-step-result-artifact"),
                                envelope.workspaceId(),
                                task.getBoardId(),
                                envelope.runId(),
                                envelope.stepId(),
                                task.getId(),
                                scope,
                                artifact.artifactType(),
                                artifact.payloadJson(),
                                timeSource.now())))
                .collectList()
                .flatMap(artifacts -> {
                    if (artifacts.isEmpty()) {
                        return Mono.error(new IllegalStateException(
                                "Workspace result produced no durable artifacts"));
                    }
                    var receipt = new WorkspaceExecutionContracts.WorkerReceipt(
                            idSource.next("workspace-step-receipt"),
                            envelope.workspaceId(),
                            task.getBoardId(),
                            envelope.runId(),
                            envelope.stepId(),
                            task.getId(),
                            workerId,
                            fencingToken,
                            envelope.capabilityId(),
                            envelope.capabilityVersion(),
                            envelope.inputHash(),
                            artifacts.getFirst().contentHash(),
                            prepared.outcome(),
                            prepared.exitCode(),
                            artifacts.stream().map(WorkspaceExecutionArtifactStore.StoredArtifact::claim).toList());
                    return completeStep.complete(receipt, scope);
                })
                .then(boardService.getTask(task.getId()));
    }

    private WorkspaceExecutionContracts.Scope scope(AgentTaskBoard board, UUID workspaceId) {
        if (board.getTenantId() == null || board.getProjectId() == null || board.getSessionId() == null
                || board.getWorkspaceId() == null
                || !workspaceId.toString().equals(board.getWorkspaceId())) {
            throw new IllegalArgumentException("Workspace task board scope is incomplete or differs");
        }
        return new WorkspaceExecutionContracts.Scope(
                board.getTenantId(), board.getProjectId(), board.getSessionId());
    }

    private StepEnvelope parse(AgentTask task) {
        try {
            JsonNode root = objectMapper.readTree(task.getInputPayload());
            if (root == null || !root.isObject() || !fields(root).equals(FIELDS)
                    || !SCHEMA.equals(text(root, "schemaVersion"))
                    || !root.path("input").isObject()) {
                throw new IllegalArgumentException("Workspace step envelope has an unsupported shape");
            }
            String capabilityId = text(root, "capabilityId");
            String capabilityVersion = text(root, "capabilityVersion");
            AgentCapabilityType capabilityType = AgentCapabilityType.valueOf(text(root, "capabilityType"));
            var registered = WorkspaceRouteCapabilities.find(capabilityId)
                    .filter(value -> Integer.toString(value.version()).equals(capabilityVersion))
                    .filter(value -> value.type() == capabilityType)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Workspace step capability is not registered at that version and type"));
            return new StepEnvelope(
                    uuid(root, "workspaceId"),
                    uuid(root, "runId"),
                    uuid(root, "stepId"),
                    registered.id(),
                    capabilityVersion,
                    text(root, "inputHash"),
                    stringList(root.path("input"), "expectedArtifacts", true),
                    stringList(root.path("input"), "requiredChecks", false));
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalArgumentException("Workspace step envelope is invalid", error);
        }
    }

    private Set<String> fields(JsonNode root) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = root.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private String text(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new IllegalArgumentException("Workspace step field is missing: " + field);
        }
        return value.textValue();
    }

    private UUID uuid(JsonNode root, String field) {
        return UUID.fromString(text(root, field));
    }

    private List<String> stringList(JsonNode input, String field, boolean required) {
        JsonNode values = input.get(field);
        if (values == null || !values.isArray() || values.size() > 64 || required && values.isEmpty()) {
            throw new IllegalArgumentException("Workspace step " + field + " must be a bounded array");
        }
        List<String> result = new ArrayList<>();
        for (JsonNode value : values) {
            if (!value.isTextual() || value.textValue().isBlank()
                    || !value.textValue().matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}")) {
                throw new IllegalArgumentException("Workspace step " + field + " contains an invalid value");
            }
            result.add(value.textValue());
        }
        if (new LinkedHashSet<>(result).size() != result.size()) {
            throw new IllegalArgumentException("Workspace step " + field + " contains duplicates");
        }
        return List.copyOf(result);
    }

    private PreparedOutput prepareOutput(
            StepEnvelope envelope,
            WorkspaceExecutionContracts.StepOutcome requestedOutcome,
            int requestedExitCode,
            Map<String, Object> payload,
            AgentRuntimeResult runtimeResult
    ) {
        Map<String, Object> resultPayload = new LinkedHashMap<>(payload == null ? Map.of() : payload);
        if (requestedOutcome != WorkspaceExecutionContracts.StepOutcome.SUCCEEDED) {
            return failureOutput(requestedOutcome, requestedExitCode, resultPayload, "RUNTIME_NOT_SUCCESSFUL");
        }
        try {
            JsonNode root = objectMapper.readTree(runtimeResult == null
                    ? null : AgentRuntimeRedactor.redactText(runtimeResult.finalAnswer()));
            if (root == null || !root.isObject()
                    || !fields(root).equals(Set.of("summary", "artifacts", "checks"))
                    || !root.path("summary").isTextual() || root.path("summary").asText().isBlank()
                    || !root.path("artifacts").isObject() || !root.path("checks").isObject()
                    || !fields(root.path("artifacts")).equals(new LinkedHashSet<>(envelope.expectedArtifacts()))
                    || !fields(root.path("checks")).equals(new LinkedHashSet<>(envelope.requiredChecks()))) {
                return failureOutput(WorkspaceExecutionContracts.StepOutcome.FAILED, 2, resultPayload,
                        "STRUCTURED_OUTPUT_SHAPE_INVALID");
            }
            for (String check : envelope.requiredChecks()) {
                if (!passed(root.path("checks").get(check))) {
                    return failureOutput(WorkspaceExecutionContracts.StepOutcome.FAILED, 2, resultPayload,
                            "REQUIRED_CHECK_NOT_PASSED:" + check);
                }
            }
            List<ArtifactPayload> artifacts = new ArrayList<>();
            artifacts.add(new ArtifactPayload(ARTIFACT_TYPE, json(resultPayload)));
            for (String artifactType : envelope.expectedArtifacts()) {
                JsonNode value = root.path("artifacts").get(artifactType);
                if (value == null || value.isNull() || value.isMissingNode()) {
                    return failureOutput(WorkspaceExecutionContracts.StepOutcome.FAILED, 2, resultPayload,
                            "REQUIRED_ARTIFACT_MISSING:" + artifactType);
                }
                Map<String, Object> envelopePayload = new LinkedHashMap<>();
                envelopePayload.put("schemaVersion", "workspace-step-artifact-v1");
                envelopePayload.put("artifactType", artifactType);
                envelopePayload.put("summary", root.path("summary").asText());
                envelopePayload.put("value", objectMapper.convertValue(value, Object.class));
                artifacts.add(new ArtifactPayload(artifactType, json(envelopePayload)));
            }
            return new PreparedOutput(
                    WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, 0, List.copyOf(artifacts));
        } catch (Exception error) {
            return failureOutput(WorkspaceExecutionContracts.StepOutcome.FAILED, 2, resultPayload,
                    "STRUCTURED_OUTPUT_NOT_JSON");
        }
    }

    private PreparedOutput failureOutput(
            WorkspaceExecutionContracts.StepOutcome outcome,
            int exitCode,
            Map<String, Object> payload,
            String reason
    ) {
        payload.put("workspaceOutputValidation", reason);
        payload.put("status", outcome.name());
        payload.put("completed", false);
        return new PreparedOutput(outcome, exitCode,
                List.of(new ArtifactPayload(ARTIFACT_TYPE, json(payload))));
    }

    private boolean passed(JsonNode value) {
        if (value == null) {
            return false;
        }
        if (value.isTextual()) {
            return "PASSED".equalsIgnoreCase(value.asText());
        }
        return value.isObject()
                && value.path("status").isTextual()
                && "PASSED".equalsIgnoreCase(value.path("status").asText());
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalArgumentException("Workspace result is not valid JSON", error);
        }
    }

    private WorkspaceExecutionContracts.StepOutcome outcome(AgentRuntimeResult result) {
        if (result != null && result.completed()) {
            return WorkspaceExecutionContracts.StepOutcome.SUCCEEDED;
        }
        AgentRuntimeStatus status = result == null ? AgentRuntimeStatus.FAILED : result.status();
        return switch (status) {
            case CANCELLED -> WorkspaceExecutionContracts.StepOutcome.CANCELLED;
            case TIMEOUT -> WorkspaceExecutionContracts.StepOutcome.TIMED_OUT;
            default -> WorkspaceExecutionContracts.StepOutcome.FAILED;
        };
    }

    private int exitCode(AgentRuntimeResult result) {
        return result != null && result.completed() ? 0 : 1;
    }

    private record StepEnvelope(
            UUID workspaceId,
            UUID runId,
            UUID stepId,
            String capabilityId,
            String capabilityVersion,
            String inputHash,
            List<String> expectedArtifacts,
            List<String> requiredChecks
    ) {
    }

    private record ArtifactPayload(String artifactType, String payloadJson) {
    }

    private record PreparedOutput(
            WorkspaceExecutionContracts.StepOutcome outcome,
            int exitCode,
            List<ArtifactPayload> artifacts
    ) {
    }
}
