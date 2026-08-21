package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

import static com.svedentsov.qa.pushquality.infrastructure.PushRowEvaluationPersistenceStores.*;

/**
 * Canonical facade and the single outer transaction boundary for row
 * commands and fenced worker transitions.
 */
@Repository
public class PostgresPushRowEvaluationRepository
    implements PushRowEvaluationCommandPort, PushRowEvaluationWorkPort {

    private final TransactionalOperator transactions;
    private final CommandLedgerStore commands;
    private final LeaseStore leases;
    private final CompletionFactWriter completionFacts;
    private final ProjectionWriter projections;
    private final ReadStore reads;

    @Autowired
    public PostgresPushRowEvaluationRepository(
        DatabaseClient database,
        ReactiveTransactionManager transactionManager,
        ObjectMapper objectMapper,
        PushQualityAuditPort audit,
        PushQualityAuditReceiptBoundary auditReceipts
    ) {
        this(
            transactionManager,
            persistence(
                database,
                objectMapper,
                audit,
                auditReceipts
            )
        );
    }

    private PostgresPushRowEvaluationRepository(
        ReactiveTransactionManager transactionManager,
        PostgresPushRowEvaluationPersistence persistence
    ) {
        this(
            transactionManager,
            persistence,
            persistence,
            persistence,
            persistence,
            persistence
        );
    }

    PostgresPushRowEvaluationRepository(
        ReactiveTransactionManager transactionManager,
        CommandLedgerStore commands,
        LeaseStore leases,
        CompletionFactWriter completionFacts,
        ProjectionWriter projections,
        ReadStore reads
    ) {
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(
                transactionManager,
                "transactionManager"
            )
        );
        this.commands = Objects.requireNonNull(commands, "commands");
        this.leases = Objects.requireNonNull(leases, "leases");
        this.completionFacts = Objects.requireNonNull(
            completionFacts,
            "completionFacts"
        );
        this.projections = Objects.requireNonNull(
            projections,
            "projections"
        );
        this.reads = Objects.requireNonNull(reads, "reads");
    }

    @Override
    public Mono<Resource> findReplay(ReplayQuery query) {
        return commands.findReplay(query);
    }

    @Override
    public Mono<Resource> create(CreateCommand command) {
        return transactions.transactional(commands.create(command));
    }

    @Override
    public Mono<Resource> retry(RetryCommand command) {
        return transactions.transactional(commands.retry(command));
    }

    @Override
    public Mono<Resource> cancel(CancelCommand command) {
        return transactions.transactional(commands.cancel(command));
    }

    @Override
    public Mono<ClaimedJob> claimNext(
        String leaseOwner,
        Instant claimedAt,
        Duration leaseDuration
    ) {
        return transactions.transactional(leases.claimNext(
            leaseOwner,
            claimedAt,
            leaseDuration
        ));
    }

    @Override
    public Mono<Boolean> renewLease(
        ClaimedJob job,
        Instant renewedAt,
        Duration leaseDuration
    ) {
        return leases.renewLease(job, renewedAt, leaseDuration);
    }

    @Override
    public Mono<Boolean> complete(
        ClaimedJob job,
        Completion completion
    ) {
        return transactions.transactional(
                completionFacts.complete(job, completion)
            )
            .onErrorResume(
                PostgresPushRowEvaluationPersistence
                    .FenceLostException.class,
                ignored -> Mono.just(false)
            );
    }

    @Override
    public Mono<Boolean> scheduleRetry(
        ClaimedJob job,
        RetrySchedule schedule
    ) {
        return transactions.transactional(
                projections.scheduleRetry(job, schedule)
            )
            .onErrorResume(
                PostgresPushRowEvaluationPersistence
                    .FenceLostException.class,
                ignored -> Mono.just(false)
            );
    }

    @Override
    public Mono<Boolean> fail(
        ClaimedJob job,
        String failureCode,
        Instant failedAt
    ) {
        return transactions.transactional(projections.fail(
                job,
                failureCode,
                failedAt
            ))
            .onErrorResume(
                PostgresPushRowEvaluationPersistence
                    .FenceLostException.class,
                ignored -> Mono.just(false)
            );
    }

    @Override
    public Mono<PushWorkerLeaseMetricsPort.QueueSnapshot> queueSnapshot() {
        return reads.queueSnapshot();
    }

    private static PostgresPushRowEvaluationPersistence persistence(
        DatabaseClient database,
        ObjectMapper objectMapper,
        PushQualityAuditPort audit,
        PushQualityAuditReceiptBoundary auditReceipts
    ) {
        return new PostgresPushRowEvaluationPersistence(
            database,
            objectMapper,
            new PostgresPushRowEvaluationAuditOutboxWriter(
                audit,
                auditReceipts
            )
        );
    }
}
