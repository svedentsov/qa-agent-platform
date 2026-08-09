package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .EvaluationBatchStagingStore;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .FencedBatchCommitter;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushEvaluationRepositoryPort;
import com.svedentsov.qa.pushquality.application.PushImprovementPlanAssembler;
import com.svedentsov.qa.pushquality.application
        .PushRemediationDefinitionRegistry;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .BatchFacts;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.CorpusRow;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.infrastructure
        .PushEvaluationPersistenceStores.CompletionFactWriter;
import static com.svedentsov.qa.pushquality.infrastructure
        .PushEvaluationPersistenceStores.ContextReadStore;
import static com.svedentsov.qa.pushquality.infrastructure
        .PushEvaluationPersistenceStores.ProjectionReadStore;

/**
 * Canonical facade and single transaction boundary for evaluation facts.
 */
@Repository
public class PostgresPushEvaluationRepository
        implements PushEvaluationRepositoryPort {

    private final TransactionalOperator transactions;
    private final ContextReadStore contexts;
    private final CompletionFactWriter completionFacts;
    private final ProjectionReadStore projections;

    public PostgresPushEvaluationRepository(
            DatabaseClient database,
            ReactiveTransactionManager transactionManager,
            ObjectMapper objectMapper
    ) {
        this(
                database,
                transactionManager,
                objectMapper,
                new PushImprovementPlanAssembler(
                        new PushRemediationDefinitionRegistry()
                )
        );
    }

    @Autowired
    public PostgresPushEvaluationRepository(
            DatabaseClient database,
            ReactiveTransactionManager transactionManager,
            ObjectMapper objectMapper,
            PushImprovementPlanAssembler improvementPlans
    ) {
        this(
                database,
                transactionManager,
                objectMapper,
                improvementPlans,
                new PostgresPushEvaluationBatchStagingStore(database),
                new PostgresPushFencedEvaluationBatchCommitter(database)
        );
    }

    PostgresPushEvaluationRepository(
            DatabaseClient database,
            ReactiveTransactionManager transactionManager,
            ObjectMapper objectMapper,
            PushImprovementPlanAssembler improvementPlans,
            EvaluationBatchStagingStore batchStaging,
            FencedBatchCommitter batchCommitter
    ) {
        this(
                transactionManager,
                new PostgresPushEvaluationPersistence(
                        database,
                        objectMapper,
                        improvementPlans,
                        batchStaging,
                        batchCommitter
                )
        );
    }

    private PostgresPushEvaluationRepository(
            ReactiveTransactionManager transactionManager,
            PostgresPushEvaluationPersistence persistence
    ) {
        this(
                transactionManager,
                persistence,
                persistence,
                persistence
        );
    }

    PostgresPushEvaluationRepository(
            ReactiveTransactionManager transactionManager,
            ContextReadStore contexts,
            CompletionFactWriter completionFacts,
            ProjectionReadStore projections
    ) {
        this.transactions = TransactionalOperator.create(
                Objects.requireNonNull(
                        transactionManager,
                        "transactionManager"
                )
        );
        this.contexts = Objects.requireNonNull(contexts, "contexts");
        this.completionFacts = Objects.requireNonNull(
                completionFacts,
                "completionFacts"
        );
        this.projections = Objects.requireNonNull(
                projections,
                "projections"
        );
    }

    @Override
    public Mono<EvaluationContext> loadEvaluationContext(
            UUID projectId,
            UUID runId
    ) {
        return contexts.loadEvaluationContext(projectId, runId);
    }

    @Override
    public Mono<Boolean> verifyPersistedCorrection(
            EvaluationContext context
    ) {
        return contexts.verifyPersistedCorrection(context);
    }

    @Override
    public Mono<EvaluationContext> loadCompletedEvaluationContext(
            UUID projectId,
            UUID runId
    ) {
        return contexts.loadCompletedEvaluationContext(projectId, runId);
    }

    @Override
    public Mono<EvaluationContext> loadAggregationContext(
            UUID projectId,
            UUID runId
    ) {
        return contexts.loadAggregationContext(projectId, runId);
    }

    @Override
    public Mono<List<CorpusRow>> loadCorpusRows(
            UUID projectId,
            UUID runId
    ) {
        return contexts.loadCorpusRows(projectId, runId);
    }

    @Override
    public Mono<Void> persistEvaluations(
            ClaimedJob job,
            EvaluationContext context,
            List<PersistedRowEvaluation> evaluations
    ) {
        return completionFacts.persistEvaluations(
                job,
                context,
                evaluations
        );
    }

    @Override
    public Mono<Void> persistEvaluationDraft(
            ClaimedJob job,
            EvaluationContext context,
            PersistedRowEvaluation evaluation
    ) {
        return transactions.transactional(
                completionFacts.persistEvaluationDraft(
                        job,
                        context,
                        evaluation
                )
        );
    }

    @Override
    public Mono<Void> completeSemanticEvaluation(
            ClaimedJob job,
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            SemanticCompletion semantic
    ) {
        return transactions.transactional(
                completionFacts.completeSemanticEvaluation(
                        job,
                        context,
                        evaluation,
                        semantic
                )
        );
    }

    @Override
    public Mono<Long> countCompletedEvaluations(
            UUID projectId,
            UUID runId
    ) {
        return projections.countCompletedEvaluations(projectId, runId);
    }

    @Override
    public Mono<Long> countPartialEvaluations(
            UUID projectId,
            UUID runId
    ) {
        return projections.countPartialEvaluations(projectId, runId);
    }

    @Override
    public Mono<Map<String, Long>> loadFindingCounts(
            UUID projectId,
            UUID runId
    ) {
        return projections.loadFindingCounts(projectId, runId);
    }

    @Override
    public Mono<BatchFacts> loadBatchFacts(
            UUID projectId,
            UUID runId
    ) {
        return projections.loadBatchFacts(projectId, runId);
    }
}
