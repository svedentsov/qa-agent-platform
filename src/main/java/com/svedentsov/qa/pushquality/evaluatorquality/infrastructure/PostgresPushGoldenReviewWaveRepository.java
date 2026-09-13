package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenReviewWavePort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import java.util.UUID;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;

@Repository
public class PostgresPushGoldenReviewWaveRepository implements PushGoldenReviewWavePort {
    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    public PostgresPushGoldenReviewWaveRepository(DatabaseClient database,ReactiveTransactionManager manager) {
        this.database=database; this.transactions=TransactionalOperator.create(manager);
    }

    @Override
    public Mono<Progress> begin(Lease lease,Configuration configuration) {
        return transactions.transactional(Mono.defer(() -> {
            if (configuration==null || configuration.waveId()==null || configuration.goldenDatasetId()==null
                || configuration.initiatedBy()==null || configuration.packetSize()<1 || configuration.packetSize()>100
                || configuration.maximumAttempts()<1 || configuration.maximumAttempts()>5)
                return Mono.error(failure("GOLDEN_WAVE_CONFIGURATION_INVALID"));
            return requireLease(lease).then(database.sql("""
                    INSERT INTO push_quality_golden_wave_executions(wave_id,run_id,project_id,program_id,golden_dataset_id,
                        initiated_by_user_id,packet_size,maximum_attempts)
                    VALUES (:wave,:run,:project,:program,:dataset,:actor,:size,:attempts) ON CONFLICT (wave_id) DO NOTHING
                    """).bind("wave",configuration.waveId()).bind("project",lease.projectId()).bind("program",lease.programId())
                    .bind("run",lease.runId())
                    .bind("dataset",configuration.goldenDatasetId()).bind("actor",configuration.initiatedBy())
                    .bind("size",configuration.packetSize()).bind("attempts",configuration.maximumAttempts()).fetch().rowsUpdated())
                .then(read(lease,configuration.waveId())).flatMap(progress -> progress.configuration().equals(configuration)
                    ? Mono.just(progress):Mono.error(failure("GOLDEN_WAVE_CONFIGURATION_DRIFT")));
        }));
    }

    @Override
    public Mono<Progress> inspect(Lease lease,UUID waveId) {
        return transactions.transactional(requireLease(lease).then(read(lease,waveId)));
    }

    @Override
    public Mono<Progress> finish(Lease lease,UUID waveId,UUID operation,String code) {
        if ((operation==null)!=(code==null)) return Mono.error(failure("GOLDEN_WAVE_FAILURE_EVIDENCE_INVALID"));
        return transactions.transactional(requireLease(lease).then(read(lease,waveId)).flatMap(before -> {
            String state=code==null ? "ANNOTATED":"FAILED";
            if (!before.state().equals("ACTIVE")) {
                return before.state().equals(state) && java.util.Objects.equals(before.failureOperationId(),operation)
                    && java.util.Objects.equals(before.failureCode(),code) ? Mono.just(before)
                    : Mono.error(failure("GOLDEN_WAVE_TERMINAL_DRIFT"));
            }
            var sql=database.sql("""
                    UPDATE push_quality_golden_wave_executions SET state=:state,failure_operation_id=:operation,
                        failure_code=:code,completed_at=clock_timestamp()
                    WHERE wave_id=:wave AND project_id=:project AND program_id=:program AND state='ACTIVE'
                    """).bind("wave",waveId).bind("project",lease.projectId()).bind("program",lease.programId()).bind("state",state);
            sql=operation==null ? sql.bindNull("operation",UUID.class).bindNull("code",String.class)
                :sql.bind("operation",operation).bind("code",code);
            return sql.fetch().rowsUpdated().then(read(lease,waveId));
        }));
    }

    private Mono<Progress> read(Lease lease,UUID waveId) {
        return database.sql("""
                SELECT e.*,w.selected_size,
                    (SELECT count(*)::INTEGER FROM push_quality_golden_dataset_votes v
                        WHERE v.wave_id=w.id AND v.reviewer_role='REVIEWER_A' AND v.vote_revision=1) AS reviewer_a,
                    (SELECT count(*)::INTEGER FROM push_quality_golden_dataset_votes v
                        WHERE v.wave_id=w.id AND v.reviewer_role='REVIEWER_B' AND v.vote_revision=1) AS reviewer_b,
                    (SELECT count(*)::INTEGER FROM push_quality_golden_dataset_annotation_units u
                        WHERE u.wave_id=w.id AND u.assignment_state='ADJUDICATED') AS adjudicated,
                    (SELECT count(*)::INTEGER FROM push_quality_golden_dataset_annotation_units u
                        WHERE u.wave_id=w.id AND u.assignment_state='DISAGREEMENT') AS disagreements,
                    (SELECT p.id FROM push_quality_golden_review_packets p WHERE p.wave_id=w.id
                        AND p.member_count<>(SELECT count(*) FROM push_quality_golden_review_packet_applications a WHERE a.packet_id=p.id)
                        ORDER BY p.created_at,p.id LIMIT 1) AS pending_packet
                FROM push_quality_golden_wave_executions e JOIN push_quality_golden_dataset_waves w ON w.id=e.wave_id
                WHERE e.wave_id=:wave AND e.run_id=:run AND e.project_id=:project AND e.program_id=:program
                """).bind("wave",waveId).bind("project",lease.projectId()).bind("program",lease.programId())
            .bind("run",lease.runId())
            .map((row,ignored)->new Progress(new Configuration(waveId,row.get("golden_dataset_id",UUID.class),
                    row.get("initiated_by_user_id",UUID.class),row.get("packet_size",Integer.class),row.get("maximum_attempts",Integer.class)),
                row.get("state",String.class),row.get("failure_code",String.class),row.get("failure_operation_id",UUID.class),
                row.get("selected_size",Integer.class),row.get("reviewer_a",Integer.class),row.get("reviewer_b",Integer.class),
                row.get("adjudicated",Integer.class),row.get("disagreements",Integer.class),row.get("pending_packet",UUID.class)))
            .one().switchIfEmpty(Mono.error(failure("GOLDEN_WAVE_EXECUTION_NOT_FOUND")));
    }

    private Mono<Void> requireLease(Lease lease) {
        return database.sql("""
                SELECT id FROM push_quality_golden_pipeline_runs WHERE id=:run AND project_id=:project AND program_id=:program
                    AND worker_id=:worker AND fencing_token=:token AND fence_generation=:generation
                    AND status='RUNNING' AND lease_until>clock_timestamp() FOR UPDATE
                """).bind("run",lease.runId()).bind("project",lease.projectId()).bind("program",lease.programId())
            .bind("worker",lease.workerId()).bind("token",lease.fencingToken()).bind("generation",lease.fenceGeneration())
            .map((row,ignored)->row.get("id",UUID.class)).one()
            .switchIfEmpty(Mono.error(failure("GOLDEN_INFERENCE_OWNER_FENCED"))).then();
    }
    private static PushQualityFailure failure(String code) { return new PushQualityFailure(CONFLICT,code); }
}
