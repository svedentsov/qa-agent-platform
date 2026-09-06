package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestWorkPort;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.LeaseLostException;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/** Job-first lock order; ownership and item transitions commit in the same transaction. */
@Repository
public class PostgresPushEvaluatorTestWorkRepository implements PushEvaluatorTestWorkPort {
    private final DatabaseClient database;
    private final PushEvaluatorTestRunPort jobs;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorTestWorkRepository(DatabaseClient database,PushEvaluatorTestRunPort jobs,ReactiveTransactionManager transactions) {
        this.database=Objects.requireNonNull(database); this.jobs=Objects.requireNonNull(jobs);
        this.transactions=TransactionalOperator.create(Objects.requireNonNull(transactions));
    }

    @Override public Mono<Lease> claimNext(String owner,Duration duration) {
        return Mono.defer(()-> {
            String requiredOwner=PushEvaluatorTestWorkPort.owner(owner);
            long millis=PushEvaluatorTestWorkPort.duration(duration).toMillis();
            return database.sql("""
            SELECT job.project_id,job.id FROM push_evaluator_test_runs job
            WHERE (job.status IN ('PREPARING','RUNNING','CANCEL_REQUESTED') OR EXISTS (
                SELECT 1 FROM push_evaluation_runs operational WHERE operational.project_id=job.project_id AND operational.id=job.id
                    AND operational.evaluator_test_run_id=job.id AND operational.status NOT IN ('COMPLETED','FAILED','CANCELLED')
                ) OR EXISTS (
                    SELECT 1 FROM push_evaluator_test_pending_accounting_v784 pending
                    WHERE pending.project_id=job.project_id AND pending.run_id=job.id
                ))
                AND NOT EXISTS(SELECT 1 FROM push_evaluator_test_work work WHERE work.project_id=job.project_id AND work.run_id=job.id
                    AND work.lease_expires_at>clock_timestamp())
            ORDER BY CASE WHEN job.status='CANCEL_REQUESTED' THEN 0 ELSE 1 END,job.updated_at,job.id
            LIMIT 1 FOR UPDATE OF job SKIP LOCKED
            """).map((row,metadata)->new Scope(row.get("project_id",UUID.class),row.get("id",UUID.class))).one()
            .flatMap(scope->database.sql("""
                INSERT INTO push_evaluator_test_work(project_id,run_id,lease_owner,fencing_token,claimed_at,renewed_at,lease_expires_at)
                VALUES(:project,:run,:owner,:token,clock_timestamp(),clock_timestamp(),clock_timestamp()+(:millis*interval '1 millisecond'))
                ON CONFLICT(project_id,run_id) DO UPDATE SET lease_owner=EXCLUDED.lease_owner,fencing_token=EXCLUDED.fencing_token,
                    claimed_at=EXCLUDED.claimed_at,renewed_at=EXCLUDED.renewed_at,lease_expires_at=EXCLUDED.lease_expires_at
                WHERE push_evaluator_test_work.lease_expires_at<=clock_timestamp()
                RETURNING *
                """).bind("project",scope.project).bind("run",scope.run).bind("owner",requiredOwner)
                .bind("token",UUID.randomUUID()).bind("millis",millis)
                .map((row,metadata)->lease(row)).one());
        }).as(transactions::transactional);
    }

    @Override public Mono<Boolean> renew(Lease lease,Duration duration) {
        return Mono.defer(()->database.sql("""
            UPDATE push_evaluator_test_work SET renewed_at=clock_timestamp(),lease_expires_at=clock_timestamp()+(:millis*interval '1 millisecond')
            WHERE project_id=:project AND run_id=:run AND fencing_token=:token AND lease_owner=:owner AND lease_expires_at>clock_timestamp()
            """).bind("project",lease.projectId()).bind("run",lease.runId()).bind("token",lease.token()).bind("owner",lease.owner())
            .bind("millis",PushEvaluatorTestWorkPort.duration(duration).toMillis()).fetch().rowsUpdated().map(count->count==1));
    }

    @Override public Mono<Void> release(Lease lease) {
        return database.sql("""
            UPDATE push_evaluator_test_work SET renewed_at=clock_timestamp(),lease_expires_at=clock_timestamp()
            WHERE project_id=:project AND run_id=:run AND fencing_token=:token AND lease_owner=:owner AND lease_expires_at>clock_timestamp()
            """).bind("project",lease.projectId()).bind("run",lease.runId()).bind("token",lease.token()).bind("owner",lease.owner())
            .fetch().rowsUpdated().then();
    }

    @Override public Mono<PushEvaluatorTestRunPort.Snapshot> requireOwned(Lease lease) {
        return locked(lease).then(Mono.defer(()->jobs.find(lease.projectId(),lease.runId())))
            .switchIfEmpty(Mono.error(new LeaseLostException())).as(transactions::transactional);
    }

    @Override public Mono<PushEvaluatorTestRunPort.SelectedItem> nextItem(Lease lease) {
        return locked(lease).flatMap(now->jobs.find(lease.projectId(),lease.runId()).flatMap(snapshot->{
            var running=snapshot.items().stream().filter(item->item.status()==PushEvaluatorTestRunPort.ItemStatus.RUNNING).toList();
            if (!running.isEmpty()) return Mono.just(running.getFirst());
            return jobs.claimNext(lease.projectId(),lease.runId(),now.isBefore(snapshot.job().updatedAt())?snapshot.job().updatedAt():now);
        })).as(transactions::transactional);
    }

    private Mono<Instant> locked(Lease lease) {
        return Mono.defer(()->database.sql("SELECT id FROM push_evaluator_test_runs WHERE project_id=:project AND id=:run FOR UPDATE")
            .bind("project",lease.projectId()).bind("run",lease.runId()).map((row,metadata)->row.get("id",UUID.class)).one()
            .flatMap(ignored->database.sql("""
                SELECT clock_timestamp() AS checked_at FROM push_evaluator_test_work
                WHERE project_id=:project AND run_id=:run AND fencing_token=:token AND lease_owner=:owner AND lease_expires_at>clock_timestamp()
                FOR UPDATE
                """).bind("project",lease.projectId()).bind("run",lease.runId()).bind("token",lease.token()).bind("owner",lease.owner())
                .map((row,metadata)->row.get("checked_at",OffsetDateTime.class).toInstant()).one())
            .switchIfEmpty(Mono.error(new LeaseLostException())));
    }
    private static Lease lease(Row row) {
        return new Lease(row.get("project_id",UUID.class),row.get("run_id",UUID.class),row.get("lease_owner",String.class),row.get("fencing_token",UUID.class),
            row.get("claimed_at",OffsetDateTime.class).toInstant(),row.get("lease_expires_at",OffsetDateTime.class).toInstant());
    }
    private record Scope(UUID project,UUID run) { }
}
