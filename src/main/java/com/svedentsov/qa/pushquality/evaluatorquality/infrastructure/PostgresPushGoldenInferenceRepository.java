package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceProtocol;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.SERVICE_UNAVAILABLE;

/** Short database transactions surround dispatch; no transaction remains open during HTTP. */
@Repository
public class PostgresPushGoldenInferenceRepository implements PushGoldenInferencePort {
    private final DatabaseClient database;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenInferenceRepository(DatabaseClient database, ReactiveTransactionManager manager) {
        this.database = database;
        this.transactions = TransactionalOperator.create(manager);
    }

    @Override
    public Mono<Operation> prepare(Lease lease, Request request) {
        return safe(transactions.transactional(Mono.defer(() -> {
            Binding b = request.binding();
            if (!lease.projectId().equals(b.projectId()) || !lease.programId().equals(b.programId()))
                return Mono.error(conflict("GOLDEN_INFERENCE_SCOPE_MISMATCH"));
            return requireLease(lease)
                .then(find(b.projectId(), request.operationId()))
                .flatMap(existing -> existing.fingerprint().equals(request.fingerprint())
                    ? Mono.just(existing) : Mono.error(conflict("GOLDEN_INFERENCE_IDENTITY_DRIFT")))
                .switchIfEmpty(Mono.defer(() -> requireAuthority(request.binding(), request.settings())
                    .then(requireFrozenSettings(lease,request)).then(requirePreviousAttempt(request)).then(insert(lease, request))));
        })));
    }

    private Mono<Void> requireFrozenSettings(Lease lease,Request request) {
        Binding binding=request.binding();
        Settings settings=request.settings();
        return database.sql("""
                SELECT settings_hash FROM push_quality_golden_inference_settings
                WHERE run_id=:run AND project_id=:project AND program_id=:program AND golden_dataset_id=:dataset
                    AND role=:role AND principal_grant_id=:grant AND provider=:provider AND model=:model
                    AND context_tokens=:context AND maximum_output_tokens=:output AND temperature=:temperature AND timeout_seconds=:timeout
                """).bind("run",lease.runId()).bind("project",binding.projectId()).bind("program",binding.programId())
            .bind("dataset",binding.goldenDatasetId()).bind("role",binding.role()).bind("grant",binding.principalGrantId())
            .bind("provider",settings.provider()).bind("model",settings.model()).bind("context",settings.contextTokens())
            .bind("output",settings.maximumOutputTokens()).bind("temperature",settings.temperature()).bind("timeout",settings.timeoutSeconds())
            .map((row,ignored)->row.get("settings_hash",String.class)).one()
            .switchIfEmpty(Mono.error(conflict("GOLDEN_INFERENCE_SETTINGS_NOT_FROZEN"))).then();
    }

    private Mono<Void> requirePreviousAttempt(Request request) {
        Binding b = request.binding();
        if (b.attempt() == 1) return Mono.empty();
        // Only a recorded, known rejected response permits the next bounded attempt.
        return database.sql("""
                SELECT id FROM push_quality_golden_inference_operations
                 WHERE project_id=:project AND program_id=:program AND golden_dataset_id=:dataset
                   AND stage=:stage AND role=:role AND packet_key=:packet AND attempt=:previous
                   AND state='REJECTED'
                """)
            .bind("project", b.projectId()).bind("program", b.programId()).bind("dataset", b.goldenDatasetId())
            .bind("stage", b.stage()).bind("role", b.role()).bind("packet", b.packetKey())
            .bind("previous", b.attempt() - 1).map((row, ignored) -> row.get("id", UUID.class)).one()
            .switchIfEmpty(Mono.error(conflict("GOLDEN_INFERENCE_RETRY_NOT_ADMISSIBLE"))).then();
    }

    private Mono<Operation> insert(Lease lease, Request request) {
        Binding b = request.binding();
        Settings s = request.settings();
        return database.sql("""
                INSERT INTO push_quality_golden_inference_operations(
                    id, project_id, program_id, golden_dataset_id, evaluator_code, evaluator_version_id,
                    stage, role, packet_key, attempt, principal_grant_id, request_fingerprint, authority_manifest_hash, references_hash,
                    provider, model, context_tokens, maximum_output_tokens, temperature, timeout_seconds,
                    protocol_version, state, original_run_id)
                SELECT :id, :project, :program, d.id, d.evaluator_code, :version,
                    :stage, :role, :packet, :attempt, :grant, :fingerprint, :authority, :references,
                    :provider, :model, :context, :output, :temperature, :timeout, :protocol, 'PREPARED', :run
                  FROM push_quality_golden_datasets d
                 WHERE d.id=:dataset AND d.project_id=:project AND d.program_id=:program
                   AND d.evaluator_code=:evaluator
                """)
            .bind("id", request.operationId()).bind("project", b.projectId()).bind("program", b.programId())
            .bind("dataset", b.goldenDatasetId()).bind("evaluator", b.evaluatorCode()).bind("version", b.evaluatorVersionId())
            .bind("stage", b.stage()).bind("role", b.role()).bind("packet", b.packetKey()).bind("attempt", b.attempt())
            .bind("grant", b.principalGrantId())
            .bind("fingerprint", request.fingerprint()).bind("authority", b.authorityManifestHash())
            .bind("references", b.referencesHash()).bind("provider", s.provider()).bind("model", s.model())
            .bind("context", s.contextTokens()).bind("output", s.maximumOutputTokens())
            .bind("temperature", s.temperature()).bind("timeout", s.timeoutSeconds())
            .bind("protocol", PushGoldenInferenceProtocol.VERSION).bind("run", lease.runId())
            .fetch().rowsUpdated().filter(count -> count == 1)
            .switchIfEmpty(Mono.error(conflict("GOLDEN_INFERENCE_DATASET_SCOPE_INVALID")))
            .then(database.sql("""
                INSERT INTO push_quality_golden_inference_requests(operation_id, body, body_sha256)
                VALUES (:id,:body,:hash)
                """).bind("id", request.operationId()).bind("body", request.body()).bind("hash", request.bodySha256())
                .fetch().rowsUpdated())
            .then(event(request.operationId()))
            .then(find(b.projectId(), request.operationId()));
    }

    @Override
    public Mono<Claim> claim(Lease lease, UUID operationId) {
        return safe(transactions.transactional(requireLease(lease)
            .then(lock(lease.projectId(), operationId))
            .flatMap(operation -> {
                if (!operation.binding().programId().equals(lease.programId()))
                    return Mono.error(conflict("GOLDEN_INFERENCE_SCOPE_MISMATCH"));
                if (operation.state() != State.PREPARED) return Mono.just(new Claim(operation, false));
                return requireAuthority(operation.binding(), operation.settings()).then(database.sql("""
                        UPDATE push_quality_golden_inference_operations
                           SET state='IN_FLIGHT', dispatch_token=:token, dispatch_run_id=:run,
                               dispatch_fence_generation=:generation,
                               dispatch_deadline=clock_timestamp()+timeout_seconds*interval '1 second',
                               revision=revision+1, updated_at=clock_timestamp()
                         WHERE id=:id AND project_id=:project AND state='PREPARED'
                        """)
                    .bind("id", operationId).bind("project", lease.projectId()).bind("token", UUID.randomUUID())
                    .bind("run", lease.runId()).bind("generation", lease.fenceGeneration())
                    .fetch().rowsUpdated().then(event(operationId)).then(find(lease.projectId(), operationId))
                    .map(value -> new Claim(value, true)));
            })));
    }

    @Override
    public Mono<Operation> complete(UUID projectId, Response response) {
        return safe(transactions.transactional(lock(projectId, response.operationId())
            .flatMap(operation -> {
                if (!Objects.equals(operation.dispatchToken(), response.dispatchToken()))
                    return Mono.error(conflict("GOLDEN_INFERENCE_RECEIPT_FENCED"));
                return response(projectId, operation.id())
                    .flatMap(saved -> sameReceipt(saved, response) ? Mono.just(operation)
                        : Mono.error(conflict("GOLDEN_INFERENCE_RECEIPT_CONFLICT")))
                    .switchIfEmpty(Mono.defer(() -> storeResponse(projectId, response)));
            })));
    }

    private Mono<Operation> storeResponse(UUID projectId, Response response) {
        var sql = database.sql("""
                INSERT INTO push_quality_golden_inference_responses(
                    operation_id, dispatch_token, outcome, failure_code, http_status, body, body_sha256, duration_millis)
                VALUES (:id,:token,:outcome,:failure,:http,:body,:hash,:duration)
                """)
            .bind("id", response.operationId()).bind("token", response.dispatchToken())
            .bind("outcome", response.outcome().name()).bind("duration", response.durationMillis());
        sql = nullable(sql, "failure", response.failureCode(), String.class);
        sql = nullable(sql, "http", response.httpStatus(), Integer.class);
        sql = nullable(sql, "body", response.body(), byte[].class);
        sql = nullable(sql, "hash", response.bodySha256(), String.class);
        var update = database.sql("""
                UPDATE push_quality_golden_inference_operations
                   SET state=:state, failure_code=:failure, revision=revision+1, updated_at=clock_timestamp()
                 WHERE id=:id AND project_id=:project AND dispatch_token=:token AND state IN ('IN_FLIGHT','UNKNOWN')
                """).bind("state", response.outcome().name()).bind("id", response.operationId())
            .bind("project", projectId).bind("token", response.dispatchToken());
        update = nullable(update, "failure", response.failureCode(), String.class);
        return sql.fetch().rowsUpdated().then(update.fetch().rowsUpdated())
            .filter(count -> count == 1).switchIfEmpty(Mono.error(conflict("GOLDEN_INFERENCE_RECEIPT_STATE_INVALID")))
            .then(event(response.operationId())).then(find(projectId, response.operationId()));
    }

    @Override
    public Mono<Operation> recover(Lease lease, UUID operationId) {
        return safe(transactions.transactional(requireLease(lease).then(lock(lease.projectId(), operationId))
            .flatMap(operation -> {
                if (!operation.binding().programId().equals(lease.programId()))
                    return Mono.error(conflict("GOLDEN_INFERENCE_SCOPE_MISMATCH"));
                return database.sql("""
                        UPDATE push_quality_golden_inference_operations
                           SET state='UNKNOWN', failure_code='GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT',
                               revision=revision+1, updated_at=clock_timestamp()
                         WHERE id=:id AND project_id=:project AND state='IN_FLIGHT'
                           AND dispatch_deadline <= clock_timestamp()
                        """).bind("id", operationId).bind("project", lease.projectId()).fetch().rowsUpdated()
                    .flatMap(count -> count == 1 ? event(operationId) : Mono.empty())
                    .then(find(lease.projectId(), operationId));
            })));
    }

    @Override
    public Mono<Operation> find(UUID projectId, UUID operationId) {
        return safe(database.sql("SELECT * FROM push_quality_golden_inference_operations WHERE project_id=:project AND id=:id")
            .bind("project", projectId).bind("id", operationId).map((row, ignored) -> operation(row)).one());
    }

    @Override
    public Flux<Operation> history(UUID projectId, UUID datasetId, int limit,
            com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceHistoryEntry.Boundary before) {
        if (limit < 1 || limit > com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceHistoryEntry.MAX_LIMIT)
            return Flux.error(conflict("GOLDEN_INFERENCE_HISTORY_LIMIT_INVALID"));
        var query = database.sql("""
                SELECT * FROM push_quality_golden_inference_operations
                 WHERE project_id=:project AND golden_dataset_id=:dataset
                """ + (before == null ? "" : " AND (created_at<:beforeTime OR (created_at=:beforeTime AND id>:beforeId))")
                + " ORDER BY created_at DESC,id LIMIT :limit")
            .bind("project", projectId).bind("dataset", datasetId).bind("limit", limit);
        if (before != null) query = query.bind("beforeTime", before.createdAt()).bind("beforeId", before.id());
        return query.map((row, ignored) -> operation(row)).all().onErrorMap(PostgresPushGoldenInferenceRepository::safeError);
    }

    @Override
    public Mono<Request> request(UUID projectId, UUID operationId) {
        return safe(database.sql("""
                SELECT o.*, q.body, q.body_sha256 FROM push_quality_golden_inference_operations o
                  JOIN push_quality_golden_inference_requests q ON q.operation_id=o.id
                 WHERE o.project_id=:project AND o.id=:id
                """).bind("project", projectId).bind("id", operationId)
            .map((row, ignored) -> {
                Operation op = operation(row);
                return new Request(op.id(), op.binding(), op.settings(), op.fingerprint(),
                    row.get("body", byte[].class), row.get("body_sha256", String.class));
            }).one());
    }

    @Override
    public Mono<Response> response(UUID projectId, UUID operationId) {
        return safe(database.sql("""
                SELECT r.* FROM push_quality_golden_inference_responses r
                  JOIN push_quality_golden_inference_operations o ON o.id=r.operation_id
                 WHERE o.project_id=:project AND o.id=:id
                """).bind("project", projectId).bind("id", operationId)
            .map((row, ignored) -> new Response(operationId, row.get("dispatch_token", UUID.class),
                State.valueOf(row.get("outcome", String.class)), row.get("failure_code", String.class),
                row.get("http_status", Integer.class), row.get("body", byte[].class),
                row.get("body_sha256", String.class), row.get("duration_millis", Long.class))).one());
    }

    private Mono<Operation> lock(UUID projectId, UUID operationId) {
        return database.sql("""
                SELECT * FROM push_quality_golden_inference_operations WHERE project_id=:project AND id=:id FOR UPDATE
                """).bind("project", projectId).bind("id", operationId).map((row, ignored) -> operation(row)).one()
            .switchIfEmpty(Mono.error(conflict("GOLDEN_INFERENCE_NOT_FOUND")));
    }

    private Mono<Void> requireLease(Lease lease) {
        return database.sql("""
                SELECT id FROM push_quality_golden_pipeline_runs
                 WHERE id=:run AND project_id=:project AND program_id=:program AND status='RUNNING'
                   AND worker_id=:worker AND fencing_token=:token AND fence_generation=:generation
                   AND lease_until>clock_timestamp() FOR UPDATE
                """).bind("run", lease.runId()).bind("project", lease.projectId()).bind("program", lease.programId())
            .bind("worker", lease.workerId()).bind("token", lease.fencingToken()).bind("generation", lease.fenceGeneration())
            .map((row, ignored) -> row.get("id", UUID.class)).one()
            .switchIfEmpty(Mono.error(conflict("GOLDEN_INFERENCE_OWNER_FENCED"))).then();
    }

    private Mono<Void> requireAuthority(Binding binding, Settings settings) {
        return database.sql("""
                SELECT g.id FROM push_quality_golden_ai_principal_grants g
                  JOIN push_quality_golden_dataset_participants p ON p.ai_principal_grant_id=g.id
                   AND p.project_id=g.project_id AND p.participant_user_id=g.principal_user_id
                   AND p.participant_role=g.workflow_role AND p.principal_type='AI_AGENT'
                   AND p.revoked_at IS NULL
                  JOIN push_quality_golden_datasets d ON d.id=p.golden_dataset_id
                   AND d.project_id=p.project_id AND d.evaluator_code=p.evaluator_code
                 WHERE g.id=:grant AND g.project_id=:project AND g.workflow_role=:role
                   AND g.provider=:provider AND g.model=:model AND g.revoked_at IS NULL
                   AND d.id=:dataset AND d.program_id=:program AND d.evaluator_code=:evaluator
                   AND d.authority_model='AI_OPERATED' AND d.authority_manifest_hash=:authority
                 FOR SHARE OF g,p,d
                """).bind("grant", binding.principalGrantId()).bind("project", binding.projectId())
            .bind("role", binding.role()).bind("provider", settings.provider()).bind("model", settings.model())
            .bind("dataset", binding.goldenDatasetId()).bind("program", binding.programId())
            .bind("evaluator", binding.evaluatorCode()).bind("authority", binding.authorityManifestHash())
            .map((row, ignored) -> row.get("id", UUID.class)).one()
            .switchIfEmpty(Mono.error(conflict("GOLDEN_INFERENCE_AUTHORITY_MISMATCH"))).then();
    }

    private Mono<Void> event(UUID operationId) {
        return database.sql("""
                INSERT INTO push_quality_golden_inference_events(operation_id,revision,state,failure_code)
                SELECT id,revision,state,failure_code FROM push_quality_golden_inference_operations WHERE id=:id
                """).bind("id", operationId).fetch().rowsUpdated().then();
    }

    private static boolean sameReceipt(Response a, Response b) {
        return a.dispatchToken().equals(b.dispatchToken()) && a.outcome() == b.outcome()
            && Objects.equals(a.failureCode(), b.failureCode()) && Objects.equals(a.httpStatus(), b.httpStatus())
            && Objects.equals(a.bodySha256(), b.bodySha256());
    }

    private static Operation operation(Row row) {
        Binding b = new Binding(row.get("project_id", UUID.class), row.get("program_id", UUID.class),
            row.get("golden_dataset_id", UUID.class), row.get("evaluator_code", String.class),
            row.get("evaluator_version_id", UUID.class), row.get("stage", String.class), row.get("role", String.class),
            row.get("packet_key", String.class), row.get("attempt", Short.class).intValue(),
            row.get("principal_grant_id", UUID.class),
            row.get("authority_manifest_hash", String.class), row.get("references_hash", String.class));
        Settings s = new Settings(row.get("provider", String.class), row.get("model", String.class),
            row.get("context_tokens", Integer.class), row.get("maximum_output_tokens", Integer.class),
            row.get("temperature", BigDecimal.class), row.get("timeout_seconds", Integer.class));
        return new Operation(row.get("id", UUID.class), b, s, row.get("request_fingerprint", String.class),
            State.valueOf(row.get("state", String.class)), row.get("dispatch_token", UUID.class),
            instant(row, "dispatch_deadline"), row.get("failure_code", String.class),
            row.get("revision", Long.class), instant(row, "created_at"), instant(row, "updated_at"));
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static DatabaseClient.GenericExecuteSpec nullable(DatabaseClient.GenericExecuteSpec sql, String key,
            Object value, Class<?> type) { return value == null ? sql.bindNull(key, type) : sql.bind(key, value); }
    private static PushQualityFailure conflict(String code) { return new PushQualityFailure(CONFLICT, code); }
    private static Throwable safeError(Throwable error) {
        return error instanceof PushQualityFailure ? error
            : new PushQualityFailure(SERVICE_UNAVAILABLE, "GOLDEN_INFERENCE_JOURNAL_UNAVAILABLE");
    }
    private static <T> Mono<T> safe(Mono<T> operation) {
        return operation.onErrorMap(PostgresPushGoldenInferenceRepository::safeError);
    }
}
