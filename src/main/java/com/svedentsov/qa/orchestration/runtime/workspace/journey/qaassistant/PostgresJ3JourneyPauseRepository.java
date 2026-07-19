package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DefectDraft;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.JourneySnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunBinding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.*;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** PostgreSQL ledger for J3 pauses, decisions, resumptions and selected-run handles. */
@Repository
public class PostgresJ3JourneyPauseRepository {

    private final DatabaseClient database;
    private final ObjectMapper mapper;

    public PostgresJ3JourneyPauseRepository(DatabaseClient database, ObjectMapper mapper) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper").copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    public Mono<StoredPause> register(CreatePause command) {
        CreatePause value = Objects.requireNonNull(command, "command");
        RegisterCommand target = value.command();
        DatabaseClient.GenericExecuteSpec query = database.sql("""
                SELECT pause_id FROM register_j3_journey_pause(
                    :pauseId, :titleArtifactId, :descriptionArtifactId,
                    :workspaceId, :runId, :stepId, :requestId, :approvalId,
                    :tenantId, :projectId, :sessionId, :phase,
                    :snapshotHash, :snapshotJson, :targetHash, :targetJson,
                    :draftHash, :draftJson, :titleText, :descriptionText
                )
                """)
                .bind("pauseId", value.pauseId())
                .bind("titleArtifactId", value.titleArtifactId())
                .bind("descriptionArtifactId", value.descriptionArtifactId())
                .bind("workspaceId", target.workspaceId())
                .bind("runId", target.runId())
                .bind("stepId", target.stepId())
                .bind("requestId", target.requestId())
                .bind("approvalId", target.approvalId())
                .bind("tenantId", target.scope().tenantId())
                .bind("projectId", target.scope().projectId())
                .bind("sessionId", target.scope().sessionId())
                .bind("phase", target.phase().name())
                .bind("snapshotHash", target.snapshot().snapshotHash())
                .bind("snapshotJson", value.snapshotJson())
                .bind("targetHash", value.targetHash())
                .bind("targetJson", value.targetJson());
        query = bindOptional(query, "draftHash", value.draft().map(DefectDraft::draftHash), String.class);
        query = bindOptional(query, "draftJson", value.draftJson(), String.class);
        query = bindOptional(query, "titleText", value.title(), String.class);
        query = bindOptional(query, "descriptionText", value.description(), String.class);
        return query.map((row, metadata) -> required(row, "pause_id", UUID.class))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException("J3_PAUSE_NOT_REGISTERED")))
                .flatMap(this::find)
                .switchIfEmpty(Mono.error(new IllegalStateException("J3_PAUSE_NOT_FOUND_AFTER_REGISTER")));
    }

    public Mono<StoredPause> find(UUID pauseId) {
        if (pauseId == null) return Mono.empty();
        return database.sql("""
                SELECT pause.*, task.status AS task_status,
                       title.content_text AS title_text,
                       description.content_text AS description_text,
                       decision.decision_id, decision.decision,
                       decision.decided_by, decision.evidence_hash,
                       decision.selected_source_run_id,
                       decision.selected_source_digest,
                       decision.selected_run_json,
                       decision.decided_at, decision.decision_hash,
                       clock_timestamp() AS database_now
                FROM agent_j3_journey_pauses pause
                JOIN agent_runtime_tasks task ON task.id = pause.task_id
                LEFT JOIN agent_j3_protected_text_artifacts title
                  ON title.artifact_id = pause.title_artifact_id
                LEFT JOIN agent_j3_protected_text_artifacts description
                  ON description.artifact_id = pause.description_artifact_id
                LEFT JOIN agent_j3_journey_pause_decisions decision
                  ON decision.pause_id = pause.pause_id
                WHERE pause.pause_id = :pauseId
                  AND pause.target_hash = encode(digest(
                      convert_to(pause.target_json, 'UTF8'), 'sha256'), 'hex')
                  AND (decision.decision_id IS NULL OR
                       decision.decision_hash = j3_pause_decision_hash(
                           decision.decision_id, decision.pause_id,
                           pause.approval_id, pause.target_hash,
                           decision.decision, decision.decided_by,
                           decision.reason_hash, decision.evidence_hash,
                           decision.selected_source_run_id,
                           decision.selected_source_digest,
                           decision.selected_run_json,
                           decision.idempotency_key, decision.decided_at))
                """)
                .bind("pauseId", pauseId)
                .map((row, metadata) -> stored(row))
                .one();
    }

    public Mono<StoredPause> findByAssistantRun(
            UUID assistantRunId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId
    ) {
        return database.sql("""
                SELECT pause.pause_id
                FROM agent_j3_journey_pauses pause
                JOIN agent_qa_assistant_run_bindings binding
                  ON binding.workspace_run_id = pause.run_id
                WHERE binding.assistant_run_id = :assistantRunId
                  AND binding.workspace_id = :workspaceId
                  AND binding.tenant_id = :tenantId
                  AND binding.project_id = :projectId
                  AND binding.session_id = :sessionId
                  AND pause.workspace_id = :workspaceId
                ORDER BY pause.created_at DESC, pause.pause_id DESC
                LIMIT 1
                """)
                .bind("assistantRunId", Objects.requireNonNull(assistantRunId, "assistantRunId"))
                .bind("workspaceId", Objects.requireNonNull(workspaceId, "workspaceId"))
                .bind("tenantId", text(tenantId, "tenantId", 120))
                .bind("projectId", Objects.requireNonNull(projectId, "projectId"))
                .bind("sessionId", Objects.requireNonNull(sessionId, "sessionId"))
                .map((row, metadata) -> required(row, "pause_id", UUID.class))
                .one()
                .flatMap(this::find);
    }

    public Mono<Boolean> belongsToScope(
            UUID pauseId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId
    ) {
        return database.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM agent_j3_journey_pauses pause
                    WHERE pause.pause_id = :pauseId
                      AND pause.workspace_id = :workspaceId
                      AND pause.tenant_id = :tenantId
                      AND pause.project_id = :projectId
                      AND pause.session_id = :sessionId
                ) AS exact_scope
                """)
                .bind("pauseId", Objects.requireNonNull(pauseId, "pauseId"))
                .bind("workspaceId", Objects.requireNonNull(workspaceId, "workspaceId"))
                .bind("tenantId", text(tenantId, "tenantId", 120))
                .bind("projectId", Objects.requireNonNull(projectId, "projectId"))
                .bind("sessionId", Objects.requireNonNull(sessionId, "sessionId"))
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("exact_scope", Boolean.class)))
                .one()
                .defaultIfEmpty(false);
    }

    public Mono<StoredPause> findByRequest(UUID requestId, Phase phase) {
        return database.sql("""
                SELECT pause_id FROM agent_j3_journey_pauses
                WHERE request_id = :requestId AND phase = :phase
                """)
                .bind("requestId", Objects.requireNonNull(requestId, "requestId"))
                .bind("phase", Objects.requireNonNull(phase, "phase").name())
                .map((row, metadata) -> required(row, "pause_id", UUID.class))
                .one()
                .flatMap(this::find);
    }

    public Mono<StoredPause> decide(StoreDecision command) {
        StoreDecision value = Objects.requireNonNull(command, "command");
        DecisionCommand decision = value.command();
        Optional<J3RunContextContracts.CompletedRun> selected = value.selectedRun();
        DatabaseClient.GenericExecuteSpec query = database.sql("""
                SELECT decision_id FROM decide_j3_journey_pause(
                    :decisionId, :pauseId, :approvalId, :decision,
                    :decidedBy, :reasonHash, :evidenceHash,
                    :selectedSourceRunId, :selectedSourceDigest,
                    :selectedRunJson, :idempotencyKey
                )
                """)
                .bind("decisionId", value.decisionId())
                .bind("pauseId", decision.pauseId())
                .bind("approvalId", decision.approvalId())
                .bind("decision", decision.decision().name())
                .bind("decidedBy", value.decidedBy())
                .bind("reasonHash", value.reasonHash())
                .bind("evidenceHash", value.evidenceHash())
                .bind("idempotencyKey", decision.idempotencyKey());
        query = bindOptional(query, "selectedSourceRunId",
                selected.map(J3RunContextContracts.CompletedRun::sourceRunId), UUID.class);
        query = bindOptional(query, "selectedSourceDigest",
                selected.map(J3RunContextContracts.CompletedRun::sourceDigest), String.class);
        query = bindOptional(query, "selectedRunJson", value.selectedRunJson(), String.class);
        return query.map((row, metadata) -> required(row, "decision_id", UUID.class))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException("J3_DECISION_NOT_STORED")))
                .then(find(decision.pauseId()))
                .switchIfEmpty(Mono.error(new IllegalStateException("J3_PAUSE_NOT_FOUND_AFTER_DECISION")));
    }

    public Mono<WaitResult> waitForDecision(WaitCommand command) {
        WaitCommand value = Objects.requireNonNull(command, "command");
        return database.sql("""
                SELECT task_status, decision_state FROM wait_j3_journey_pause(
                    :pauseId, :taskId, :workerId, :fencingToken)
                """)
                .bind("pauseId", value.pauseId())
                .bind("taskId", value.taskId())
                .bind("workerId", value.workerId())
                .bind("fencingToken", value.fencingToken())
                .map((row, metadata) -> new WaitResult(
                        required(row, "task_status", String.class),
                        DecisionState.valueOf(required(row, "decision_state", String.class))))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException("J3_PAUSE_WAIT_NOT_STORED")));
    }

    public Mono<SelectedRunHandle> createSelectedHandle(
            UUID handleId,
            UUID requestId,
            Phase phase,
            RunBinding binding,
            String bindingJson
    ) {
        return database.sql("""
                SELECT handle_id, request_id, phase, source_run_id,
                       source_digest, binding_json, accepted_at
                FROM create_j3_selected_run_handle(
                    :handleId, :requestId, :phase,
                    :bindingHash, :bindingJson)
                """)
                .bind("handleId", Objects.requireNonNull(handleId, "handleId"))
                .bind("requestId", Objects.requireNonNull(requestId, "requestId"))
                .bind("phase", Objects.requireNonNull(phase, "phase").name())
                .bind("bindingHash", Objects.requireNonNull(binding, "binding").bindingHash())
                .bind("bindingJson", text(bindingJson, "bindingJson", 65_536))
                .map((row, metadata) -> new SelectedRunHandle(
                        required(row, "handle_id", UUID.class),
                        required(row, "request_id", UUID.class),
                        Phase.valueOf(required(row, "phase", String.class)),
                        required(row, "source_run_id", UUID.class),
                        required(row, "source_digest", String.class),
                        decode(required(row, "binding_json", String.class), RunBinding.class),
                        required(row, "accepted_at", Instant.class)))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException("J3_SELECTED_RUN_HANDLE_NOT_CREATED")));
    }

    public Mono<SelectedRunHandle> findSelectedHandle(UUID handleId) {
        return database.sql("""
                SELECT handle_id, request_id, phase, source_run_id,
                       source_digest, binding_json, accepted_at
                FROM agent_j3_selected_run_handles
                WHERE handle_id = :handleId
                  AND binding_json_hash = encode(digest(
                      convert_to(binding_json, 'UTF8'), 'sha256'), 'hex')
                """)
                .bind("handleId", Objects.requireNonNull(handleId, "handleId"))
                .map((row, metadata) -> new SelectedRunHandle(
                        required(row, "handle_id", UUID.class),
                        required(row, "request_id", UUID.class),
                        Phase.valueOf(required(row, "phase", String.class)),
                        required(row, "source_run_id", UUID.class),
                        required(row, "source_digest", String.class),
                        decode(required(row, "binding_json", String.class), RunBinding.class),
                        required(row, "accepted_at", Instant.class)))
                .one();
    }

    public Mono<ProtectedText> readProtected(UUID artifactId) {
        return database.sql("""
                SELECT artifact_id, workspace_id, scope_hash, role,
                       media_type, content_hash, content_text, created_at
                FROM agent_j3_protected_text_artifacts
                WHERE artifact_id = :artifactId
                  AND content_hash = encode(digest(
                      convert_to(content_text, 'UTF8'), 'sha256'), 'hex')
                """)
                .bind("artifactId", Objects.requireNonNull(artifactId, "artifactId"))
                .map((row, metadata) -> new ProtectedText(
                        required(row, "artifact_id", UUID.class),
                        required(row, "workspace_id", UUID.class),
                        required(row, "scope_hash", String.class),
                        required(row, "role", String.class),
                        required(row, "media_type", String.class),
                        required(row, "content_hash", String.class),
                        required(row, "content_text", String.class),
                        required(row, "created_at", Instant.class)))
                .one();
    }

    private StoredPause stored(Row row) {
        Phase phase = Phase.valueOf(required(row, "phase", String.class));
        Optional<DefectDraft> draft = optional(row, "draft_json", String.class)
                .map(json -> decode(json, DefectDraft.class));
        Optional<String> title = optional(row, "title_text", String.class);
        Optional<String> description = optional(row, "description_text", String.class);
        Optional<J3RunContextContracts.CompletedRun> selected = optional(
                row, "selected_run_json", String.class)
                .map(json -> decode(json, J3RunContextContracts.CompletedRun.class));
        Optional<StoredDecision> decision = optional(row, "decision_id", UUID.class)
                .map(decisionId -> new StoredDecision(
                        decisionId,
                        required(row, "pause_id", UUID.class),
                        required(row, "approval_id", UUID.class),
                        UserDecision.valueOf(required(row, "decision", String.class)),
                        required(row, "decided_by", String.class),
                        required(row, "evidence_hash", String.class),
                        optional(row, "selected_source_run_id", UUID.class),
                        optional(row, "selected_source_digest", String.class),
                        selected,
                        required(row, "decided_at", Instant.class),
                        required(row, "decision_hash", String.class)));
        DecisionState state = decision.map(value -> DecisionState.valueOf(
                value.decision().name())).orElse(DecisionState.PENDING);
        Optional<DraftView> draftView = draft.map(value -> new DraftView(
                value.draftHash(), value.trackerProject(), value.issueType(),
                value.severity().name(), title.orElseThrow(), description.orElseThrow()));
        Optional<SelectedRunView> selectedView = selected.map(value -> {
            var option = value.option();
            var binding = value.authoritativeRun().binding();
            return new SelectedRunView(option.runRef(), option.title(), option.status().name(),
                    binding.commitHash(), binding.configurationHash(), option.totalTests(),
                    option.passedTests(), option.failedTests(), option.completedAt());
        });
        PauseView view = new PauseView(
                required(row, "pause_id", UUID.class),
                required(row, "workspace_id", UUID.class),
                required(row, "run_id", UUID.class),
                required(row, "step_id", UUID.class),
                required(row, "task_id", UUID.class),
                required(row, "request_id", UUID.class),
                required(row, "approval_id", UUID.class), phase,
                required(row, "snapshot_hash", String.class),
                required(row, "target_hash", String.class),
                required(row, "requested_by", String.class),
                required(row, "created_at", Instant.class),
                required(row, "task_status", String.class), state,
                decision.map(StoredDecision::decidedBy),
                decision.map(StoredDecision::decidedAt), draftView, selectedView,
                required(row, "database_now", Instant.class));
        Scope scope = new Scope(required(row, "tenant_id", String.class),
                required(row, "project_id", UUID.class),
                required(row, "session_id", UUID.class));
        JourneySnapshot snapshot = decode(
                required(row, "snapshot_json", String.class), JourneySnapshot.class);
        return new StoredPause(view, scope, snapshot, draft, title, description, decision);
    }

    private <T> T decode(String json, Class<T> type) {
        try {
            return mapper.readValue(json, type);
        } catch (Exception error) {
            throw new IllegalStateException("J3_PAUSE_JSON_INVALID:" + type.getSimpleName(), error);
        }
    }

    private static <T> Optional<T> optional(Row row, String column, Class<T> type) {
        return Optional.ofNullable(row.get(column, type));
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) throw new IllegalStateException("J3 database value missing: " + column);
        return value;
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindOptional(
            DatabaseClient.GenericExecuteSpec query,
            String name,
            Optional<T> value,
            Class<T> type
    ) {
        return value.isPresent() ? query.bind(name, value.orElseThrow()) : query.bindNull(name, type);
    }

    private static String text(String value, String field, int max) {
        String result = Objects.requireNonNull(value, field).strip();
        if (result.isEmpty() || result.length() > max || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }

    public record ProtectedText(
            UUID artifactId,
            UUID workspaceId,
            String scopeHash,
            String role,
            String mediaType,
            String contentHash,
            String content,
            Instant createdAt
    ) { }
}
