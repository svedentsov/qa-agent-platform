package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .BatchFacts;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .ReusableSemanticResultSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.CorpusRow;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Completion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .CreateCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ReplayQuery;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Resource;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .RetryCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .RetrySchedule;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.ReactiveTransaction;
import org.springframework.transaction.ReactiveTransactionManager;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.infrastructure
        .PushEvaluationPersistenceStores.CompletionFactWriter;
import static com.svedentsov.qa.pushquality.infrastructure
        .PushEvaluationPersistenceStores.ContextReadStore;
import static com.svedentsov.qa.pushquality.infrastructure
        .PushEvaluationPersistenceStores.ProjectionReadStore;
import static com.svedentsov.qa.pushquality.infrastructure
        .PushRowEvaluationPersistenceStores.CommandLedgerStore;
import static com.svedentsov.qa.pushquality.infrastructure
        .PushRowEvaluationPersistenceStores.LeaseStore;
import static com.svedentsov.qa.pushquality.infrastructure
        .PushRowEvaluationPersistenceStores.ProjectionWriter;
import static com.svedentsov.qa.pushquality.infrastructure
        .PushRowEvaluationPersistenceStores.ReadStore;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushPersistenceUnitOfWorkFacadeTest {

    private static final Instant NOW =
            Instant.parse("2026-08-01T16:00:00Z");
    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );

    @Test
    void rowFacadePreservesResultsAndUsesOneOuterTransactionPerWorkflow() {
        TransactionProbe transactions = new TransactionProbe();
        CommandLedgerStore commands = mock(CommandLedgerStore.class);
        LeaseStore leases = mock(LeaseStore.class);
        PushRowEvaluationPersistenceStores.CompletionFactWriter completion =
                mock(PushRowEvaluationPersistenceStores
                        .CompletionFactWriter.class);
        ProjectionWriter projections = mock(ProjectionWriter.class);
        ReadStore reads = mock(ReadStore.class);
        var facade = new PostgresPushRowEvaluationRepository(
                transactions.manager,
                commands,
                leases,
                completion,
                projections,
                reads
        );

        ReplayQuery replay = mock(ReplayQuery.class);
        CreateCommand create = mock(CreateCommand.class);
        RetryCommand retry = mock(RetryCommand.class);
        com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
                .ClaimedJob rowJob = mock(
                com.svedentsov.qa.pushquality.domain
                        .PushRowEvaluationContracts.ClaimedJob.class
        );
        Completion completionValue = mock(Completion.class);
        RetrySchedule schedule = mock(RetrySchedule.class);
        Resource resource = mock(Resource.class);
        PushWorkerLeaseMetricsPort.QueueSnapshot snapshot =
                mock(PushWorkerLeaseMetricsPort.QueueSnapshot.class);

        when(commands.findReplay(replay)).thenReturn(Mono.just(resource));
        when(reads.queueSnapshot()).thenReturn(Mono.just(snapshot));
        when(leases.renewLease(
                rowJob,
                NOW,
                Duration.ofSeconds(30)
        )).thenReturn(Mono.just(true));

        assertThat(facade.findReplay(replay).block()).isSameAs(resource);
        assertThat(facade.queueSnapshot().block()).isSameAs(snapshot);
        assertThat(facade.renewLease(
                rowJob,
                NOW,
                Duration.ofSeconds(30)
        ).block()).isTrue();
        transactions.assertNoTransaction();

        when(commands.create(create)).thenReturn(Mono.just(resource));
        assertThat(facade.create(create).block()).isSameAs(resource);
        transactions.assertOneCommitted();

        when(commands.retry(retry)).thenReturn(Mono.just(resource));
        assertThat(facade.retry(retry).block()).isSameAs(resource);
        transactions.assertOneCommitted();

        when(leases.claimNext(
                "worker-1",
                NOW,
                Duration.ofSeconds(30)
        )).thenReturn(Mono.just(rowJob));
        assertThat(facade.claimNext(
                "worker-1",
                NOW,
                Duration.ofSeconds(30)
        ).block()).isSameAs(rowJob);
        transactions.assertOneCommitted();

        when(completion.complete(rowJob, completionValue))
                .thenReturn(Mono.just(true));
        assertThat(facade.complete(rowJob, completionValue).block()).isTrue();
        transactions.assertOneCommitted();

        when(projections.scheduleRetry(rowJob, schedule))
                .thenReturn(Mono.just(true));
        assertThat(facade.scheduleRetry(rowJob, schedule).block()).isTrue();
        transactions.assertOneCommitted();

        when(projections.fail(rowJob, "PROVIDER_TIMEOUT", NOW))
                .thenReturn(Mono.just(true));
        assertThat(facade.fail(
                rowJob,
                "PROVIDER_TIMEOUT",
                NOW
        ).block()).isTrue();
        transactions.assertOneCommitted();
    }

    @Test
    void rowFacadeRollsBackFenceLossBeforeReturningFalse() {
        TransactionProbe transactions = new TransactionProbe();
        CommandLedgerStore commands = mock(CommandLedgerStore.class);
        LeaseStore leases = mock(LeaseStore.class);
        PushRowEvaluationPersistenceStores.CompletionFactWriter completion =
                mock(PushRowEvaluationPersistenceStores
                        .CompletionFactWriter.class);
        ProjectionWriter projections = mock(ProjectionWriter.class);
        ReadStore reads = mock(ReadStore.class);
        var facade = new PostgresPushRowEvaluationRepository(
                transactions.manager,
                commands,
                leases,
                completion,
                projections,
                reads
        );
        com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
                .ClaimedJob job = mock(
                com.svedentsov.qa.pushquality.domain
                        .PushRowEvaluationContracts.ClaimedJob.class
        );
        Completion value = mock(Completion.class);
        when(completion.complete(job, value)).thenReturn(Mono.error(
                new PostgresPushRowEvaluationPersistence
                        .FenceLostException()
        ));

        assertThat(facade.complete(job, value).block()).isFalse();
        transactions.assertOneRolledBack();
    }

    @Test
    void evaluationFacadeKeepsReadsAndStagingOutsideOuterTransaction() {
        TransactionProbe transactions = new TransactionProbe();
        ContextReadStore contexts = mock(ContextReadStore.class);
        CompletionFactWriter completion = mock(CompletionFactWriter.class);
        ProjectionReadStore projections = mock(ProjectionReadStore.class);
        var facade = new PostgresPushEvaluationRepository(
                transactions.manager,
                contexts,
                completion,
                projections
        );
        EvaluationContext context = mock(EvaluationContext.class);
        EvaluationContext completedContext = mock(EvaluationContext.class);
        EvaluationContext aggregationContext = mock(EvaluationContext.class);
        ClaimedJob job = mock(ClaimedJob.class);
        PersistedRowEvaluation evaluation =
                mock(PersistedRowEvaluation.class);
        CorpusRow corpusRow = mock(CorpusRow.class);
        BatchFacts batchFacts = mock(BatchFacts.class);

        when(contexts.loadEvaluationContext(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(context));
        when(contexts.verifyPersistedCorrection(context))
                .thenReturn(Mono.just(true));
        when(contexts.loadCompletedEvaluationContext(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(completedContext));
        when(contexts.loadAggregationContext(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(aggregationContext));
        when(contexts.loadCorpusRows(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(List.of(corpusRow)));
        Map<Integer, ReusableSemanticResultSnapshot> reusableResults =
                Map.of(1, mock(ReusableSemanticResultSnapshot.class));
        when(contexts.loadReusableSemanticResults(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(reusableResults));
        when(completion.persistEvaluations(
                job,
                context,
                List.of(evaluation)
        )).thenReturn(Mono.empty());
        when(projections.countCompletedEvaluations(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(11L));
        when(projections.loadFindingCounts(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(Map.of("PII", 2L)));
        when(projections.loadBatchFacts(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(batchFacts));

        assertThat(facade.loadEvaluationContext(
                PROJECT_ID,
                RUN_ID
        ).block()).isSameAs(context);
        assertThat(facade.verifyPersistedCorrection(context).block()).isTrue();
        assertThat(facade.loadCompletedEvaluationContext(
                PROJECT_ID,
                RUN_ID
        ).block()).isSameAs(completedContext);
        assertThat(facade.loadAggregationContext(
                PROJECT_ID,
                RUN_ID
        ).block()).isSameAs(aggregationContext);
        assertThat(facade.loadCorpusRows(
                PROJECT_ID,
                RUN_ID
        ).block()).containsExactly(corpusRow);
        assertThat(facade.loadReusableSemanticResults(
                PROJECT_ID,
                RUN_ID
        ).block()).isSameAs(reusableResults);
        facade.persistEvaluations(
                job,
                context,
                List.of(evaluation)
        ).block();
        assertThat(facade.countCompletedEvaluations(
                PROJECT_ID,
                RUN_ID
        ).block()).isEqualTo(11L);
        assertThat(facade.loadFindingCounts(
                PROJECT_ID,
                RUN_ID
        ).block()).containsEntry("PII", 2L);
        assertThat(facade.loadBatchFacts(
                PROJECT_ID,
                RUN_ID
        ).block()).isSameAs(batchFacts);
        transactions.assertNoTransaction();
    }

    @Test
    void evaluationFacadeUsesOneTransactionForEachSemanticFactWorkflow() {
        TransactionProbe transactions = new TransactionProbe();
        ContextReadStore contexts = mock(ContextReadStore.class);
        CompletionFactWriter completion = mock(CompletionFactWriter.class);
        ProjectionReadStore projections = mock(ProjectionReadStore.class);
        var facade = new PostgresPushEvaluationRepository(
                transactions.manager,
                contexts,
                completion,
                projections
        );
        EvaluationContext context = mock(EvaluationContext.class);
        ClaimedJob job = mock(ClaimedJob.class);
        PersistedRowEvaluation evaluation =
                mock(PersistedRowEvaluation.class);
        SemanticCompletion semantic = mock(SemanticCompletion.class);

        when(completion.persistEvaluationDraft(
                job,
                context,
                evaluation
        )).thenReturn(Mono.empty());
        facade.persistEvaluationDraft(job, context, evaluation).block();
        transactions.assertOneCommitted();

        when(completion.completeSemanticEvaluation(
                job,
                context,
                evaluation,
                semantic
        )).thenReturn(Mono.empty());
        facade.completeSemanticEvaluation(
                job,
                context,
                evaluation,
                semantic
        ).block();
        transactions.assertOneCommitted();
    }

    private static final class TransactionProbe {

        private final ReactiveTransactionManager manager =
                mock(ReactiveTransactionManager.class);
        private final ReactiveTransaction transaction =
                mock(ReactiveTransaction.class);

        private TransactionProbe() {
            when(manager.getReactiveTransaction(any()))
                    .thenReturn(Mono.just(transaction));
            when(manager.commit(transaction)).thenReturn(Mono.empty());
            when(manager.rollback(transaction)).thenReturn(Mono.empty());
        }

        private void assertNoTransaction() {
            verify(manager, never()).getReactiveTransaction(any());
            verify(manager, never()).commit(any());
            verify(manager, never()).rollback(any());
        }

        private void assertOneCommitted() {
            verify(manager, times(1)).getReactiveTransaction(any());
            verify(manager, times(1)).commit(transaction);
            verify(manager, never()).rollback(any());
            clearInvocations(manager);
        }

        private void assertOneRolledBack() {
            verify(manager, times(1)).getReactiveTransaction(any());
            verify(manager, never()).commit(any());
            verify(manager, times(1)).rollback(transaction);
            clearInvocations(manager);
        }
    }
}
