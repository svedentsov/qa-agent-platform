package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestWorkPort.Lease;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

/** Commits canonical bounded envelopes, never a profile verdict or control evidence. */
@Repository
public class PostgresPushEvaluatorTestCompletionRepository implements PushEvaluatorTestCompletionPort {
    private final DatabaseClient database;
    private final PushEvaluatorTestRunPort jobs;
    private final PushEvaluatorTestWorkPort work;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorTestCompletionRepository(DatabaseClient database,PushEvaluatorTestRunPort jobs,
        PushEvaluatorTestWorkPort work,ObjectMapper mapper,ReactiveTransactionManager transactions) {
        this.database=Objects.requireNonNull(database); this.jobs=Objects.requireNonNull(jobs); this.work=Objects.requireNonNull(work);
        this.mapper=Objects.requireNonNull(mapper); this.transactions=TransactionalOperator.create(Objects.requireNonNull(transactions));
    }

    @Override public Mono<Snapshot> complete(Lease lease,SelectedItem item,EvaluatorResultEnvelope result,String failureCode) {
        return Mono.defer(()->work.requireOwned(lease).flatMap(snapshot->{
            requireResult(snapshot.job(),result,failureCode);
            if (snapshot.items().stream().noneMatch(selected->selected.itemId().equals(item.itemId())
                && selected.executionItemId().equals(item.executionItemId()))) return Mono.error(failure("TEST_RESULT_ITEM_CHANGED"));
            ItemStatus outcome=failureCode==null?ItemStatus.COMPLETED:ItemStatus.FAILED;
            return monotonicNow(snapshot.job()).flatMap(now->requireSettled(lease,item.executionItemId()).then(projectItem(lease,item,result,failureCode,now))
                .then(jobs.finish(lease.projectId(),lease.runId(),item.itemId(),item.stateRevision(),outcome,failureCode,now))
                .flatMap(finished->projectRun(lease,finished,now).thenReturn(finished)));
        }).flatMap(snapshot->work.requireOwned(lease).thenReturn(snapshot))).as(transactions::transactional);
    }

    @Override public Mono<Snapshot> failRemaining(Lease lease,String failureCode) {
        if (failureCode==null || !failureCode.matches("[A-Z][A-Z0-9_]{0,119}")) return Mono.error(new IllegalArgumentException("A safe failure code is required"));
        return failNext(lease,failureCode,20);
    }

    private Mono<Snapshot> failNext(Lease lease,String code,int remaining) {
        if (remaining==0) return reconcile(lease);
        return work.nextItem(lease).flatMap(item->complete(lease,item,null,code).flatMap(ignored->failNext(lease,code,remaining-1)))
            .switchIfEmpty(Mono.defer(()->reconcile(lease)));
    }

    @Override public Mono<Snapshot> reconcile(Lease lease) {
        return work.requireOwned(lease).flatMap(snapshot->monotonicNow(snapshot.job())
            .flatMap(now->projectRun(lease,snapshot,now).then(work.requireOwned(lease)).thenReturn(snapshot))).as(transactions::transactional);
    }

    private Mono<Void> projectItem(Lease lease,SelectedItem item,EvaluatorResultEnvelope result,String code,Instant now) {
        var fields=new java.util.LinkedHashMap<String,Object>();
        fields.put("executionKind","EVALUATOR_TEST"); fields.put("evidenceRole","DIAGNOSTIC");
        fields.put("evaluatorResults",result==null?List.of():List.of(result));
        if (code!=null) fields.put("diagnosticFailureCode",code);
        Json metrics=Json.of(PushEvaluatorTestJson.write(mapper,fields));
        String status=code==null?"COMPLETED":"FAILED";
        // This counter is the logical row evaluation attempt, not the number
        // of semantic calls/retries. Their exact count lives in stage attempts.
        return database.sql("""
            UPDATE push_row_evaluations SET status=:status,semantic_state=:status,display_metrics_json=:metrics,
                completed_at=:now,version=version+1,
                attempt_count=GREATEST(attempt_count,1)
            WHERE project_id=:project AND source_run_id=:run AND id=:evaluation AND source_row_id=:row
                AND profile_version IS NULL AND NOT contributes_to_batch_verdict AND status='EVALUATING'
            """).bind("status",status).bind("metrics",metrics).bind("now",now.atOffset(ZoneOffset.UTC))
            .bind("project",lease.projectId()).bind("run",lease.runId()).bind("row",item.executionItemId())
            .bind("evaluation",PushEvaluatorTestRuntimeSnapshot.evaluationId(item.executionItemId())).fetch().rowsUpdated()
            .flatMap(count->count==1?Mono.just(true):database.sql("""
                SELECT count(*) AS n FROM push_row_evaluations WHERE project_id=:project AND source_run_id=:run AND id=:evaluation
                    AND status=:status AND display_metrics_json=:metrics
                """).bind("project",lease.projectId()).bind("run",lease.runId())
                .bind("evaluation",PushEvaluatorTestRuntimeSnapshot.evaluationId(item.executionItemId())).bind("status",status).bind("metrics",metrics)
                .map((row,metadata)->row.get("n",Long.class)==1).one())
            .flatMap(present->{
                if (present) return database.sql("""
                    UPDATE push_evaluation_rows SET display_metrics_json=:metrics,semantic_state=:status,row_version=row_version+1,updated_at=:now
                    WHERE project_id=:project AND run_id=:run AND id=:row
                        AND (display_metrics_json IS DISTINCT FROM :metrics OR semantic_state IS DISTINCT FROM :status)
                    """).bind("metrics",metrics).bind("status",status).bind("now",now.atOffset(ZoneOffset.UTC))
                    .bind("project",lease.projectId()).bind("run",lease.runId()).bind("row",item.executionItemId()).fetch().rowsUpdated().then();
                // Preparation can fail before any private artifacts/operational anchors exist.
                return database.sql("SELECT count(*) AS n FROM push_evaluation_runs WHERE project_id=:project AND id=:run")
                    .bind("project",lease.projectId()).bind("run",lease.runId()).map((row,metadata)->row.get("n",Long.class)).one()
                    .flatMap(count->count==0 && result==null && code!=null?Mono.empty():Mono.error(failure("TEST_RESULT_PROJECTION_CONFLICT")));
            });
    }

    private Mono<Void> projectRun(Lease lease,Snapshot snapshot,Instant now) {
        long completed=snapshot.items().stream().filter(item->item.status()==ItemStatus.COMPLETED || item.status()==ItemStatus.FAILED || item.status()==ItemStatus.CANCELLED).count();
        long failed=snapshot.items().stream().filter(item->item.status()==ItemStatus.FAILED).count();
        boolean terminal=snapshot.job().status()==Status.COMPLETED || snapshot.job().status()==Status.PARTIAL
            || snapshot.job().status()==Status.FAILED || snapshot.job().status()==Status.CANCELLED;
        String status=terminal?switch(snapshot.job().status()) { case FAILED->"FAILED"; case CANCELLED->"CANCELLED"; default->"COMPLETED"; }:"EVALUATING";
        Mono<Void> cancelled=Flux.fromIterable(snapshot.items()).filter(item->item.status()==ItemStatus.CANCELLED)
            .concatMap(item->projectCancelledItem(lease,item,now)).then();
        return (terminal?requireSettled(lease,null):Mono.<Void>empty()).then(cancelled).then(database.sql("""
            UPDATE push_evaluation_runs SET processed_rows=:processed,partial_failure_count=:failed,progress=:progress,status=:status,
                completed_at=CASE WHEN :terminal THEN :now ELSE NULL END,updated_at=:now,
                source_expires_at=CASE WHEN :terminal THEN GREATEST(retention_deadline,:now) ELSE NULL END,
                metadata_expires_at=CASE WHEN :terminal THEN :now+interval '365 days' ELSE NULL END
            WHERE project_id=:project AND id=:run AND evaluator_test_run_id=id AND status NOT IN ('COMPLETED','FAILED','CANCELLED')
            """).bind("processed",(int)completed).bind("failed",(int)failed).bind("progress",java.math.BigDecimal.valueOf(completed)
                .divide(java.math.BigDecimal.valueOf(snapshot.job().itemCount()),6,java.math.RoundingMode.HALF_UP))
            .bind("status",status).bind("terminal",terminal).bind("now",now.atOffset(ZoneOffset.UTC)).bind("project",lease.projectId()).bind("run",lease.runId())
            .fetch().rowsUpdated()).then(terminal?database.sql("""
                UPDATE push_semantic_execution_approvals SET status='REVOKED',revoked_at=:now,revocation_reason='DIAGNOSTIC_TERMINAL'
                WHERE project_id=:project AND run_id=:run AND status='ACTIVE'
                """).bind("now",now.atOffset(ZoneOffset.UTC)).bind("project",lease.projectId()).bind("run",lease.runId()).fetch().rowsUpdated().then():Mono.empty());
    }

    private Mono<Void> projectCancelledItem(Lease lease,SelectedItem item,Instant now) {
        String code=item.startedAt()==null?"TEST_CANCELLED_BEFORE_ITEM_START":"TEST_CANCELLED_AFTER_ITEM_START";
        return database.sql("""
            UPDATE push_row_evaluations SET status='CANCELLED',completed_at=:now,version=version+1,
                semantic_state=CASE WHEN semantic_state IN ('COMPLETED','PARTIAL','ABSTAINED') THEN semantic_state
                    WHEN EXISTS(SELECT 1 FROM push_semantic_stage_attempts attempt WHERE attempt.row_evaluation_id=push_row_evaluations.id)
                    THEN 'FAILED' ELSE 'NOT_REQUESTED' END,
                display_metrics_json=display_metrics_json || jsonb_build_object('diagnosticCancellationCode',CAST(:code AS text)),
                attempt_count=GREATEST(attempt_count,:attempts)
            WHERE project_id=:project AND source_run_id=:run AND source_row_id=:row AND status='EVALUATING' AND NOT contributes_to_batch_verdict
            """).bind("now",now.atOffset(ZoneOffset.UTC)).bind("code",code).bind("attempts",item.startedAt()==null?0:1)
            .bind("project",lease.projectId()).bind("run",lease.runId()).bind("row",item.executionItemId()).fetch().rowsUpdated()
            .then(database.sql("""
                UPDATE push_evaluation_rows source SET semantic_state=evaluation.semantic_state,display_metrics_json=evaluation.display_metrics_json,
                    row_version=source.row_version+1,updated_at=:now
                FROM push_row_evaluations evaluation
                WHERE source.project_id=:project AND source.run_id=:run AND source.id=:row
                    AND evaluation.project_id=source.project_id AND evaluation.source_run_id=source.run_id AND evaluation.source_row_id=source.id
                    AND evaluation.id=:evaluation AND evaluation.status='CANCELLED'
                    AND (source.semantic_state IS DISTINCT FROM evaluation.semantic_state OR source.display_metrics_json IS DISTINCT FROM evaluation.display_metrics_json)
                """).bind("now",now.atOffset(ZoneOffset.UTC)).bind("project",lease.projectId()).bind("run",lease.runId())
                .bind("row",item.executionItemId()).bind("evaluation",PushEvaluatorTestRuntimeSnapshot.evaluationId(item.executionItemId())).fetch().rowsUpdated()).then();
    }

    private Mono<Instant> monotonicNow(Job job) {
        return database.sql("SELECT GREATEST(clock_timestamp(),:updated) AS now").bind("updated",job.updatedAt().atOffset(ZoneOffset.UTC))
            .map((row,metadata)->row.get("now",OffsetDateTime.class).toInstant()).one();
    }
    private Mono<Void> requireSettled(Lease lease,java.util.UUID executionItemId) {
        var query=database.sql("""
            SELECT count(*) AS n FROM push_semantic_stage_attempts attempt
            JOIN push_row_evaluations evaluation ON evaluation.id=attempt.row_evaluation_id
            WHERE evaluation.project_id=:project AND evaluation.source_run_id=:run AND attempt.status IN ('QUEUED','RUNNING')
            """+(executionItemId==null?"":" AND evaluation.source_row_id=:item"))
            .bind("project",lease.projectId()).bind("run",lease.runId());
        if (executionItemId!=null) query=query.bind("item",executionItemId);
        return query.map((row,metadata)->row.get("n",Long.class)).one()
            .flatMap(count->count==0?Mono.empty():Mono.error(failure("TEST_ATTEMPTS_NOT_SETTLED")));
    }
    private static void requireResult(Job job,EvaluatorResultEnvelope result,String failureCode) {
        if (failureCode!=null && !failureCode.matches("[A-Z][A-Z0-9_]{0,119}")) throw new IllegalArgumentException("A safe failure code is required");
        if (result==null) { if(failureCode==null) throw new IllegalArgumentException("A diagnostic result is required"); return; }
        var binding=job.material().bindings().getFirst();
        boolean success=result.status()==EvaluatorResultStatus.COMPLETED || result.status()==EvaluatorResultStatus.SKIPPED || result.status()==EvaluatorResultStatus.ABSTAINED;
        if (!result.evaluatorCode().equals(binding.evaluatorCode()) || !result.evaluatorVersionId().equals(binding.evaluatorVersionId())
            || result.evaluatorVersion()!=binding.evaluatorVersion() || !result.definitionDigest().equals(binding.definitionDigest())
            || !result.familyCode().equals(binding.familyCode()) || result.taskType()!=binding.taskType()
            || "DECISION_ELIGIBLE".equals(result.decisionAuthority()) || success!=(failureCode==null)) {
            throw new IllegalArgumentException("Diagnostic result identity or authority changed");
        }
    }
    private static IllegalStateException failure(String code) { return new IllegalStateException(code); }
}
