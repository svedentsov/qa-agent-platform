package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWorkerPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort.Stage;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import java.time.Duration;
import java.util.UUID;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWorkerPort.TECHNICAL_FAILURE_EXHAUSTED_CODE;

/** Short PostgreSQL transactions only; never holds a transaction across model HTTP. */
@Repository
public class PostgresPushGoldenNativeWorkerRepository implements PushGoldenNativeWorkerPort {
    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    public PostgresPushGoldenNativeWorkerRepository(DatabaseClient database,ReactiveTransactionManager manager) {
        this.database=database; this.transactions=TransactionalOperator.create(manager);
    }

    @Override public Mono<Void> reconcileTerminalParents() {
        return transactions.transactional(database.sql("""
                UPDATE push_quality_golden_pipeline_run_datasets child SET
                    status='FAILED',
                    failure_code=coalesce(parent.failure_code,'GOLDEN_NATIVE_PARENT_FAILURE_PROPAGATED'),
                    revision=child.revision+1,updated_at=clock_timestamp()
                FROM push_quality_golden_pipeline_runs parent
                WHERE child.run_id=parent.id AND parent.status='FAILED'
                    AND child.status IN ('PENDING','RUNNING')
                """).fetch().rowsUpdated()
            .then(database.sql("""
                UPDATE push_quality_golden_pipeline_stage_attempts attempt SET
                    state=CASE WHEN attempt.state='IN_FLIGHT' THEN 'UNKNOWN' ELSE 'FAILED' END,
                    failure_code=coalesce(parent.failure_code,'GOLDEN_NATIVE_PARENT_FAILURE_PROPAGATED'),
                    worker_id=coalesce(attempt.worker_id,parent.worker_id),
                    fencing_token=coalesce(attempt.fencing_token,parent.fencing_token),
                    fence_generation=coalesce(attempt.fence_generation,parent.fence_generation),
                    lease_until=coalesce(attempt.lease_until,parent.lease_until),
                    heartbeat_at=coalesce(attempt.heartbeat_at,parent.heartbeat_at),
                    completed_at=clock_timestamp(),revision=attempt.revision+1,updated_at=clock_timestamp()
                FROM push_quality_golden_pipeline_runs parent
                WHERE attempt.run_id=parent.id AND parent.status='FAILED'
                    AND attempt.state IN ('PENDING','IN_FLIGHT')
                """).fetch().rowsUpdated()).then());
    }

    @Override public Mono<Work> claimNext(String workerId,Duration leaseDuration) {
        long seconds=leaseSeconds(leaseDuration);
        if (workerId==null || !workerId.matches("[A-Za-z0-9_.:-]{1,128}"))
            return Mono.error(failure("GOLDEN_NATIVE_WORKER_ID_INVALID"));
        return transactions.transactional(database.sql("""
                SELECT r.id,w.wave_id,w.golden_dataset_id FROM push_quality_golden_pipeline_runs r
                JOIN push_quality_golden_native_run_dispatch q ON q.run_id=r.id
                JOIN LATERAL (SELECT candidate.wave_id,candidate.golden_dataset_id FROM (
                    SELECT e.wave_id,e.golden_dataset_id,0 AS priority,e.created_at FROM push_quality_golden_wave_executions e
                        JOIN push_quality_golden_dataset_waves w ON w.id=e.wave_id
                        WHERE e.run_id=r.id AND (e.state='ACTIVE' OR (e.state='ANNOTATED' AND (
                            w.status IN ('LABELING','ADJUDICATING') OR (w.status='INSUFFICIENT_EVIDENCE'
                                AND EXISTS(SELECT 1 FROM push_quality_golden_native_targets t
                                    JOIN push_quality_golden_datasets d ON d.id=t.golden_dataset_id
                                    WHERE t.run_id=r.id AND t.golden_dataset_id=e.golden_dataset_id AND d.current_wave_number=w.wave_number)
                                AND NOT EXISTS(SELECT 1 FROM push_quality_golden_native_readiness_exhaustions x
                                    WHERE x.run_id=r.id AND x.golden_dataset_id=e.golden_dataset_id)))))
                    UNION ALL
                    SELECT NULL::UUID,t.golden_dataset_id,1,t.admitted_at FROM push_quality_golden_native_targets t
                        WHERE t.run_id=r.id AND t.wave_id IS NULL
                    UNION ALL
                    SELECT e.wave_id,e.golden_dataset_id,2,e.created_at FROM push_quality_golden_wave_executions e
                        JOIN push_quality_golden_dataset_waves w ON w.id=e.wave_id AND w.status='READY'
                        JOIN push_quality_golden_native_targets t ON t.run_id=e.run_id AND t.golden_dataset_id=e.golden_dataset_id
                        WHERE e.run_id=r.id AND e.state='ANNOTATED' AND NOT EXISTS(
                            SELECT 1 FROM push_quality_golden_dataset_release_candidates c WHERE c.golden_dataset_id=e.golden_dataset_id)
                    UNION ALL
                    SELECT NULL::UUID,t.golden_dataset_id,3,c.created_at FROM push_quality_golden_native_targets t
                        JOIN push_quality_golden_dataset_release_candidates c ON c.golden_dataset_id=t.golden_dataset_id
                        WHERE t.run_id=r.id
                    ) candidate JOIN push_quality_golden_native_dataset_dispatch scheduling
                        ON scheduling.run_id=r.id AND scheduling.golden_dataset_id=candidate.golden_dataset_id
                            AND scheduling.next_attempt_at<=clock_timestamp()
                    WHERE EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d
                        WHERE d.run_id=r.id AND d.golden_dataset_id=candidate.golden_dataset_id AND d.status IN ('PENDING','RUNNING'))
                    ORDER BY priority,created_at,golden_dataset_id LIMIT 1) w ON TRUE
                WHERE r.status='RUNNING' AND q.next_attempt_at<=clock_timestamp()
                    AND (r.lease_until<=clock_timestamp() OR r.worker_id=:worker)
                ORDER BY q.next_attempt_at,r.started_at,r.id LIMIT 1 FOR UPDATE OF r SKIP LOCKED
                """).bind("worker",workerId).map((row,ignored)->new UUID[]{row.get("id",UUID.class),row.get("wave_id",UUID.class),row.get("golden_dataset_id",UUID.class)})
            .one().flatMap(ids -> database.sql("""
                WITH observed AS MATERIALIZED (SELECT clock_timestamp() AS moment)
                UPDATE push_quality_golden_pipeline_runs SET worker_id=:worker,
                    fencing_token=CASE WHEN lease_until<=observed.moment THEN :token ELSE fencing_token END,
                    fence_generation=CASE WHEN lease_until<=observed.moment
                        THEN nextval('push_quality_golden_pipeline_fence_generation') ELSE fence_generation END,
                    lease_until=greatest(lease_until,observed.moment+make_interval(secs=>:seconds)),
                    heartbeat_at=observed.moment,updated_at=observed.moment,revision=revision+1
                FROM observed WHERE id=:run RETURNING id,project_id,program_id,worker_id,fencing_token,fence_generation
                """).bind("worker",workerId).bind("token",UUID.randomUUID()).bind("seconds",seconds).bind("run",ids[0])
                .map((row,ignored)->new Work(new Lease(row.get("project_id",UUID.class),row.get("program_id",UUID.class),
                    row.get("id",UUID.class),row.get("worker_id",String.class),row.get("fencing_token",UUID.class),
                    row.get("fence_generation",Long.class)),ids[2],ids[1])).one()
                .flatMap(work -> event(work.lease().runId()).thenReturn(work))));
    }

    @Override public Mono<Void> renewAndProject(Work work,Duration leaseDuration) {
        long seconds=leaseSeconds(leaseDuration);
        var lease=work.lease();
        return transactions.transactional(lock(work).then(database.sql("""
                WITH facts AS (
                    SELECT e.golden_dataset_id,
                        sum(w.selected_size*3)::INTEGER AS required,
                        sum((SELECT count(*) FROM push_quality_golden_dataset_votes v
                                WHERE v.wave_id=w.id AND v.reviewer_role IN ('REVIEWER_A','REVIEWER_B') AND v.vote_revision=1)
                            +(SELECT count(*) FROM push_quality_golden_dataset_annotation_units u
                                WHERE u.wave_id=w.id AND u.assignment_state='ADJUDICATED'))::INTEGER AS completed,
                        (bool_or(e.state='FAILED') OR bool_or(x.wave_id IS NOT NULL)) AS failed,
                        max(coalesce(e.failure_code,x.failure_code)) AS failure_code,
                        count(*) FILTER (WHERE w.status IN ('READY','INSUFFICIENT_EVIDENCE'))::INTEGER AS assessed,
                        count(*)::INTEGER AS wave_count
                    FROM push_quality_golden_wave_executions e JOIN push_quality_golden_dataset_waves w ON w.id=e.wave_id
                    LEFT JOIN push_quality_golden_native_readiness_exhaustions x ON x.run_id=e.run_id AND x.golden_dataset_id=e.golden_dataset_id
                    WHERE e.run_id=:run GROUP BY e.golden_dataset_id
                )
                UPDATE push_quality_golden_pipeline_run_datasets d SET
                    stage=CASE WHEN f.assessed>0 OR d.stage_rank=7 THEN 'READINESS' ELSE 'ANNOTATION' END,
                    stage_rank=CASE WHEN f.assessed>0 OR d.stage_rank=7 THEN 7 ELSE 6 END,
                    status=CASE WHEN f.failed THEN 'FAILED' ELSE 'RUNNING' END,
                    completed_count=CASE WHEN f.assessed>0 OR d.stage_rank=7 THEN f.assessed ELSE f.completed END,
                    required_count=CASE WHEN f.assessed>0 OR d.stage_rank=7 THEN f.wave_count ELSE f.required END,
                    failure_code=coalesce(f.failure_code,(SELECT s.last_failure_code FROM push_quality_golden_native_dataset_dispatch s
                        WHERE s.run_id=d.run_id AND s.golden_dataset_id=d.golden_dataset_id)),
                    revision=d.revision+1,updated_at=clock_timestamp()
                FROM facts f WHERE d.run_id=:run AND d.golden_dataset_id=f.golden_dataset_id AND d.stage_rank<=7
                    AND d.status IN ('PENDING','RUNNING')
                """).bind("run",lease.runId()).fetch().rowsUpdated())
            .then(database.sql("""
                WITH phase AS (SELECT greatest(6,max(d.stage_rank)) AS rank
                    FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=:run)
                UPDATE push_quality_golden_pipeline_runs r SET
                    stage=CASE WHEN stage_rank<=phase.rank THEN CASE phase.rank WHEN 6 THEN 'ANNOTATION' WHEN 7 THEN 'READINESS'
                        WHEN 8 THEN 'MATERIALIZE' WHEN 9 THEN 'CONTROL' WHEN 10 THEN 'DECISION' WHEN 11 THEN 'MANIFEST'
                        WHEN 12 THEN 'COMPLETE' END ELSE stage END,
                    stage_rank=greatest(stage_rank,phase.rank),
                    stage_completed=CASE WHEN stage_rank<=phase.rank AND phase.rank=7 THEN (SELECT
                        sum(CASE WHEN d.stage_rank=7 THEN d.completed_count WHEN d.status='FAILED' THEN 1 ELSE 0 END)::INTEGER
                        FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id)
                        WHEN stage_rank<=phase.rank THEN (SELECT count(*)::INTEGER
                        FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id
                            AND (d.status IN ('FAILED','BLOCKED') OR (d.stage_rank>=phase.rank AND d.completed_count=d.required_count))) ELSE stage_completed END,
                    stage_required=CASE WHEN stage_rank<=phase.rank AND phase.rank=7 THEN (SELECT
                        sum(CASE WHEN d.stage_rank=7 THEN d.required_count ELSE 1 END)::INTEGER
                        FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id)
                        WHEN stage_rank<=phase.rank THEN (SELECT count(*)::INTEGER
                        FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id) ELSE stage_required END,
                    packet_count=greatest(packet_count,(SELECT count(*)::INTEGER
                        FROM push_quality_golden_inference_operations o WHERE o.original_run_id=r.id)),
                    source_item_count=greatest(source_item_count,(SELECT count(*)::INTEGER
                        FROM push_quality_golden_dataset_source_items s
                        JOIN push_quality_golden_pipeline_run_datasets d ON d.golden_dataset_id=s.golden_dataset_id
                            AND d.project_id=s.project_id AND d.evaluator_code=s.evaluator_code
                        WHERE d.run_id=r.id)),
                    current_evaluator_code=(SELECT d.evaluator_code FROM push_quality_golden_datasets d
                        WHERE d.id=:dataset AND d.project_id=r.project_id AND d.program_id=r.program_id),
                    lease_until=greatest(lease_until,clock_timestamp()+make_interval(secs=>:seconds)),
                    heartbeat_at=clock_timestamp(),updated_at=clock_timestamp(),revision=revision+1
                FROM phase WHERE r.id=:run
                """).bind("run",lease.runId()).bind("dataset",work.goldenDatasetId()).bind("seconds",seconds).fetch().rowsUpdated())
            .then(event(lease.runId())));
    }

    @Override public Mono<Void> defer(Work work,String failureCode,Duration delay) {
        if (delay==null || delay.isNegative() || delay.compareTo(Duration.ofMinutes(5))>0
            || (failureCode!=null && !failureCode.matches("[A-Z][A-Z0-9_]{1,159}")))
            return Mono.error(failure("GOLDEN_NATIVE_RETRY_INVALID"));
        return transactions.transactional(lock(work).then(Mono.defer(() -> {
            var query=database.sql("""
                    WITH admission AS (
                        SELECT maximum_attempts
                        FROM push_quality_golden_native_admissions
                        WHERE run_id=:run
                    ), updated AS (
                        UPDATE push_quality_golden_native_dataset_dispatch scheduling
                        SET next_attempt_at=CASE WHEN :code IS NOT NULL
                                AND scheduling.consecutive_failures+1>=admission.maximum_attempts
                            THEN clock_timestamp()
                            ELSE clock_timestamp()+make_interval(secs=>:delay)
                            END,
                            last_failure_code=:code,
                            consecutive_failures=CASE WHEN :code IS NULL THEN 0 ELSE scheduling.consecutive_failures+1 END,
                            updated_at=clock_timestamp()
                        FROM admission
                        WHERE scheduling.run_id=:run AND scheduling.golden_dataset_id=:dataset
                        RETURNING :code IS NOT NULL
                            AND scheduling.consecutive_failures>=admission.maximum_attempts AS exhausted
                    )
                    SELECT exhausted FROM updated
                    """).bind("run",work.lease().runId()).bind("dataset",work.goldenDatasetId())
                .bind("delay",delay.toSeconds());
            query=failureCode==null ? query.bindNull("code",String.class):query.bind("code",failureCode);
            return query.map((row,ignored)->Boolean.TRUE.equals(row.get("exhausted",Boolean.class))).one()
                .switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_DISPATCH_MISSING")))
                .flatMap(exhausted -> {
                    String persistedCode=exhausted ? TECHNICAL_FAILURE_EXHAUSTED_CODE:failureCode;
                    return (exhausted ? terminalizeDataset(work):Mono.<Void>empty())
                        .then(updateRunDispatch(work))
                        .then(updateDatasetFailure(work,persistedCode,exhausted))
                        .then(updateRunFailure(work,persistedCode))
                        .then(event(work.lease().runId()));
                });
        })));
    }

    @Override public Mono<Void> terminalizeStage(Work work,Stage stage,String failureCode) {
        if (stage==null || failureCode==null || !failureCode.matches("[A-Z][A-Z0-9_]{1,159}"))
            return Mono.error(failure("GOLDEN_NATIVE_STAGE_TERMINALIZATION_INVALID"));
        return transactions.transactional(lock(work).then(database.sql("""
                UPDATE push_quality_golden_pipeline_run_datasets SET
                    stage=CASE WHEN stage_rank<=:rank THEN :stage ELSE stage END,
                    stage_rank=greatest(stage_rank,:rank),status='FAILED',
                    completed_count=completed_count,required_count=greatest(required_count,1),
                    failure_code=:code,revision=revision+1,updated_at=clock_timestamp()
                WHERE run_id=:run AND golden_dataset_id=:dataset AND status IN ('PENDING','RUNNING')
                """).bind("stage",stage.name()).bind("rank",stage.rank()).bind("code",failureCode)
            .bind("run",work.lease().runId()).bind("dataset",work.goldenDatasetId()).fetch().rowsUpdated()
            .flatMap(updated -> updated == 1
                ? updateRunDispatch(work).then(updateRunFailure(work,failureCode)).then(event(work.lease().runId()))
                : sameTerminalStage(work,stage,failureCode))));
    }

    /** A replay after the stage journal committed must not append another run event or overwrite its failure. */
    private Mono<Void> sameTerminalStage(Work work,Stage stage,String failureCode) {
        return database.sql("""
                SELECT 1 FROM push_quality_golden_pipeline_run_datasets
                WHERE run_id=:run AND golden_dataset_id=:dataset AND stage=:stage AND stage_rank=:rank
                    AND status='FAILED' AND failure_code=:code
                """).bind("run",work.lease().runId()).bind("dataset",work.goldenDatasetId())
            .bind("stage",stage.name()).bind("rank",stage.rank()).bind("code",failureCode)
            .map((row,ignored)->1).one()
            .switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_STAGE_TERMINALIZATION_CONFLICT"))).then();
    }

    private Mono<Void> terminalizeDataset(Work work) {
        return database.sql("""
                UPDATE push_quality_golden_pipeline_run_datasets SET status='FAILED',failure_code=:code,
                    revision=revision+1,updated_at=clock_timestamp()
                WHERE run_id=:run AND golden_dataset_id=:dataset AND status IN ('PENDING','RUNNING')
                """).bind("run",work.lease().runId()).bind("dataset",work.goldenDatasetId())
            .bind("code",TECHNICAL_FAILURE_EXHAUSTED_CODE).fetch().rowsUpdated().then();
    }

    private Mono<Void> updateRunDispatch(Work work) {
        return database.sql("""
                UPDATE push_quality_golden_native_run_dispatch q SET next_attempt_at=coalesce((
                    SELECT min(s.next_attempt_at) FROM push_quality_golden_native_dataset_dispatch s
                    JOIN push_quality_golden_pipeline_run_datasets d ON d.run_id=s.run_id AND d.golden_dataset_id=s.golden_dataset_id
                    WHERE s.run_id=q.run_id AND d.status IN ('PENDING','RUNNING')),clock_timestamp()),updated_at=clock_timestamp()
                WHERE q.run_id=:run
                """).bind("run",work.lease().runId()).fetch().rowsUpdated().then();
    }

    private Mono<Void> updateDatasetFailure(Work work,String failureCode,boolean terminalized) {
        var query=database.sql("""
                UPDATE push_quality_golden_pipeline_run_datasets SET
                    status=CASE WHEN :terminalized THEN 'FAILED' ELSE status END,
                    failure_code=:code,revision=revision+1,updated_at=clock_timestamp()
                WHERE run_id=:run AND golden_dataset_id=:dataset AND status IN ('PENDING','RUNNING')
                """).bind("run",work.lease().runId()).bind("dataset",work.goldenDatasetId())
            .bind("terminalized",terminalized);
        query=failureCode==null ? query.bindNull("code",String.class):query.bind("code",failureCode);
        return query.fetch().rowsUpdated().then();
    }

    private Mono<Void> updateRunFailure(Work work,String failureCode) {
        var query=database.sql("""
                UPDATE push_quality_golden_pipeline_runs SET failure_code=:code,revision=revision+1,
                    updated_at=clock_timestamp() WHERE id=:run
                """).bind("run",work.lease().runId());
        query=failureCode==null ? query.bindNull("code",String.class):query.bind("code",failureCode);
        return query.fetch().rowsUpdated().then();
    }

    @Override public Mono<Void> finishNativeRun(Work work) {
        return transactions.transactional(lock(work).then(database.sql("""
                UPDATE push_quality_golden_pipeline_runs r SET
                    status=CASE WHEN NOT EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id AND d.status='COMPLETED') THEN 'FAILED'
                        WHEN EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id AND d.status<>'COMPLETED') THEN 'COMPLETED_WITH_REJECTIONS'
                        ELSE 'COMPLETED' END,
                    failure_code=CASE WHEN EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id AND d.status<>'COMPLETED')
                        THEN 'GOLDEN_NATIVE_DATASETS_FAILED' ELSE NULL END,
                    stage=CASE WHEN EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id AND d.status='COMPLETED') THEN 'COMPLETE' ELSE stage END,
                    stage_rank=CASE WHEN EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id AND d.status='COMPLETED') THEN 12 ELSE stage_rank END,
                    stage_completed=CASE WHEN EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id AND d.status='COMPLETED')
                        THEN (SELECT count(*)::INTEGER FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id) ELSE stage_completed END,
                    stage_required=CASE WHEN EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id AND d.status='COMPLETED')
                        THEN (SELECT count(*)::INTEGER FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id) ELSE stage_required END,
                    current_evaluator_code=NULL,completed_at=clock_timestamp(),updated_at=clock_timestamp(),revision=revision+1
                WHERE r.id=:run AND EXISTS(SELECT 1 FROM push_quality_golden_native_admissions a WHERE a.run_id=r.id)
                    AND EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id)
                    AND NOT EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d
                        WHERE d.run_id=r.id AND d.status NOT IN ('FAILED','BLOCKED','COMPLETED'))
                    AND NOT EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d
                        JOIN push_quality_golden_datasets g ON g.id=d.golden_dataset_id
                        WHERE d.run_id=r.id AND d.status='COMPLETED' AND g.status<>'PUBLISHED')
                    AND NOT EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d
                        WHERE d.run_id=r.id AND d.status='COMPLETED' AND NOT EXISTS (
                            SELECT 1 FROM push_quality_golden_working_successors successor
                            JOIN push_quality_golden_native_controls control ON control.id=successor.native_control_id
                            JOIN push_quality_golden_working_release_receipts receipt ON receipt.successor_id=successor.id
                            WHERE control.run_id=r.id AND successor.golden_dataset_id=d.golden_dataset_id
                                AND successor.project_id=r.project_id AND successor.state='RELEASED'
                                AND receipt.release_hash=successor.release_hash))
                """).bind("run",work.lease().runId()).fetch().rowsUpdated())
            .flatMap(updated -> updated==1 ? event(work.lease().runId()):Mono.empty()));
    }

    @Override public Mono<Void> preserveControlFailure(Work work) {
        return transactions.transactional(lock(work).then(database.sql("""
                INSERT INTO push_quality_golden_native_control_recovery_blocks(run_id,golden_dataset_id,previous_control_id)
                SELECT :run,c.golden_dataset_id,c.id FROM push_quality_golden_native_controls c
                JOIN push_quality_golden_native_admissions a ON a.run_id=c.run_id AND a.project_id=:project AND a.program_id=:program
                WHERE c.golden_dataset_id=:dataset AND c.state='FAILED' AND NOT native_control_recovery_available_v849(c.id)
                    AND NOT EXISTS(SELECT 1 FROM push_quality_golden_native_controls next WHERE next.previous_control_id=c.id)
                ON CONFLICT(run_id,golden_dataset_id) DO NOTHING
                """).bind("run",work.lease().runId()).bind("project",work.lease().projectId()).bind("program",work.lease().programId())
                .bind("dataset",work.goldenDatasetId()).fetch().rowsUpdated())
            .then(database.sql("""
                UPDATE push_quality_golden_pipeline_run_datasets d SET stage=p.stage,stage_rank=p.stage_rank,status='FAILED',
                    completed_count=p.completed_count,required_count=p.required_count,failure_code=p.failure_code,
                    revision=d.revision+1,updated_at=clock_timestamp()
                FROM push_quality_golden_native_control_recovery_blocks b
                JOIN push_quality_golden_native_controls c ON c.id=b.previous_control_id
                JOIN push_quality_golden_pipeline_run_datasets p ON p.run_id=c.run_id AND p.golden_dataset_id=c.golden_dataset_id
                WHERE d.run_id=b.run_id AND d.golden_dataset_id=b.golden_dataset_id AND b.run_id=:run AND b.golden_dataset_id=:dataset
                    AND d.status IN ('PENDING','RUNNING')
                """).bind("run",work.lease().runId()).bind("dataset",work.goldenDatasetId()).fetch().rowsUpdated())
            .then(database.sql("""
                UPDATE push_quality_golden_pipeline_runs SET revision=revision+1,updated_at=clock_timestamp(),
                    failure_code='GOLDEN_NATIVE_CONTROL_RECOVERY_NOT_PROVEN' WHERE id=:run
                """).bind("run",work.lease().runId()).fetch().rowsUpdated())
            .then(event(work.lease().runId()))
            .then(renewAndProject(work,Duration.ofSeconds(90))).then(finishNativeRun(work)));
    }

    @Override public Mono<Void> projectMaterialization(Work work,UUID candidateId) {
        return transactions.transactional(lock(work).then(database.sql("""
                UPDATE push_quality_golden_pipeline_run_datasets d SET stage='MATERIALIZE',stage_rank=8,
                    status='RUNNING',completed_count=1,required_count=1,failure_code=NULL,revision=d.revision+1,updated_at=clock_timestamp()
                WHERE d.run_id=:run AND d.golden_dataset_id=:dataset AND d.stage_rank<=8 AND d.status IN ('PENDING','RUNNING')
                    AND EXISTS(SELECT 1 FROM push_quality_golden_dataset_release_candidates c
                        WHERE c.id=:candidate AND c.golden_dataset_id=d.golden_dataset_id AND c.project_id=d.project_id)
                """).bind("run",work.lease().runId()).bind("dataset",work.goldenDatasetId()).bind("candidate",candidateId)
            .fetch().rowsUpdated().filter(updated -> updated==1)
            .switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_MATERIALIZATION_PROJECTION_CONFLICT"))))
            .then(renewAndProject(work,Duration.ofSeconds(90))));
    }

    private Mono<Void> lock(Work work) {
        var lease=work.lease();
        var query=database.sql("""
                SELECT id FROM push_quality_golden_pipeline_runs r WHERE id=:run AND project_id=:project AND program_id=:program
                    AND worker_id=:worker AND fencing_token=:token AND fence_generation=:generation
                    AND status='RUNNING' AND lease_until>clock_timestamp()
                    AND ((:wave IS NOT NULL AND EXISTS(SELECT 1 FROM push_quality_golden_wave_executions e
                        WHERE e.run_id=r.id AND e.wave_id=:wave AND e.golden_dataset_id=:dataset))
                        OR (:wave IS NULL AND EXISTS(SELECT 1 FROM push_quality_golden_native_targets t
                            WHERE t.run_id=r.id AND t.golden_dataset_id=:dataset)))
                    FOR UPDATE
                """).bind("run",lease.runId()).bind("project",lease.projectId()).bind("program",lease.programId())
            .bind("dataset",work.goldenDatasetId()).bind("worker",lease.workerId()).bind("token",lease.fencingToken()).bind("generation",lease.fenceGeneration());
        query=work.waveId()==null ? query.bindNull("wave",UUID.class):query.bind("wave",work.waveId());
        return query
            .map((row,ignored)->row.get("id",UUID.class)).one()
            .switchIfEmpty(Mono.error(failure("GOLDEN_INFERENCE_OWNER_FENCED"))).then();
    }
    private Mono<Void> event(UUID runId) {
        return database.sql("""
                INSERT INTO push_quality_golden_pipeline_run_events(run_id,project_id,event_sequence,stage,status,
                    stage_completed,stage_required,source_item_count,packet_count,current_evaluator_code,failure_code,
                    worker_id,fence_generation,occurred_at)
                SELECT id,project_id,revision,stage,status,stage_completed,stage_required,source_item_count,packet_count,
                    current_evaluator_code,failure_code,worker_id,fence_generation,updated_at
                FROM push_quality_golden_pipeline_runs WHERE id=:run
                """).bind("run",runId).fetch().rowsUpdated().then();
    }
    private static long leaseSeconds(Duration duration) {
        if (duration==null || duration.compareTo(Duration.ofSeconds(2))<0 || duration.compareTo(Duration.ofMinutes(20))>0)
            throw failure("GOLDEN_NATIVE_LEASE_DURATION_INVALID");
        return duration.toSeconds();
    }
    private static PushQualityFailure failure(String code) { return new PushQualityFailure(CONFLICT,code); }
}
