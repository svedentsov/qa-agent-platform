package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaJourneyLauncherPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Availability;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.spi.Row;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRequests.WorkspaceCommand;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

/**
 * Связывает понятный пользователю запуск J8 с настоящим неизменяемым запуском рабочего окружения.
 * Источником хода служит только журнал V359, а не сообщения модели или состояние страницы.
 */
@Component
public final class WorkspaceQaJourneyLauncherAdapter implements QaJourneyLauncherPort {

    private static final String PROVIDER = "workspace-execution-v1";
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };

    private final AgentTaskWorkspaceService workspaceService;
    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;
    private final Availability capabilityExecutors;
    private final WorkspaceQaJourneyAuthorityCodec authorityCodec;
    private final SecurityContextAccessor securityContextAccessor;

    @Autowired
    public WorkspaceQaJourneyLauncherAdapter(
            AgentTaskWorkspaceService workspaceService,
            DatabaseClient databaseClient,
            ObjectMapper objectMapper,
            Availability capabilityExecutors,
            WorkspaceQaJourneyAuthorityCodec authorityCodec,
            SecurityContextAccessor securityContextAccessor
    ) {
        this.workspaceService = Objects.requireNonNull(workspaceService, "workspaceService");
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.capabilityExecutors = Objects.requireNonNull(capabilityExecutors, "capabilityExecutors");
        this.authorityCodec = Objects.requireNonNull(authorityCodec, "authorityCodec");
        this.securityContextAccessor = Objects.requireNonNull(
                securityContextAccessor, "securityContextAccessor");
    }

    public WorkspaceQaJourneyLauncherAdapter(
            AgentTaskWorkspaceService workspaceService,
            DatabaseClient databaseClient,
            ObjectMapper objectMapper,
            Availability capabilityExecutors,
            SecurityContextAccessor securityContextAccessor
    ) {
        this(workspaceService, databaseClient, objectMapper, capabilityExecutors,
                new WorkspaceQaJourneyAuthorityCodec(objectMapper), securityContextAccessor);
    }

    public WorkspaceQaJourneyLauncherAdapter(
            AgentTaskWorkspaceService workspaceService,
            DatabaseClient databaseClient,
            ObjectMapper objectMapper,
            SecurityContextAccessor securityContextAccessor
    ) {
        this(workspaceService, databaseClient, objectMapper,
                new WorkspaceJourneyCapabilityExecutorRegistry(List.of()), securityContextAccessor);
    }

    @Override
    public Mono<OfficialRunHandle> start(StartRunRequest request) {
        return Mono.defer(() -> {
            StartRunRequest value = Objects.requireNonNull(request, "request");
            requireRequest(value);
            return findBindingByAssistantRun(value.runId())
                    .map(stored -> acceptedHandle(requireExact(
                            value, stored.execution(), stored)))
                    .switchIfEmpty(Mono.defer(() -> capabilityExecutors
                            .requireExecutable(workspaceJourney(value.binding().intent()))
                            .then(Mono.defer(() -> Mono.zip(trustedActor(), databaseNow())))
                            .flatMap(tuple -> launchAndBind(
                                    value, tuple.getT2(), tuple.getT1()))));
        });
    }

    private Mono<OfficialRunHandle> launchAndBind(
            StartRunRequest request,
            Instant launchBoundary,
            String requestedBy
    ) {
        WorkspaceCommand command = new WorkspaceCommand(
                requestedBy,
                "Пользователь отдельно подтвердил настоящий запуск плана помощника тестировщика.",
                Map.of(
                        "assistantRunId", request.runId().toString(),
                        "bindingHash", request.binding().bindingHash(),
                        "source", "qa-assistant"
                ),
                authorityCodec.authority(request)
        );
        return workspaceService.startRun(request.scope().workspaceId(), command)
                .flatMap(workspace -> {
                    if (workspace.getLastRunId() == null) {
                        return Mono.error(new IllegalStateException(
                                "QA_ASSISTANT_WORKSPACE_RUN_ID_MISSING"));
                    }
                    return loadExecution(workspace.getLastRunId())
                            .flatMap(execution -> {
                                requireFreshExecution(execution, launchBoundary);
                                return persistBinding(request, execution)
                                        .then(loadBindingByAssistantRun(request.runId()))
                                        .map(stored -> acceptedHandle(requireExact(
                                                request, execution, stored)));
                            });
                });
    }

    private Mono<String> trustedActor() {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .map(this::actor)
                .filter(value -> !value.isBlank())
                .switchIfEmpty(Mono.error(new SecurityException(
                        "QA_ASSISTANT_TRUSTED_RUN_ACTOR_REQUIRED")));
    }

    private String actor(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        return identity.username() == null ? "" : identity.username().trim();
    }

    @Override
    public Mono<OfficialRunProgressClaim> fetchOfficialProgress(OfficialRunHandle handle) {
        return Mono.defer(() -> {
            OfficialRunHandle value = Objects.requireNonNull(handle, "handle");
            if (!PROVIDER.equals(value.provider())) {
                return Mono.error(new IllegalArgumentException(
                        "QA_ASSISTANT_RUN_PROVIDER_UNSUPPORTED"));
            }
            UUID workspaceRunId;
            try {
                workspaceRunId = UUID.fromString(value.externalRunId());
            } catch (IllegalArgumentException error) {
                return Mono.error(new IllegalArgumentException(
                        "QA_ASSISTANT_WORKSPACE_RUN_ID_INVALID", error));
            }
            return loadBindingByWorkspaceRun(workspaceRunId)
                    .flatMap(binding -> {
                        OfficialRunHandle expected = acceptedHandle(binding);
                        if (!expected.equals(value)) {
                            return Mono.error(new SecurityException(
                                    "QA_ASSISTANT_RUN_HANDLE_REBINDING_DENIED"));
                        }
                        return loadEvents(workspaceRunId).collectList()
                                .flatMap(events -> loadResultParts(workspaceRunId).collectList()
                                        .flatMap(parts -> databaseNow().map(now ->
                                                progress(binding, events, parts, now))));
                    });
        });
    }

    private void requireRequest(StartRunRequest request) {
        if (!request.scope().scopeHash().equals(request.binding().scopeHash())
                || !QaAssistantHashing.bindingHash(request.binding())
                .equals(request.binding().bindingHash())
                || !QaAssistantHashing.stepSetHash(request.orderedStepCodes())
                .equals(request.binding().stepSetHash())) {
            throw new SecurityException("QA_ASSISTANT_RUN_REQUEST_BINDING_INVALID");
        }
        for (VerifiedContext context : request.verifiedContext()) {
            if (!context.evidence().verified()
                    || context.evidence().kind() != EvidenceKind.CONTEXT
                    || !context.evidence().scopeHash().equals(request.scope().scopeHash())
                    || !context.evidence().contentHash().equals(context.artifactHash())) {
                throw new SecurityException("QA_ASSISTANT_RUN_CONTEXT_INVALID");
            }
        }
    }

    private Mono<ExecutionRun> loadExecution(UUID runId) {
        return databaseClient.sql("""
                SELECT run.id, run.workspace_id, run.tenant_id, run.project_id,
                       run.session_id, run.route_journey, run.route_snapshot_hash,
                       run.plan_json, run.started_at
                FROM agent_task_workspace_runs run
                WHERE run.id = :runId
                  AND run.execution_kind = 'ROUTE'
                """)
                .bind("runId", runId)
                .map((row, metadata) -> new ExecutionRun(
                        required(row, "id", UUID.class),
                        required(row, "workspace_id", UUID.class),
                        required(row, "tenant_id", String.class),
                        required(row, "project_id", UUID.class),
                        required(row, "session_id", UUID.class),
                        required(row, "route_journey", String.class),
                        required(row, "route_snapshot_hash", String.class),
                        required(row, "plan_json", String.class),
                        required(row, "started_at", Instant.class)
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "QA_ASSISTANT_WORKSPACE_RUN_NOT_FOUND")));
    }

    private Mono<Void> persistBinding(StartRunRequest request, ExecutionRun execution) {
        requireExecutionScope(request, execution);
        String stepsJson = writeSteps(request.orderedStepCodes());
        String contextJson = authorityCodec.writeContext(request.verifiedContext());
        String contextHash = QaAssistantHashing.verifiedContextHash(request.verifiedContext());
        String acceptanceHash = acceptanceHash(request, execution);
        return databaseClient.sql("""
                INSERT INTO agent_qa_assistant_run_bindings(
                    assistant_run_id, workspace_run_id, workspace_id,
                    tenant_id, project_id, session_id, idempotency_key,
                    scope_hash, intent, plan_hash, approval_hash, step_set_hash,
                    binding_hash, ordered_step_codes_json,
                    verified_context_json, verified_context_hash, acceptance_hash,
                    requested_at, accepted_at
                ) VALUES (
                    :assistantRunId, :workspaceRunId, :workspaceId,
                    :tenantId, :projectId, :sessionId, :idempotencyKey,
                    :scopeHash, :intent, :planHash, :approvalHash, :stepSetHash,
                    :bindingHash, :stepCodes,
                    :contextJson, :contextHash, :acceptanceHash,
                    :requestedAt, :acceptedAt
                )
                ON CONFLICT DO NOTHING
                """)
                .bind("assistantRunId", request.runId())
                .bind("workspaceRunId", execution.runId())
                .bind("workspaceId", execution.workspaceId())
                .bind("tenantId", request.scope().tenantId())
                .bind("projectId", request.scope().projectId())
                .bind("sessionId", request.scope().sessionId())
                .bind("idempotencyKey", request.idempotencyKey())
                .bind("scopeHash", request.binding().scopeHash())
                .bind("intent", request.binding().intent().name())
                .bind("planHash", request.binding().planHash())
                .bind("approvalHash", request.binding().approvalHash())
                .bind("stepSetHash", request.binding().stepSetHash())
                .bind("bindingHash", request.binding().bindingHash())
                .bind("stepCodes", stepsJson)
                .bind("contextJson", contextJson)
                .bind("contextHash", contextHash)
                .bind("acceptanceHash", acceptanceHash)
                .bind("requestedAt", request.requestedAt())
                .bind("acceptedAt", execution.startedAt())
                .fetch().rowsUpdated().then();
    }

    private Mono<BindingRow> findBindingByAssistantRun(UUID assistantRunId) {
        return bindingQuery("binding.assistant_run_id = :value", assistantRunId);
    }

    private Mono<BindingRow> loadBindingByAssistantRun(UUID assistantRunId) {
        return findBindingByAssistantRun(assistantRunId)
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "QA_ASSISTANT_RUN_BINDING_NOT_FOUND")));
    }

    private Mono<BindingRow> loadBindingByWorkspaceRun(UUID workspaceRunId) {
        return bindingQuery("binding.workspace_run_id = :value", workspaceRunId)
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "QA_ASSISTANT_RUN_BINDING_NOT_FOUND")));
    }

    private Mono<BindingRow> bindingQuery(String predicate, UUID value) {
        return databaseClient.sql("""
                SELECT binding.assistant_run_id, binding.workspace_run_id,
                       binding.workspace_id, binding.tenant_id, binding.project_id,
                       binding.session_id, binding.idempotency_key, binding.scope_hash,
                       binding.intent, binding.plan_hash, binding.approval_hash,
                       binding.step_set_hash, binding.binding_hash,
                       binding.ordered_step_codes_json,
                       binding.verified_context_json, binding.verified_context_hash,
                       binding.acceptance_hash,
                       binding.requested_at, binding.accepted_at, run.route_journey,
                       run.route_snapshot_hash, run.plan_json, run.started_at
                FROM agent_qa_assistant_run_bindings binding
                JOIN agent_task_workspace_runs run
                  ON run.id = binding.workspace_run_id
                 AND run.execution_kind = 'ROUTE'
                WHERE %s
                """.formatted(predicate))
                .bind("value", value)
                .map((row, metadata) -> binding(row))
                .one();
    }

    private BindingRow binding(Row row) {
        QaIntent intent;
        try {
            intent = QaIntent.valueOf(required(row, "intent", String.class));
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException("QA_ASSISTANT_STORED_INTENT_INVALID", error);
        }
        return new BindingRow(
                required(row, "assistant_run_id", UUID.class),
                required(row, "workspace_run_id", UUID.class),
                required(row, "workspace_id", UUID.class),
                required(row, "tenant_id", String.class),
                required(row, "project_id", UUID.class),
                required(row, "session_id", UUID.class),
                required(row, "idempotency_key", String.class),
                required(row, "scope_hash", String.class),
                intent,
                required(row, "plan_hash", String.class),
                required(row, "approval_hash", String.class),
                required(row, "step_set_hash", String.class),
                required(row, "binding_hash", String.class),
                readSteps(required(row, "ordered_step_codes_json", String.class)),
                authorityCodec.readContext(required(row, "verified_context_json", String.class)),
                required(row, "verified_context_hash", String.class),
                required(row, "acceptance_hash", String.class),
                required(row, "requested_at", Instant.class),
                required(row, "accepted_at", Instant.class),
                required(row, "route_journey", String.class),
                required(row, "route_snapshot_hash", String.class),
                required(row, "plan_json", String.class),
                required(row, "started_at", Instant.class)
        );
    }

    private BindingRow requireExact(
            StartRunRequest request,
            ExecutionRun execution,
            BindingRow stored
    ) {
        RunBinding binding = request.binding();
        boolean exact = stored.assistantRunId().equals(request.runId())
                && stored.workspaceRunId().equals(execution.runId())
                && stored.workspaceId().equals(request.scope().workspaceId())
                && stored.tenantId().equals(request.scope().tenantId())
                && stored.projectId().equals(request.scope().projectId())
                && stored.sessionId().equals(request.scope().sessionId())
                && stored.idempotencyKey().equals(request.idempotencyKey())
                && stored.scopeHash().equals(binding.scopeHash())
                && stored.intent() == binding.intent()
                && stored.planHash().equals(binding.planHash())
                && stored.approvalHash().equals(binding.approvalHash())
                && stored.stepSetHash().equals(binding.stepSetHash())
                && stored.bindingHash().equals(binding.bindingHash())
                && stored.orderedStepCodes().equals(request.orderedStepCodes())
                && stored.verifiedContext().equals(request.verifiedContext())
                && stored.verifiedContextHash().equals(
                        QaAssistantHashing.verifiedContextHash(request.verifiedContext()))
                && stored.requestedAt().equals(request.requestedAt())
                && stored.acceptedAt().equals(execution.startedAt())
                && stored.runStartedAt().equals(execution.startedAt())
                && stored.routeSnapshotHash().equals(execution.routeSnapshotHash())
                && authorityCodec.matchesPlan(request, execution.planJson())
                && stored.acceptanceHash().equals(acceptanceHash(request, execution));
        if (!exact) {
            throw new IllegalStateException("QA_ASSISTANT_RUN_BINDING_REPLAY_MISMATCH");
        }
        requireStoredBinding(stored);
        return stored;
    }

    private void requireExecutionScope(StartRunRequest request, ExecutionRun execution) {
        AssistantScope scope = request.scope();
        if (!execution.workspaceId().equals(scope.workspaceId())
                || !execution.tenantId().equals(scope.tenantId())
                || !execution.projectId().equals(scope.projectId())
                || !execution.sessionId().equals(scope.sessionId())
                || !execution.routeJourney().equals(expectedJourney(request.binding().intent()))) {
            throw new SecurityException("QA_ASSISTANT_WORKSPACE_EXECUTION_SCOPE_MISMATCH");
        }
    }

    private void requireFreshExecution(ExecutionRun execution, Instant launchBoundary) {
        if (execution.startedAt().isBefore(launchBoundary)) {
            throw new SecurityException("QA_ASSISTANT_STALE_WORKSPACE_EXECUTION_DENIED");
        }
    }

    private void requireStoredBinding(BindingRow stored) {
        RunBinding binding = stored.binding();
        AssistantScope scope = stored.scope();
        ExecutionRun execution = stored.execution();
        StartRunRequest request = new StartRunRequest(
                stored.assistantRunId(), stored.idempotencyKey(), scope, binding,
                stored.orderedStepCodes(), stored.verifiedContext(), stored.requestedAt()
        );
        requireRequest(request);
        requireExecutionScope(request, execution);
        if (!authorityCodec.matchesPlan(request, execution.planJson())
                || !stored.verifiedContextHash().equals(
                        QaAssistantHashing.verifiedContextHash(stored.verifiedContext()))
                || !stored.acceptanceHash().equals(acceptanceHash(request, execution))
                || !stored.acceptedAt().equals(stored.runStartedAt())) {
            throw new IllegalStateException("QA_ASSISTANT_STORED_RUN_BINDING_INVALID");
        }
    }

    private OfficialRunHandle acceptedHandle(BindingRow binding) {
        requireStoredBinding(binding);
        EvidenceRef evidence = new EvidenceRef(
                stableId("accepted", binding.assistantRunId()),
                binding.scopeHash(), EvidenceKind.RUN_ACCEPTED,
                binding.bindingHash(), EvidenceIntegrity.VERIFIED,
                PROVIDER, binding.workspaceRunId().toString(), binding.acceptedAt()
        );
        return new OfficialRunHandle(
                PROVIDER, binding.workspaceRunId().toString(), binding.bindingHash(),
                evidence, binding.acceptedAt()
        );
    }

    private OfficialRunProgressClaim progress(
            BindingRow binding,
            List<DurableEvent> durableEvents,
            List<ResultPart> resultParts,
            Instant fetchedAt
    ) {
        requireStoredBinding(binding);
        List<String> actualSteps = actualStepCodes(binding.planJson());
        if (actualSteps.size() < binding.orderedStepCodes().size()) {
            throw new IllegalStateException("QA_ASSISTANT_WORKSPACE_PLAN_TOO_SHORT");
        }
        Map<String, Integer> actualIndexes = new HashMap<>();
        for (int index = 0; index < actualSteps.size(); index++) {
            if (actualIndexes.put(actualSteps.get(index), index) != null) {
                throw new IllegalStateException("QA_ASSISTANT_WORKSPACE_PLAN_DUPLICATE_STEP");
            }
        }

        List<ProgressEvent> events = new ArrayList<>();
        DurableEvent terminal = null;
        for (DurableEvent durable : durableEvents) {
            if (durable.stepId() == null) {
                if (terminalStatus(durable.runStatus())) {
                    terminal = durable;
                }
                continue;
            }
            Integer actualIndex = actualIndexes.get(durable.stepKey());
            if (actualIndex == null) {
                throw new IllegalStateException("QA_ASSISTANT_WORKSPACE_EVENT_STEP_UNKNOWN");
            }
            String qaStep = binding.orderedStepCodes().get(Math.min(
                    actualIndex * binding.orderedStepCodes().size() / actualSteps.size(),
                    binding.orderedStepCodes().size() - 1
            ));
            events.add(progressEvent(
                    events.size() + 1L, qaStep, progressStatus(durable.stepStatus()),
                    progressMessage(durable.stepStatus(), durable, binding), durable, binding
            ));
        }

        if (terminal != null && !"SUCCEEDED".equals(terminal.runStatus())) {
            ProgressStatus status = switch (terminal.runStatus()) {
                case "FAILED" -> ProgressStatus.FAILED;
                default -> ProgressStatus.NOT_EVALUATED;
            };
            String qaStep = firstIncomplete(binding.orderedStepCodes(), events);
            events.add(progressEvent(
                    events.size() + 1L, qaStep, status,
                    terminalMessage(terminal.runStatus()), terminal, binding
            ));
        }

        RunStatus status = terminal == null ? RunStatus.RUNNING : RunStatus.FINISHED;
        Optional<RunOutcome> outcome = status == RunStatus.RUNNING
                ? Optional.empty()
                : Optional.of(expectedOutcome(binding.orderedStepCodes(), events));
        String resultDigest = NO_HASH;
        List<EvidenceRef> resultEvidence = List.of();
        if (terminal != null) {
            resultDigest = resultDigest(binding, terminal, resultParts);
            Instant observedAt = resultParts.stream().map(ResultPart::observedAt)
                    .max(Comparator.naturalOrder()).orElse(terminal.createdAt());
            if (observedAt.isBefore(terminal.createdAt())) {
                observedAt = terminal.createdAt();
            }
            resultEvidence = List.of(new EvidenceRef(
                    stableId("result", terminal.eventId()), binding.scopeHash(),
                    EvidenceKind.RUN_RESULT, resultDigest, EvidenceIntegrity.VERIFIED,
                    PROVIDER, binding.workspaceRunId().toString(), observedAt
            ));
        }
        return new OfficialRunProgressClaim(
                acceptedHandle(binding), binding.binding(), List.copyOf(events), status,
                outcome, resultDigest, resultEvidence, fetchedAt
        );
    }

    private Flux<DurableEvent> loadEvents(UUID runId) {
        return databaseClient.sql("""
                SELECT event.sequence_no, event.event_id, event.step_id,
                       COALESCE(step.step_key, 'RUN') AS step_key,
                       event.event_type, event.run_status, event.step_status,
                       event.receipt_id,
                       COALESCE(receipt.receipt_digest, :emptyHash) AS receipt_digest,
                       result_artifact.payload_json AS result_payload_json,
                       event.details_json, event.created_at
                FROM agent_task_workspace_step_events event
                LEFT JOIN agent_task_workspace_run_steps step ON step.id = event.step_id
                LEFT JOIN agent_task_workspace_step_receipts receipt
                  ON receipt.receipt_id = event.receipt_id
                LEFT JOIN agent_task_workspace_execution_artifacts result_artifact
                  ON result_artifact.run_id = receipt.run_id
                 AND result_artifact.step_id = receipt.step_id
                 AND result_artifact.task_id = receipt.task_id
                 AND result_artifact.artifact_type = 'WORKSPACE_STEP_RESULT'
                 AND result_artifact.content_hash = receipt.output_hash
                WHERE event.run_id = :runId
                ORDER BY event.sequence_no
                """)
                .bind("emptyHash", NO_HASH)
                .bind("runId", runId)
                .map((row, metadata) -> new DurableEvent(
                        required(row, "sequence_no", Long.class),
                        required(row, "event_id", UUID.class),
                        row.get("step_id", UUID.class),
                        required(row, "step_key", String.class),
                        required(row, "event_type", String.class),
                        row.get("run_status", String.class),
                        row.get("step_status", String.class),
                        row.get("receipt_id", UUID.class),
                        required(row, "receipt_digest", String.class),
                        row.get("result_payload_json", String.class),
                        required(row, "details_json", String.class),
                        required(row, "created_at", Instant.class)
                ))
                .all();
    }

    private Flux<ResultPart> loadResultParts(UUID runId) {
        return databaseClient.sql("""
                SELECT 'receipt' AS part_kind, receipt_id::TEXT AS part_id,
                       receipt_digest AS part_hash, verified_at AS observed_at
                FROM agent_task_workspace_step_receipts
                WHERE run_id = :runId
                UNION ALL
                SELECT 'artifact' AS part_kind, artifact_id::TEXT AS part_id,
                       content_hash AS part_hash, created_at AS observed_at
                FROM agent_task_workspace_execution_artifacts
                WHERE run_id = :runId
                ORDER BY part_kind, part_id
                """)
                .bind("runId", runId)
                .map((row, metadata) -> new ResultPart(
                        required(row, "part_kind", String.class),
                        required(row, "part_id", String.class),
                        required(row, "part_hash", String.class),
                        required(row, "observed_at", Instant.class)
                ))
                .all();
    }

    private Mono<Instant> databaseNow() {
        return databaseClient.sql("SELECT clock_timestamp() AS database_now")
                .map((row, metadata) -> required(row, "database_now", Instant.class))
                .one();
    }

    private ProgressEvent progressEvent(
            long sequence,
            String qaStep,
            ProgressStatus status,
            String message,
            DurableEvent durable,
            BindingRow binding
    ) {
        String artifactHash = durableEventHash(binding, durable);
        EvidenceRef evidence = new EvidenceRef(
                durable.eventId(), binding.scopeHash(), EvidenceKind.RUN_EVENT,
                artifactHash, EvidenceIntegrity.VERIFIED, PROVIDER,
                binding.workspaceRunId() + ":" + durable.stepKey(), durable.createdAt()
        );
        ProgressEvent draft = new ProgressEvent(
                sequence, qaStep, status, message, artifactHash, evidence,
                durable.createdAt(), NO_HASH
        );
        return new ProgressEvent(
                draft.sequence(), draft.stepCode(), draft.status(), draft.message(),
                draft.eventArtifactHash(), draft.evidence(), draft.occurredAt(),
                QaAssistantHashing.progressEventHash(draft)
        );
    }

    private String durableEventHash(BindingRow binding, DurableEvent event) {
        return QaAssistantHashing.derivedHash("workspace-execution-event-v1", List.of(
                binding.workspaceRunId().toString(), Long.toString(event.sequenceNo()),
                event.eventId().toString(), event.stepKey(), event.eventType(),
                nullToEmpty(event.runStatus()), nullToEmpty(event.stepStatus()),
                event.receiptId() == null ? "" : event.receiptId().toString(),
                event.receiptDigest(),
                QaAssistantHashing.derivedHash("workspace-event-details-v1", List.of(event.detailsJson())),
                event.createdAt().toString()
        ));
    }

    private String resultDigest(
            BindingRow binding,
            DurableEvent terminal,
            List<ResultPart> parts
    ) {
        List<String> values = new ArrayList<>();
        values.add(binding.workspaceRunId().toString());
        values.add(terminal.eventId().toString());
        values.add(nullToEmpty(terminal.runStatus()));
        values.add(durableEventHash(binding, terminal));
        parts.stream().sorted(Comparator.comparing(ResultPart::stableKey))
                .forEach(part -> values.add(part.stableKey() + ":" + part.hash()));
        return QaAssistantHashing.derivedHash("workspace-execution-result-v1", values);
    }

    private List<String> actualStepCodes(String planJson) {
        try {
            JsonNode steps = objectMapper.readTree(planJson).path("steps");
            if (!steps.isArray() || steps.isEmpty()) {
                throw new IllegalStateException("QA_ASSISTANT_WORKSPACE_PLAN_STEPS_MISSING");
            }
            List<String> result = new ArrayList<>();
            for (JsonNode step : steps) {
                String key = step.path("stepKey").asText("").trim();
                if (key.isEmpty()) {
                    throw new IllegalStateException("QA_ASSISTANT_WORKSPACE_PLAN_STEP_INVALID");
                }
                result.add(key);
            }
            return List.copyOf(result);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("QA_ASSISTANT_WORKSPACE_PLAN_INVALID", error);
        }
    }

    private String acceptanceHash(StartRunRequest request, ExecutionRun execution) {
        List<String> values = new ArrayList<>(List.of(
                request.runId().toString(), execution.runId().toString(),
                execution.workspaceId().toString(), request.scope().scopeHash(),
                request.binding().bindingHash(), execution.routeJourney(),
                execution.routeSnapshotHash()));
        if (!request.verifiedContext().isEmpty()) {
            values.add(QaAssistantHashing.verifiedContextHash(request.verifiedContext()));
        }
        values.add(request.requestedAt().toString());
        values.add(execution.startedAt().toString());
        return QaAssistantHashing.derivedHash("workspace-run-acceptance-v1", values);
    }

    private String expectedJourney(QaIntent intent) {
        return workspaceJourney(intent).name();
    }

    private WorkspaceJourney workspaceJourney(QaIntent intent) {
        return switch (intent) {
            case J1_REQUIREMENTS_TO_TESTS -> WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS;
            case J2_CHANGE_TO_REGRESSION -> WorkspaceJourney.J2_IMPACT_REGRESSION;
            case J3_FAILURE_TO_DEFECT -> WorkspaceJourney.J3_FAILURE_TRIAGE;
            case J4_EXPLORATORY_UI -> WorkspaceJourney.J4_EXPLORATORY_UI;
            case J5_API_ACCESS_SECURITY -> WorkspaceJourney.J5_SECURITY_REVIEW;
            case J6_SAFE_TEST_DATA -> WorkspaceJourney.J6_TEST_DATA;
            case J7_RELEASE_READINESS -> WorkspaceJourney.J7_RELEASE_GATE;
        };
    }

    private ProgressStatus progressStatus(String status) {
        if (status == null) {
            throw new IllegalStateException("QA_ASSISTANT_WORKSPACE_STEP_STATUS_MISSING");
        }
        return switch (status) {
            case "SUCCEEDED" -> ProgressStatus.COMPLETED;
            case "FAILED" -> ProgressStatus.FAILED;
            case "CANCELLED", "TIMED_OUT", "SKIPPED" -> ProgressStatus.NOT_EVALUATED;
            case "BLOCKED", "QUEUED", "CLAIMED", "RUNNING", "WAITING_APPROVAL" -> ProgressStatus.STARTED;
            default -> throw new IllegalStateException("QA_ASSISTANT_WORKSPACE_STEP_STATUS_UNKNOWN");
        };
    }

    private String progressMessage(String status, DurableEvent event, BindingRow binding) {
        return switch (status) {
            case "SUCCEEDED" -> "Проверенный шаг завершён";
            case "FAILED" -> "Шаг завершился подтверждённой ошибкой";
            case "CANCELLED" -> "Шаг отменён";
            case "TIMED_OUT" -> "Время шага истекло";
            case "SKIPPED" -> notEvaluatedMessage(event.resultPayloadJson());
            case "BLOCKED" -> "Шаг ожидает завершения зависимости";
            case "WAITING_APPROVAL" -> WorkspaceJourney.J2_IMPACT_REGRESSION.name()
                    .equals(binding.routeJourney())
                    ? "Шаг ожидает независимого подтверждения запуска регрессионных проверок"
                    : "Шаг ожидает независимого одобрения публикации";
            case "QUEUED" -> "Шаг поставлен в надёжную очередь";
            case "CLAIMED" -> "Исполнитель получил шаг";
            case "RUNNING" -> "Шаг выполняется";
            default -> "Состояние шага неизвестно";
        };
    }

    private String notEvaluatedMessage(String resultPayloadJson) {
        if (resultPayloadJson == null || resultPayloadJson.isBlank()) {
            return "Шаг не оценён";
        }
        try {
            String reason = objectMapper.readTree(resultPayloadJson)
                    .path("failureCode").asText("").trim();
            if (!reason.matches("[A-Z0-9][A-Z0-9._:-]{0,159}")) {
                return "Шаг не оценён";
            }
            return switch (reason) {
                case "J2_CI_APPROVAL_REJECTED" ->
                        "Запуск регрессионных проверок отклонён согласующим (J2_CI_APPROVAL_REJECTED)";
                case "AFFECTED_TESTS_MISSING" ->
                        "Не найдены подходящие регрессионные тесты (AFFECTED_TESTS_MISSING)";
                case "PLAN_NOT_EVALUATED" ->
                        "План регрессионных проверок не удалось оценить (PLAN_NOT_EVALUATED)";
                default -> "Шаг не оценён: " + reason;
            };
        } catch (JsonProcessingException error) {
            return "Шаг не оценён";
        }
    }

    private String terminalMessage(String status) {
        return switch (status) {
            case "FAILED" -> "Настоящий запуск завершился ошибкой";
            case "CANCELLED" -> "Настоящий запуск отменён";
            case "TIMED_OUT" -> "Время настоящего запуска истекло";
            case "SKIPPED" -> "Настоящий запуск не был оценён";
            default -> "Настоящий запуск завершён без доказанного результата";
        };
    }

    private boolean terminalStatus(String status) {
        return status != null && List.of(
                "SUCCEEDED", "FAILED", "CANCELLED", "TIMED_OUT", "SKIPPED"
        ).contains(status);
    }

    private String firstIncomplete(List<String> steps, List<ProgressEvent> events) {
        Map<String, ProgressStatus> latest = new LinkedHashMap<>();
        events.forEach(event -> latest.put(event.stepCode(), event.status()));
        return steps.stream()
                .filter(step -> latest.get(step) != ProgressStatus.COMPLETED)
                .findFirst().orElse(steps.getLast());
    }

    private RunOutcome expectedOutcome(List<String> steps, List<ProgressEvent> events) {
        Map<String, ProgressStatus> latest = new HashMap<>();
        events.forEach(event -> latest.put(event.stepCode(), event.status()));
        if (events.stream().anyMatch(event -> event.status() == ProgressStatus.FAILED)) {
            return RunOutcome.FAILED;
        }
        boolean allCompleted = steps.stream()
                .allMatch(step -> latest.get(step) == ProgressStatus.COMPLETED);
        return allCompleted ? RunOutcome.PASSED : RunOutcome.NOT_EVALUATED;
    }

    private String writeSteps(List<String> steps) {
        try {
            return objectMapper.writeValueAsString(steps);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("QA_ASSISTANT_STEP_CODES_CANNOT_BE_ENCODED", error);
        }
    }

    private List<String> readSteps(String json) {
        try {
            List<String> steps = objectMapper.readValue(json, STRING_LIST);
            if (steps == null || steps.isEmpty() || steps.size() > 64
                    || steps.stream().anyMatch(value -> value == null || value.isBlank())
                    || steps.stream().distinct().count() != steps.size()) {
                throw new IllegalStateException("QA_ASSISTANT_STORED_STEP_CODES_INVALID");
            }
            return List.copyOf(steps);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("QA_ASSISTANT_STORED_STEP_CODES_INVALID", error);
        }
    }

    private UUID stableId(String kind, UUID id) {
        return UUID.nameUUIDFromBytes(
                ("qa-assistant:" + kind + ":" + id).getBytes(StandardCharsets.UTF_8));
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException("QA_ASSISTANT_DATABASE_VALUE_MISSING:" + column);
        }
        return value;
    }

    private record ExecutionRun(
            UUID runId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId,
            String routeJourney,
            String routeSnapshotHash,
            String planJson,
            Instant startedAt
    ) { }

    private record BindingRow(
            UUID assistantRunId,
            UUID workspaceRunId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId,
            String idempotencyKey,
            String scopeHash,
            QaIntent intent,
            String planHash,
            String approvalHash,
            String stepSetHash,
            String bindingHash,
            List<String> orderedStepCodes,
            List<VerifiedContext> verifiedContext,
            String verifiedContextHash,
            String acceptanceHash,
            Instant requestedAt,
            Instant acceptedAt,
            String routeJourney,
            String routeSnapshotHash,
            String planJson,
            Instant runStartedAt
    ) {
        AssistantScope scope() {
            return new AssistantScope(tenantId, projectId, sessionId, workspaceId);
        }

        RunBinding binding() {
            return new RunBinding(
                    scopeHash, intent, planHash, approvalHash, stepSetHash, bindingHash);
        }

        ExecutionRun execution() {
            return new ExecutionRun(
                    workspaceRunId, workspaceId, tenantId, projectId, sessionId,
                    routeJourney, routeSnapshotHash, planJson, runStartedAt);
        }
    }

    private record DurableEvent(
            long sequenceNo,
            UUID eventId,
            UUID stepId,
            String stepKey,
            String eventType,
            String runStatus,
            String stepStatus,
            UUID receiptId,
            String receiptDigest,
            String resultPayloadJson,
            String detailsJson,
            Instant createdAt
    ) { }

    private record ResultPart(
            String kind,
            String id,
            String hash,
            Instant observedAt
    ) {
        String stableKey() {
            return kind + ":" + id;
        }
    }
}
