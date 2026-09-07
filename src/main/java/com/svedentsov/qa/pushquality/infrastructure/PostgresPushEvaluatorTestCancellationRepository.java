package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestWorkPort.Lease;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt.AttemptStatus.*;
import static com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt.FailureReason.CANCELLED;

/** Job/work/attempt lock order. Reads only durable metadata, not private input or provider output. */
@Repository
public class PostgresPushEvaluatorTestCancellationRepository implements PushEvaluatorTestCancellationPort {
    private final DatabaseClient database;
    private final PushEvaluatorTestRunPort jobs;
    private final PushEvaluatorTestWorkPort work;
    private final PushEvaluatorTestCompletionPort completion;
    private final PushSemanticStageAttemptPort attempts;
    private final PushEvaluatorUsageAttributionPort attributions;
    private final SemanticBudgetLedgerPort budgets;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorTestCancellationRepository(DatabaseClient database,PushEvaluatorTestRunPort jobs,
        PushEvaluatorTestWorkPort work,PushEvaluatorTestCompletionPort completion,PushSemanticStageAttemptPort attempts,
        PushEvaluatorUsageAttributionPort attributions,SemanticBudgetLedgerPort budgets,ReactiveTransactionManager transactions) {
        this.database=Objects.requireNonNull(database); this.jobs=Objects.requireNonNull(jobs); this.work=Objects.requireNonNull(work);
        this.completion=Objects.requireNonNull(completion); this.attempts=Objects.requireNonNull(attempts);
        this.attributions=Objects.requireNonNull(attributions); this.budgets=Objects.requireNonNull(budgets);
        this.transactions=TransactionalOperator.create(Objects.requireNonNull(transactions));
    }

    @Override public Mono<Snapshot> reconcile(Lease lease) {
        return Mono.defer(()->work.requireOwned(lease).flatMap(snapshot->{
            if (snapshot.job().status()!=Status.CANCEL_REQUESTED && snapshot.job().status()!=Status.CANCELLED) {
                return Mono.error(failure("TEST_CANCELLATION_NOT_REQUESTED"));
            }
            return database.sql("SELECT GREATEST(clock_timestamp(),:updated) AS now")
                .bind("updated",snapshot.job().updatedAt().atOffset(ZoneOffset.UTC))
                .map((row,metadata)->row.get("now",OffsetDateTime.class).toInstant()).one()
                .flatMap(now->lockedAttempts(lease).collectList().flatMap(ids->{
                    if (ids.size()>60) return Mono.error(failure("TEST_ATTEMPT_BOUND_EXCEEDED"));
                    return Flux.fromIterable(ids).concatMap(id->attempts.find(id)
                        .switchIfEmpty(Mono.error(failure("TEST_ATTEMPT_UNAVAILABLE")))
                        .flatMap(attempt->settle(snapshot.job(),attempt,now))).thenMany(Flux.fromIterable(snapshot.items()))
                        .filter(item->item.status()==ItemStatus.RUNNING)
                        .concatMap(item->jobs.finish(lease.projectId(),lease.runId(),item.itemId(),item.stateRevision(),ItemStatus.CANCELLED,null,now))
                        .then(completion.reconcile(lease));
                }));
        }).flatMap(snapshot->work.requireOwned(lease).thenReturn(snapshot))).as(transactions::transactional);
    }

    private Flux<UUID> lockedAttempts(Lease lease) {
        return database.sql("""
            SELECT attempt.id FROM push_semantic_stage_attempts attempt
            JOIN push_row_evaluations evaluation ON evaluation.id=attempt.row_evaluation_id
            JOIN push_evaluator_test_run_items selected ON selected.project_id=evaluation.project_id
                AND selected.run_id=evaluation.source_run_id AND selected.execution_item_id=evaluation.source_row_id
            WHERE attempt.project_id=:project AND attempt.run_id=:run
                AND evaluation.project_id=:project AND evaluation.source_run_id=:run
            ORDER BY selected.execution_ordinal,attempt.attempt_number,attempt.id LIMIT 61 FOR NO KEY UPDATE OF attempt
            """).bind("project",lease.projectId()).bind("run",lease.runId())
            .map((row,metadata)->row.get("id",UUID.class)).all();
    }

    private Mono<Void> settle(Job job,PushSemanticStageAttempt attempt,Instant now) {
        var binding=job.material().bindings().getFirst();
        if (!binding.evaluatorVersionId().equals(attempt.evaluatorVersionId()) || attempt.taskType()!=binding.taskType()) {
            return Mono.error(failure("TEST_ATTEMPT_IDENTITY_CHANGED"));
        }
        Instant settledAt=now.isBefore(attempt.startedAt())?attempt.startedAt():now;
        return (attempt.status()==QUEUED?attempts.markRunning(attempt.start(settledAt)):Mono.just(attempt))
            .flatMap(active->attributions.recordCancelledDiagnosticCall(new PushEvaluatorUsageAttributionPort.Command(
                job.projectId(),job.id(),active.semanticBatchId(),active.attemptId(),binding.evaluatorCode(),
                "evaluator-version:"+binding.evaluatorVersionId()+":"+binding.evaluatorVersion()))
                .switchIfEmpty(Mono.error(failure("TEST_CANCEL_ACCOUNTING_UNAVAILABLE")))
                .flatMap(usage->confirmedUsage(active,usage)).then(ledgerUsage(job,active))
                .flatMap(usage->{
                    if (active.status().terminal()) return Mono.empty(); // Never rewrite a terminal result or its snapshot counters.
                    return database.sql("""
                        SELECT output_fingerprint,created_at FROM push_semantic_stage_results
                        WHERE project_id=:project AND run_id=:run AND semantic_batch_id=:batch AND stage_attempt_id=:attempt
                            AND semantic_execution_id=:execution AND semantic_task_type=:task AND config_fingerprint=:config
                            AND output_schema_version=:schema AND result_count=1
                        """).bind("project",job.projectId()).bind("run",job.id()).bind("batch",active.semanticBatchId())
                        .bind("attempt",active.attemptId()).bind("execution",active.semanticExecutionId()).bind("task",active.taskType().name())
                        .bind("config",job.dependencyFingerprint()).bind("schema",active.outputSchemaVersion())
                        .map((row,metadata)->active.complete(COMPLETED,row.get("output_fingerprint",String.class),null,
                            usage.input(),usage.output(),latest(settledAt,row.get("created_at",OffsetDateTime.class).toInstant())))
                        .one().defaultIfEmpty(active.complete(FAILED,null,CANCELLED,usage.input(),usage.output(),settledAt))
                        .flatMap(attempts::finish).then();
                }));
    }

    private Mono<Void> confirmedUsage(PushSemanticStageAttempt attempt,PushEvaluatorUsageAttributionPort.WriteResult usage) {
        if (!usage.tokenUsageConfirmed()) return Mono.empty(); // NULL/unknown is not confirmed zero; reservation is never refunded.
        return budgets.recordUsage(new SemanticBudgetLedgerPort.UsageTelemetry(attempt.attemptId(),usage.inputTokens(),usage.outputTokens()))
            .filter(stored->stored.attemptId().equals(attempt.attemptId()) && stored.inputTokens()==usage.inputTokens()
                && stored.outputTokens()==usage.outputTokens())
            .switchIfEmpty(Mono.error(failure("TEST_CANCEL_ACCOUNTING_UNAVAILABLE"))).then();
    }

    /** Preserve early confirmed agent telemetry even if it crashed before recording its exchange. */
    private Mono<Usage> ledgerUsage(Job job,PushSemanticStageAttempt attempt) {
        return database.sql("""
            SELECT actual_input_tokens,actual_output_tokens FROM push_semantic_budget_reservations
            WHERE project_id=:project AND run_id=:run AND attempt_id=:attempt AND telemetry_recorded_at IS NOT NULL
            """).bind("project",job.projectId()).bind("run",job.id()).bind("attempt",attempt.attemptId())
            .map((row,metadata)->new Usage(row.get("actual_input_tokens",Integer.class),row.get("actual_output_tokens",Integer.class)))
            .one().defaultIfEmpty(new Usage(0,0)); // Snapshot counters only; never writes a synthetic telemetry receipt.
    }

    private static Instant latest(Instant left,Instant right) { return left.isBefore(right)?right:left; }
    private static IllegalStateException failure(String code) { return new IllegalStateException(code); }
    private record Usage(int input,int output) { }
}
