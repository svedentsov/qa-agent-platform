package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceProtocol;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlPort;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWorkerPort.Work;

@Repository
public class PostgresPushGoldenNativeControlRepository implements PushGoldenNativeControlPort {
    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    public PostgresPushGoldenNativeControlRepository(DatabaseClient database,ReactiveTransactionManager manager) {
        this.database=database; this.transactions=TransactionalOperator.create(manager);
    }
    @Override public <T> Mono<T> inTransaction(Work work,Supplier<Mono<T>> action) {
        var lease=work.lease();
        return transactions.transactional(database.sql("""
            SELECT r.id FROM push_quality_golden_pipeline_runs r
            JOIN push_quality_golden_native_targets t ON t.run_id=r.id AND t.golden_dataset_id=:dataset
            WHERE r.id=:run AND r.project_id=:project AND r.program_id=:program
                AND r.worker_id=:worker AND r.fencing_token=:token AND r.fence_generation=:generation
                AND r.status='RUNNING' AND r.lease_until>clock_timestamp() FOR UPDATE OF r
            """).bind("run",lease.runId()).bind("project",lease.projectId()).bind("program",lease.programId())
            .bind("dataset",work.goldenDatasetId()).bind("worker",lease.workerId()).bind("token",lease.fencingToken())
            .bind("generation",lease.fenceGeneration()).map((row,meta)->row.get("id",UUID.class)).one()
            .switchIfEmpty(Mono.error(failure("GOLDEN_INFERENCE_OWNER_FENCED"))).then(Mono.defer(action)));
    }
    @Override public Mono<Scope> scope(Work work) {
        return database.sql("""
            SELECT a.project_id,a.program_id,a.initiated_by_user_id,a.packet_size,a.maximum_attempts,
                d.id,d.evaluator_code,coalesce(successor.evaluator_version_id,d.anchor_evaluator_version_id) AS anchor_evaluator_version_id,
                d.authority_manifest_hash,coalesce(successor.profile_publication_id,p.profile_publication_id) AS profile_publication_id,
                g.id AS grant_id,g.instruction_hash,v.content_json::TEXT AS definition,
                policy.policy_json::TEXT AS policy,plan.profile_binding_snapshot::TEXT AS binding,
                (publication.runtime_configuration_json->'scorePolicy'->'decisionPolicy')::TEXT AS decision_policy
            FROM push_quality_golden_native_admissions a
            JOIN push_quality_golden_native_targets t ON t.run_id=a.run_id
            JOIN push_quality_golden_datasets d ON d.id=t.golden_dataset_id AND d.project_id=a.project_id AND d.program_id=a.program_id
                AND d.authority_model='AI_OPERATED' AND d.authority_manifest_hash=t.authority_manifest_hash
            JOIN push_quality_golden_programs p ON p.id=a.program_id AND p.project_id=a.project_id
            LEFT JOIN push_quality_golden_native_controls control ON control.run_id=a.run_id AND control.golden_dataset_id=t.golden_dataset_id
            LEFT JOIN push_quality_golden_independent_control_successors successor
                ON successor.control_id=control.id AND successor.successor_pipeline_run_id=a.run_id
            JOIN push_evaluator_profile_publications publication
                ON publication.id=coalesce(successor.profile_publication_id,p.profile_publication_id) AND publication.project_id=a.project_id
            JOIN push_quality_golden_evaluator_plans plan ON plan.id=d.evaluator_plan_id AND plan.program_id=d.program_id
            JOIN push_evaluator_template_versions v
                ON v.id=coalesce(successor.evaluator_version_id,d.anchor_evaluator_version_id) AND v.evaluator_code=d.evaluator_code
            JOIN push_evaluator_quality_policy_versions policy ON policy.id=plan.policy_version_id AND policy.project_id=d.project_id
            JOIN push_quality_golden_dataset_participants participant ON participant.golden_dataset_id=d.id AND participant.project_id=d.project_id
                AND participant.participant_role='QA_LEAD' AND participant.revoked_at IS NULL
            JOIN push_quality_golden_ai_principal_grants g ON g.id=participant.ai_principal_grant_id AND g.project_id=d.project_id
                AND g.workflow_role='QA_LEAD' AND g.revoked_at IS NULL
            WHERE a.run_id=:run AND a.project_id=:project AND a.program_id=:program AND d.id=:dataset
                AND public.push_quality_golden_curator_allowed_v761(a.initiated_by_user_id,a.project_id)
            """).bind("run",work.lease().runId()).bind("project",work.lease().projectId()).bind("program",work.lease().programId())
            .bind("dataset",work.goldenDatasetId()).map((row,meta)->new Scope(row.get("project_id",UUID.class),row.get("program_id",UUID.class),
                work.goldenDatasetId(),row.get("profile_publication_id",UUID.class),row.get("anchor_evaluator_version_id",UUID.class),
                row.get("evaluator_code",String.class),row.get("initiated_by_user_id",UUID.class),row.get("grant_id",UUID.class),
                row.get("instruction_hash",String.class),row.get("authority_manifest_hash",String.class),json(row,"definition"),json(row,"policy"),
                json(row,"binding"),json(row,"decision_policy"),row.get("packet_size",Integer.class),row.get("maximum_attempts",Integer.class)))
            .one().switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SCOPE_UNAVAILABLE")));
    }
    @Override public Mono<Control> find(Work work) {
        return database.sql("""
            SELECT c.*,(SELECT count(*)::INTEGER FROM push_quality_golden_native_control_members m
                WHERE m.control_id=c.id AND m.item_id IS NOT NULL) AS accepted_count,
                (SELECT count(*)::INTEGER FROM push_quality_golden_native_control_packets p WHERE p.control_id=c.id) AS packet_count
            FROM push_quality_golden_native_controls c JOIN push_quality_golden_native_admissions a ON a.run_id=c.run_id
            WHERE c.run_id=:run AND c.golden_dataset_id=:dataset AND a.project_id=:project
            """).bind("run",work.lease().runId()).bind("dataset",work.goldenDatasetId()).bind("project",work.lease().projectId())
            .map((row,meta)->new Control(row.get("id",UUID.class),row.get("dataset_id",UUID.class),row.get("candidate_id",UUID.class),
                row.get("revision_id",UUID.class),row.get("test_run_id",UUID.class),row.get("state",String.class),row.get("required_count",Integer.class),
                row.get("accepted_count",Integer.class),row.get("packet_count",Integer.class),row.get("failure_code",String.class))).one();
    }
    @Override public Mono<Control> initialize(Work work,UUID id,UUID datasetId,UUID candidateId) {
        return database.sql("""
            INSERT INTO push_quality_golden_native_controls(id,run_id,golden_dataset_id,candidate_id,dataset_id)
            VALUES(:id,:run,:golden,:candidate,:dataset)
            """).bind("id",id).bind("run",work.lease().runId()).bind("golden",work.goldenDatasetId())
            .bind("candidate",candidateId).bind("dataset",datasetId).fetch().rowsUpdated()
            .then(database.sql("""
                INSERT INTO push_quality_golden_native_control_members(control_id,ordinal,expected_label)
                SELECT :id,n,CASE WHEN n%2=1 THEN 'PASS' ELSE 'REVIEW' END FROM generate_series(1,120) n
                """).bind("id",id).fetch().rowsUpdated()).then(find(work));
    }
    @Override public Flux<Member> members(UUID controlId) {
        return database.sql("SELECT * FROM push_quality_golden_native_control_members WHERE control_id=:id ORDER BY ordinal")
            .bind("id",controlId).map((row,meta)->new Member(row.get("ordinal",Integer.class),row.get("expected_label",String.class),
                row.get("attempts",Integer.class),row.get("item_id",UUID.class),row.get("input_hash",String.class),
                row.get("response_attempts",Integer.class))).all();
    }
    @Override public Mono<Recovery> recovery(Work work,UUID candidateId) {
        return database.sql("""
            INSERT INTO push_quality_native_control_execution_recoveries
            SELECT p.*,clock_timestamp() FROM push_quality_native_control_execution_recovery_candidates p
            JOIN push_quality_golden_native_controls c ON c.id=p.previous_control_id
            WHERE p.project_id=:project AND c.golden_dataset_id=:golden AND c.candidate_id=:candidate
            ON CONFLICT(previous_control_id) DO NOTHING
            """).bind("project",work.lease().projectId()).bind("golden",work.goldenDatasetId()).bind("candidate",candidateId)
            .fetch().rowsUpdated().then(database.sql("""
            SELECT c.id,c.dataset_id,p.operation_id,s.body_sha256,native_control_recovery_available_v849(c.id) AS proven,
                e.previous_control_id AS execution_recovery_id
            FROM push_quality_golden_native_controls c
            JOIN push_quality_golden_native_admissions a ON a.run_id=c.run_id AND a.project_id=:project AND a.program_id=:program
            LEFT JOIN push_quality_golden_native_control_packets p ON p.control_id=c.id AND NOT p.applied
            LEFT JOIN push_quality_golden_inference_responses s ON s.operation_id=p.operation_id
            LEFT JOIN push_quality_native_control_execution_recoveries e ON e.previous_control_id=c.id
            WHERE c.candidate_id=:candidate AND c.golden_dataset_id=:golden
            ORDER BY c.attempt_number DESC LIMIT 1
            """).bind("project",work.lease().projectId()).bind("program",work.lease().programId())
            .bind("candidate",candidateId).bind("golden",work.goldenDatasetId())
            .map((row,meta)->new Recovery(row.get("id",UUID.class),row.get("dataset_id",UUID.class),row.get("operation_id",UUID.class),
                row.get("body_sha256",String.class),Boolean.TRUE.equals(row.get("proven",Boolean.class)),
                row.get("execution_recovery_id",UUID.class))).one());
    }
    @Override public Mono<Control> recover(Work work,UUID id,UUID candidateId,Recovery previous) {
        boolean execution=previous.executionRecoveryId()!=null;
        var insert=database.sql("""
            INSERT INTO push_quality_golden_native_controls(id,run_id,golden_dataset_id,candidate_id,dataset_id,
                previous_control_id,recovery_operation_id,recovery_response_hash,recovery_reason,attempt_number,execution_recovery_id)
            SELECT :id,:run,:golden,:candidate,:dataset,:previous,:operation,:hash,:reason,attempt_number+1,:execution
            FROM push_quality_golden_native_controls WHERE id=:previous
            """).bind("id",id).bind("run",work.lease().runId()).bind("golden",work.goldenDatasetId()).bind("candidate",candidateId)
            .bind("dataset",previous.datasetId()).bind("previous",previous.previousControlId())
            .bind("reason",execution ? "PRE_EXECUTION_ROW_PROJECTION_FAILED":"PROVIDER_SCHEMA_REJECTED");
        insert=previous.operationId()==null ? insert.bindNull("operation",UUID.class):insert.bind("operation",previous.operationId());
        insert=previous.responseHash()==null ? insert.bindNull("hash",String.class):insert.bind("hash",previous.responseHash());
        insert=execution ? insert.bind("execution",previous.executionRecoveryId()):insert.bindNull("execution",UUID.class);
        return insert.fetch().rowsUpdated()
            .then(database.sql("""
                INSERT INTO push_quality_golden_native_control_members(control_id,ordinal,expected_label,attempts,item_id,input_hash,
                    rationale,failure_code,response_attempts)
                SELECT :id,m.ordinal,m.expected_label,m.attempts,m.item_id,m.input_hash,m.rationale,m.failure_code,
                    CASE WHEN :execution THEN m.response_attempts WHEN p.ordinals @> to_jsonb(m.ordinal)
                        THEN p.attempt+m.response_attempts ELSE m.response_attempts END
                FROM push_quality_golden_native_control_members m
                LEFT JOIN push_quality_golden_native_control_packets p ON p.control_id=m.control_id AND NOT p.applied
                WHERE m.control_id=:previous
                """).bind("id",id).bind("previous",previous.previousControlId()).bind("execution",execution).fetch().rowsUpdated()
                .filter(count->count==120).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_MEMBERS_INCOMPLETE"))))
            .then(find(work));
    }
    @Override public Mono<ExecutionRecovery> executionRecovery(UUID controlId) {
        return database.sql("""
            SELECT e.previous_test_run_id,e.dataset_revision_id,e.proof_hash,
                native_control_execution_recovery_valid_v849(e.previous_control_id) AS valid
            FROM push_quality_golden_native_controls c JOIN push_quality_native_control_execution_recoveries e
                ON e.previous_control_id=c.execution_recovery_id WHERE c.id=:id
            """).bind("id",controlId).map((row,ignored)->{
                if (!Boolean.TRUE.equals(row.get("valid",Boolean.class))) throw failure("GOLDEN_CONTROL_EXECUTION_RECOVERY_NOT_PROVEN");
                return new ExecutionRecovery(row.get("previous_test_run_id",UUID.class),row.get("dataset_revision_id",UUID.class),
                    row.get("proof_hash",String.class));
            }).one();
    }
    @Override public Mono<Packet> pending(UUID controlId) {
        return database.sql("SELECT *,ordinals::TEXT AS members FROM push_quality_golden_native_control_packets WHERE control_id=:id AND NOT applied")
            .bind("id",controlId).map((row,meta)->packet(row)).one();
    }
    @Override public Mono<Packet> reserve(UUID controlId,UUID packetId,UUID operationId,List<Integer> ordinals) {
        return database.sql("""
            INSERT INTO push_quality_golden_native_control_packets(id,control_id,packet_number,operation_id,ordinals,attempt)
            SELECT :id,:control,coalesce(max(packet_number),0)+1,:operation,:ordinals,
                (SELECT attempt FROM push_quality_golden_inference_operations WHERE id=:operation)
            FROM push_quality_golden_native_control_packets WHERE control_id=:control
            RETURNING *,ordinals::TEXT AS members
            """).bind("id",packetId).bind("control",controlId).bind("operation",operationId)
            .bind("ordinals",Json.of(ordinals.toString())).map((row,meta)->packet(row)).one();
    }
    @Override public Mono<Packet> retry(Packet packet,UUID operationId) {
        return database.sql("""
            UPDATE push_quality_golden_native_control_packets SET operation_id=:operation,attempt=attempt+1
            WHERE id=:id AND operation_id=:previous AND NOT applied RETURNING *,ordinals::TEXT AS members
            """).bind("id",packet.id()).bind("previous",packet.operationId()).bind("operation",operationId)
            .map((row,meta)->packet(row)).one().switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_RETRY_CONFLICT")));
    }
    @Override public Mono<Void> apply(UUID controlId,Packet packet,List<Accepted> accepted,List<Rejected> rejected) {
        return Flux.fromIterable(accepted).concatMap(value -> database.sql("""
            UPDATE push_quality_golden_native_control_members SET item_id=:item,input_hash=:hash,rationale=:rationale,
                failure_code=NULL,attempts=attempts+1,response_attempts=0 WHERE control_id=:id AND ordinal=:ordinal AND item_id IS NULL
            """).bind("id",controlId).bind("ordinal",value.ordinal()).bind("item",value.itemId())
            .bind("hash",value.inputHash()).bind("rationale",value.rationale()).fetch().rowsUpdated()
            .filter(count->count==1).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_MEMBER_CONFLICT"))))
            .thenMany(Flux.fromIterable(rejected).concatMap(value -> database.sql("""
                UPDATE push_quality_golden_native_control_members SET failure_code=:code,attempts=attempts+1,response_attempts=0
                WHERE control_id=:id AND ordinal=:ordinal AND item_id IS NULL
                """).bind("id",controlId).bind("ordinal",value.ordinal()).bind("code",value.failureCode()).fetch().rowsUpdated()
                .filter(count->count==1).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_MEMBER_CONFLICT")))))
            .then(database.sql("""
                UPDATE push_quality_golden_native_control_packets SET applied=TRUE,applied_at=clock_timestamp()
                WHERE id=:id AND control_id=:control AND operation_id=:operation AND NOT applied
                """).bind("id",packet.id()).bind("control",controlId).bind("operation",packet.operationId()).fetch().rowsUpdated()
                .filter(count->count==1).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_APPLICATION_CONFLICT")))).then();
    }
    @Override public Mono<Void> attachRevision(UUID controlId,UUID revisionId) {
        return database.sql("""
            UPDATE push_quality_golden_native_controls SET revision_id=:revision,state='ISOLATING',updated_at=clock_timestamp()
            WHERE id=:id AND state='GENERATING' AND revision_id IS NULL
                AND required_count=(SELECT count(*) FROM push_quality_golden_native_control_members WHERE control_id=:id AND item_id IS NOT NULL)
            """).bind("id",controlId).bind("revision",revisionId).fetch().rowsUpdated()
            .filter(count->count==1).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_REVISION_CONFLICT"))).then();
    }
    @Override public Mono<Void> attachRun(UUID controlId,UUID testRunId) {
        return database.sql("""
            UPDATE push_quality_golden_native_controls SET test_run_id=:run,state='RUNNING',updated_at=clock_timestamp()
            WHERE id=:id AND state='ISOLATING' AND test_run_id IS NULL
            """).bind("id",controlId).bind("run",testRunId).fetch().rowsUpdated()
            .flatMap(count->count==1 ? Mono.just(true):database.sql("""
                SELECT EXISTS(SELECT 1 FROM push_quality_golden_native_controls
                    WHERE id=:id AND test_run_id=:run AND state='RUNNING') AS same
                """).bind("id",controlId).bind("run",testRunId).map((row,ignored)->Boolean.TRUE.equals(row.get("same",Boolean.class))).one())
            .filter(Boolean.TRUE::equals).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_RUN_CONFLICT"))).then();
    }
    @Override public Mono<Void> terminal(UUID controlId,String failureCode) {
        var query=database.sql("""
            UPDATE push_quality_golden_native_controls SET state=CASE WHEN :code IS NULL THEN 'COMPLETED' ELSE 'FAILED' END,
                failure_code=:code,updated_at=clock_timestamp() WHERE id=:id AND state NOT IN ('COMPLETED','FAILED')
            """).bind("id",controlId);
        return (failureCode==null ? query.bindNull("code",String.class):query.bind("code",failureCode)).fetch().rowsUpdated().then();
    }
    @Override public Mono<Void> project(Work work) {
        return database.sql("""
            UPDATE push_quality_golden_pipeline_run_datasets d SET
                stage=CASE WHEN c.state='COMPLETED' OR g.status='CANCELLED' THEN 'DECISION' ELSE 'CONTROL' END,
                stage_rank=CASE WHEN c.state='COMPLETED' OR g.status='CANCELLED' THEN 10 ELSE 9 END,
                status=CASE WHEN c.state='COMPLETED' THEN 'COMPLETED' WHEN c.state='FAILED' THEN 'FAILED' ELSE 'RUNNING' END,
                completed_count=CASE WHEN c.state='COMPLETED' OR g.status='CANCELLED' THEN 1 ELSE
                    (SELECT count(*)::INTEGER FROM push_quality_golden_native_control_members m WHERE m.control_id=c.id AND m.item_id IS NOT NULL)
                    + coalesce(r.completed_item_count,0)+coalesce(r.failed_item_count,0) END,
                required_count=CASE WHEN c.state='COMPLETED' OR g.status='CANCELLED' THEN 1 ELSE c.required_count*2 END,
                failure_code=c.failure_code,revision=d.revision+1,updated_at=clock_timestamp()
            FROM push_quality_golden_native_controls c
            JOIN push_quality_golden_datasets g ON g.id=c.golden_dataset_id
            LEFT JOIN push_quality_dataset_test_runs r ON r.id=c.test_run_id
            WHERE c.run_id=d.run_id AND c.golden_dataset_id=d.golden_dataset_id AND d.run_id=:run AND d.golden_dataset_id=:dataset
                AND d.status IN ('PENDING','RUNNING') AND d.stage_rank<=10
            """).bind("run",work.lease().runId()).bind("dataset",work.goldenDatasetId()).fetch().rowsUpdated().then();
    }
    @Override public Mono<IndependentSuccessor> createIndependentSuccessor(IndependentSuccessorCommand command) {
        return transactions.transactional(Mono.defer(() -> lockSuccessor(command)
            .then(findSuccessorByIdempotency(command))
            .flatMap(existing -> replayIfMatching(command,existing))
            .switchIfEmpty(Mono.defer(() -> findSuccessorByIdentity(command)
                .flatMap(existing -> Mono.<IndependentSuccessor>error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_ALREADY_EXISTS")))
                .switchIfEmpty(Mono.defer(() -> parentContext(command)
                    .flatMap(parent -> insertIndependentSuccessor(command,parent))
                    .then(findSuccessorByIdentity(command).map(ExistingSuccessor::value))
                    .switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_NOT_PERSISTED")))))))));
    }

    private record ParentContext(UUID programId,UUID goldenDatasetId,UUID candidateId,UUID parentDatasetId,
        String evaluatorCode,long aggregateRevision,String sourceManifestHash,String authorityManifestHash,int sourceCount,
        int contextTokens,int maximumOutputTokens,int timeoutSeconds,int packetSize,int maximumAttempts) { }
    private record ExistingSuccessor(IndependentSuccessor value,UUID actorUserId,String requestFingerprint,
        String idempotencyKeyHash) { }

    private Mono<Void> lockSuccessor(IndependentSuccessorCommand command) {
        String key="golden-independent-control-successor:"+command.projectId()+":"+command.parentControlId()+":"
            +command.publishedFingerprint()+":"+command.idempotencyKeyHash();
        return database.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key,0))")
            .bind("key",key).fetch().rowsUpdated().then();
    }

    private Mono<IndependentSuccessor> replayIfMatching(IndependentSuccessorCommand command,ExistingSuccessor existing) {
        if (existing.actorUserId().equals(command.actorUserId())
            && existing.requestFingerprint().equals(command.requestFingerprint())
            && existing.idempotencyKeyHash().equals(command.idempotencyKeyHash()))
            return Mono.just(existing.value().replayed());
        return Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_IDEMPOTENCY_MISMATCH"));
    }

    private Mono<ExistingSuccessor> findSuccessorByIdempotency(IndependentSuccessorCommand command) {
        return successorQuery("s.project_id=:project AND s.idempotency_key_hash=:idempotency")
            .bind("project",command.projectId()).bind("idempotency",command.idempotencyKeyHash())
            .map((row,ignored)->successor(row)).one();
    }

    private Mono<ExistingSuccessor> findSuccessorByIdentity(IndependentSuccessorCommand command) {
        return successorQuery("s.project_id=:project AND s.parent_control_id=:parentControl AND s.published_fingerprint=:fingerprint")
            .bind("project",command.projectId()).bind("parentControl",command.parentControlId())
            .bind("fingerprint",command.publishedFingerprint()).map((row,ignored)->successor(row)).one();
    }

    private DatabaseClient.GenericExecuteSpec successorQuery(String predicate) {
        return database.sql("""
            SELECT s.id,s.project_id,s.program_id,s.golden_dataset_id,s.parent_pipeline_run_id,s.parent_control_id,
                s.successor_pipeline_run_id,s.control_id,s.control_dataset_id,s.evaluator_code,s.evaluator_version_id,
                s.profile_publication_id,s.published_fingerprint,s.request_fingerprint,s.idempotency_key_hash,
                s.created_by_user_id,c.state
            FROM push_quality_golden_independent_control_successors s
            JOIN push_quality_golden_native_controls c ON c.id=s.control_id
            WHERE """+" "+predicate);
    }

    private Mono<ParentContext> parentContext(IndependentSuccessorCommand command) {
        return database.sql("""
            SELECT c.golden_dataset_id,c.candidate_id,c.dataset_id AS parent_dataset_id,
                a.program_id,d.evaluator_code,d.aggregate_revision,t.source_manifest_hash,t.authority_manifest_hash,t.source_count,
                a.context_tokens,a.maximum_output_tokens,a.timeout_seconds,a.packet_size,a.maximum_attempts
            FROM push_quality_golden_native_controls c
            JOIN push_quality_golden_native_admissions a ON a.run_id=c.run_id AND a.project_id=:project
            JOIN push_quality_golden_native_targets t ON t.run_id=c.run_id AND t.golden_dataset_id=c.golden_dataset_id
            JOIN push_quality_golden_datasets d ON d.id=c.golden_dataset_id AND d.project_id=a.project_id AND d.program_id=a.program_id
            JOIN push_quality_golden_pipeline_runs r ON r.id=c.run_id AND r.project_id=a.project_id AND r.program_id=a.program_id
            JOIN push_quality_golden_pipeline_run_datasets progress
                ON progress.run_id=c.run_id AND progress.golden_dataset_id=c.golden_dataset_id
            WHERE c.id=:parentControl AND c.run_id=:parentRun AND c.state='FAILED' AND c.failure_code IS NOT NULL
                AND r.status IN ('FAILED','COMPLETED_WITH_REJECTIONS','CANCELLED') AND r.completed_at IS NOT NULL
                AND progress.status='FAILED' AND progress.failure_code=c.failure_code
            """).bind("project",command.projectId()).bind("parentControl",command.parentControlId()).bind("parentRun",command.parentRunId())
            .map((row,ignored)->new ParentContext(row.get("program_id",UUID.class),row.get("golden_dataset_id",UUID.class),
                row.get("candidate_id",UUID.class),row.get("parent_dataset_id",UUID.class),row.get("evaluator_code",String.class),
                row.get("aggregate_revision",Long.class),trimmed(row.get("source_manifest_hash",String.class)),
                trimmed(row.get("authority_manifest_hash",String.class)),row.get("source_count",Integer.class),
                row.get("context_tokens",Integer.class),row.get("maximum_output_tokens",Integer.class),row.get("timeout_seconds",Integer.class),
                row.get("packet_size",Integer.class),row.get("maximum_attempts",Integer.class)))
            .one().switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_PARENT_INVALID")));
    }

    private Mono<Void> insertIndependentSuccessor(IndependentSuccessorCommand command,ParentContext parent) {
        UUID fencingToken=PushStableIds.forFact(command.successorRunId(),"explicit-successor-fence","v1");
        return insertSuccessorRun(command,parent,fencingToken)
            .then(insertSuccessorProgress(command,parent))
            .then(insertSuccessorAdmission(command,parent))
            .then(insertSuccessorTarget(command,parent))
            .then(copySuccessorSettings(command,parent))
            .then(copySuccessorSettingOrigins(command,parent))
            .then(insertSuccessorDataset(command,parent))
            // The lineage row is inserted first so the V872 control guard can
            // distinguish this explicit path from technical recovery.
            .then(insertSuccessorLineage(command,parent))
            .then(insertSuccessorControl(command,parent))
            .then(insertSuccessorMembers(command.controlId()))
            .then(insertSuccessorEvent(command.successorRunId()));
    }

    private Mono<Void> insertSuccessorRun(IndependentSuccessorCommand command,ParentContext parent,UUID fencingToken) {
        return database.sql("""
            INSERT INTO push_quality_golden_pipeline_runs(
                id,project_id,program_id,configuration_fingerprint,request_fingerprint,idempotency_key_hash,
                stage,stage_rank,status,stage_completed,stage_required,source_item_count,packet_count,
                current_evaluator_code,worker_id,fencing_token,fence_generation,lease_until,heartbeat_at,
                revision,started_at,updated_at)
            VALUES(:run,:project,:program,:configuration,:request,:idempotency,'CONTROL',9,'RUNNING',0,1,:sourceCount,0,
                :evaluator,'golden-explicit-control-successor',:fencing,nextval('push_quality_golden_pipeline_fence_generation'),
                clock_timestamp()+interval '90 seconds',clock_timestamp(),1,clock_timestamp(),clock_timestamp())
            """).bind("run",command.successorRunId()).bind("project",command.projectId()).bind("program",parent.programId())
            .bind("configuration",command.publishedFingerprint()).bind("request",command.requestFingerprint())
            .bind("idempotency",command.idempotencyKeyHash()).bind("sourceCount",parent.sourceCount())
            .bind("evaluator",parent.evaluatorCode()).bind("fencing",fencingToken).fetch().rowsUpdated()
            .filter(count->count==1).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_RUN_CONFLICT"))).then();
    }

    private Mono<Void> insertSuccessorProgress(IndependentSuccessorCommand command,ParentContext parent) {
        return database.sql("""
            INSERT INTO push_quality_golden_pipeline_run_datasets(
                run_id,project_id,golden_dataset_id,evaluator_code,stage,stage_rank,status,completed_count,required_count,revision,updated_at)
            VALUES(:run,:project,:dataset,:evaluator,'CONTROL',9,'RUNNING',0,1,1,clock_timestamp())
            """).bind("run",command.successorRunId()).bind("project",command.projectId()).bind("dataset",parent.goldenDatasetId())
            .bind("evaluator",parent.evaluatorCode()).fetch().rowsUpdated()
            .filter(count->count==1).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_PROGRESS_CONFLICT"))).then();
    }

    private Mono<Void> insertSuccessorAdmission(IndependentSuccessorCommand command,ParentContext parent) {
        return database.sql("""
            INSERT INTO push_quality_golden_native_admissions(
                run_id,project_id,program_id,initiated_by_user_id,configuration_hash,
                context_tokens,maximum_output_tokens,timeout_seconds,packet_size,maximum_attempts)
            VALUES(:run,:project,:program,:actor,:configuration,:context,:output,:timeout,:packet,:attempts)
            """).bind("run",command.successorRunId()).bind("project",command.projectId()).bind("program",parent.programId())
            .bind("actor",command.actorUserId()).bind("configuration",command.publishedFingerprint())
            .bind("context",parent.contextTokens()).bind("output",parent.maximumOutputTokens()).bind("timeout",parent.timeoutSeconds())
            .bind("packet",parent.packetSize()).bind("attempts",parent.maximumAttempts()).fetch().rowsUpdated()
            .filter(count->count==1).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_ADMISSION_CONFLICT"))).then();
    }

    private Mono<Void> insertSuccessorTarget(IndependentSuccessorCommand command,ParentContext parent) {
        return database.sql("""
            INSERT INTO push_quality_golden_native_targets(
                run_id,golden_dataset_id,evaluator_code,admitted_revision,source_manifest_hash,authority_manifest_hash,source_count,ready_wave_id,
                previous_run_id,previous_dataset_revision,preserved_failure_code)
            SELECT :run,d.id,d.evaluator_code,:revision,:source,:authority,:sourceCount,
                CASE WHEN d.status='READY_TO_PUBLISH' THEN wave.id END,NULL,NULL,NULL
            FROM push_quality_golden_datasets d
            LEFT JOIN push_quality_golden_dataset_waves wave ON wave.golden_dataset_id=d.id AND wave.project_id=d.project_id
                AND wave.wave_number=d.current_wave_number AND wave.status='READY'
            WHERE d.id=:dataset AND d.project_id=:project AND d.program_id=:program
                AND d.evaluator_code=:evaluator AND d.aggregate_revision=:revision
                AND d.status IN ('CORPUS_FROZEN','READY_TO_PUBLISH')
            """).bind("run",command.successorRunId()).bind("dataset",parent.goldenDatasetId()).bind("project",command.projectId())
            .bind("program",parent.programId()).bind("evaluator",parent.evaluatorCode()).bind("revision",parent.aggregateRevision())
            .bind("source",parent.sourceManifestHash()).bind("authority",parent.authorityManifestHash()).bind("sourceCount",parent.sourceCount())
            .fetch().rowsUpdated().filter(count->count==1).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_TARGET_CONFLICT"))).then();
    }

    private Mono<Void> copySuccessorSettings(IndependentSuccessorCommand command,ParentContext parent) {
        return database.sql("""
            INSERT INTO push_quality_golden_inference_settings(
                run_id,golden_dataset_id,project_id,program_id,role,principal_grant_id,provider,model,
                context_tokens,maximum_output_tokens,temperature,timeout_seconds,settings_hash)
            SELECT :run,s.golden_dataset_id,s.project_id,s.program_id,s.role,s.principal_grant_id,s.provider,s.model,
                s.context_tokens,s.maximum_output_tokens,s.temperature,s.timeout_seconds,s.settings_hash
            FROM push_quality_golden_inference_settings s
            WHERE s.run_id=:parentRun AND s.golden_dataset_id=:dataset AND s.project_id=:project AND s.program_id=:program
            """).bind("run",command.successorRunId()).bind("parentRun",command.parentRunId()).bind("dataset",parent.goldenDatasetId())
            .bind("project",command.projectId()).bind("program",parent.programId()).fetch().rowsUpdated()
            .filter(count->count==5).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_SETTINGS_INCOMPLETE"))).then();
    }

    private Mono<Void> copySuccessorSettingOrigins(IndependentSuccessorCommand command,ParentContext parent) {
        return database.sql("""
            INSERT INTO push_quality_golden_native_setting_origins(
                run_id,golden_dataset_id,role,settings_source,project_revision,evaluator_revision)
            SELECT :run,o.golden_dataset_id,o.role,o.settings_source,o.project_revision,o.evaluator_revision
            FROM push_quality_golden_native_setting_origins o
            WHERE o.run_id=:parentRun AND o.golden_dataset_id=:dataset
            """).bind("run",command.successorRunId()).bind("parentRun",command.parentRunId()).bind("dataset",parent.goldenDatasetId())
            .fetch().rowsUpdated().filter(count->count==5).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_ORIGINS_INCOMPLETE"))).then();
    }

    private Mono<Void> insertSuccessorDataset(IndependentSuccessorCommand command,ParentContext parent) {
        return database.sql("""
            INSERT INTO push_quality_datasets(
                id,project_id,name,description,purpose,status,revision,created_by,created_at,updated_by,updated_at)
            VALUES(:dataset,:project,concat('Независимый контроль ',:evaluator,' ',left(:successor::TEXT,8)),
                'Контрольный набор для новой опубликованной версии evaluator; создан платформой.',
                'HELD_OUT','ACTIVE',1,:actor,clock_timestamp(),:actor,clock_timestamp())
            """).bind("dataset",command.controlDatasetId()).bind("project",command.projectId()).bind("evaluator",parent.evaluatorCode())
            .bind("successor",command.successorId()).bind("actor",command.actorUserId().toString()).fetch().rowsUpdated()
            .filter(count->count==1).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_DATASET_CONFLICT"))).then();
    }

    private Mono<Void> insertSuccessorLineage(IndependentSuccessorCommand command,ParentContext parent) {
        return database.sql("""
            INSERT INTO push_quality_golden_independent_control_successors(
                id,project_id,program_id,golden_dataset_id,parent_pipeline_run_id,parent_control_id,parent_control_dataset_id,
                successor_pipeline_run_id,control_id,control_dataset_id,evaluator_code,evaluator_version_id,profile_publication_id,
                published_fingerprint,request_fingerprint,idempotency_key_hash,created_by_user_id)
            VALUES(:id,:project,:program,:golden,:parentRun,:parentControl,:parentDataset,:run,:control,:dataset,:evaluator,
                :evaluatorVersion,:publication,:published,:request,:idempotency,:actor)
            """).bind("id",command.successorId()).bind("project",command.projectId()).bind("program",parent.programId())
            .bind("golden",parent.goldenDatasetId()).bind("parentRun",command.parentRunId()).bind("parentControl",command.parentControlId())
            .bind("parentDataset",parent.parentDatasetId()).bind("run",command.successorRunId()).bind("control",command.controlId())
            .bind("dataset",command.controlDatasetId()).bind("evaluator",parent.evaluatorCode()).bind("evaluatorVersion",command.evaluatorVersionId())
            .bind("publication",command.profilePublicationId()).bind("published",command.publishedFingerprint())
            .bind("request",command.requestFingerprint()).bind("idempotency",command.idempotencyKeyHash()).bind("actor",command.actorUserId())
            .fetch().rowsUpdated().filter(count->count==1).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_LINEAGE_CONFLICT"))).then();
    }

    private Mono<Void> insertSuccessorControl(IndependentSuccessorCommand command,ParentContext parent) {
        return database.sql("""
            INSERT INTO push_quality_golden_native_controls(id,run_id,golden_dataset_id,candidate_id,dataset_id,state,required_count)
            VALUES(:id,:run,:golden,:candidate,:dataset,'GENERATING',120)
            """).bind("id",command.controlId()).bind("run",command.successorRunId()).bind("golden",parent.goldenDatasetId())
            .bind("candidate",parent.candidateId()).bind("dataset",command.controlDatasetId()).fetch().rowsUpdated()
            .filter(count->count==1).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_CONTROL_CONFLICT"))).then();
    }

    private Mono<Void> insertSuccessorMembers(UUID controlId) {
        return database.sql("""
            INSERT INTO push_quality_golden_native_control_members(control_id,ordinal,expected_label)
            SELECT :control,n,CASE WHEN n%2=1 THEN 'PASS' ELSE 'REVIEW' END FROM generate_series(1,120) n
            """).bind("control",controlId).fetch().rowsUpdated()
            .filter(count->count==120).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_MEMBERS_INCOMPLETE"))).then();
    }

    private Mono<Void> insertSuccessorEvent(UUID runId) {
        return database.sql("""
            INSERT INTO push_quality_golden_pipeline_run_events(
                run_id,project_id,event_sequence,stage,status,stage_completed,stage_required,source_item_count,packet_count,
                current_evaluator_code,failure_code,worker_id,fence_generation,occurred_at)
            SELECT id,project_id,revision,stage,status,stage_completed,stage_required,source_item_count,packet_count,
                current_evaluator_code,failure_code,worker_id,fence_generation,updated_at
            FROM push_quality_golden_pipeline_runs WHERE id=:run
            """).bind("run",runId).fetch().rowsUpdated().filter(count->count==1)
            .switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_SUCCESSOR_EVENT_CONFLICT"))).then();
    }

    private static ExistingSuccessor successor(Row row) {
        return new ExistingSuccessor(new IndependentSuccessor(row.get("id",UUID.class),row.get("project_id",UUID.class),
            row.get("program_id",UUID.class),row.get("golden_dataset_id",UUID.class),row.get("evaluator_code",String.class),
            row.get("parent_pipeline_run_id",UUID.class),row.get("parent_control_id",UUID.class),row.get("successor_pipeline_run_id",UUID.class),
            row.get("control_id",UUID.class),row.get("control_dataset_id",UUID.class),row.get("evaluator_version_id",UUID.class),
            row.get("profile_publication_id",UUID.class),trimmed(row.get("published_fingerprint",String.class)),row.get("state",String.class),false),
            row.get("created_by_user_id",UUID.class),trimmed(row.get("request_fingerprint",String.class)),trimmed(row.get("idempotency_key_hash",String.class)));
    }

    private static String trimmed(String value) { return value==null ? null:value.trim(); }
    private static Packet packet(Row row) {
        var ordinals=new ArrayList<Integer>(); json(row,"members").forEach(value->ordinals.add(value.intValue()));
        return new Packet(row.get("id",UUID.class),row.get("packet_number",Integer.class),row.get("operation_id",UUID.class),
            row.get("attempt",Integer.class),List.copyOf(ordinals),Boolean.TRUE.equals(row.get("applied",Boolean.class)));
    }
    private static JsonNode json(Row row,String column) {
        String value=row.get(column,String.class);
        if (value==null) throw failure("GOLDEN_NATIVE_CONTROL_FROZEN_POLICY_MISSING");
        return PushGoldenInferenceProtocol.parse(value.getBytes(StandardCharsets.UTF_8));
    }
    private static PushQualityFailure failure(String code) { return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,code); }
}
