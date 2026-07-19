package com.svedentsov.qa.audit.export;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.util.Objects;

/**
 * Keeps an export job transition and its canonical self-audit event on the
 * same reactive database transaction. Filesystem work must stay outside this
 * boundary.
 */
@Component
public final class AuditExportUnitOfWork {

    private final TransactionalOperator transactions;

    @Autowired
    public AuditExportUnitOfWork(ReactiveTransactionManager transactionManager) {
        this(TransactionalOperator.create(Objects.requireNonNull(transactionManager, "transactionManager")));
    }

    AuditExportUnitOfWork(TransactionalOperator transactions) {
        this.transactions = transactions;
    }

    static AuditExportUnitOfWork passthroughForTesting() {
        return new AuditExportUnitOfWork((TransactionalOperator) null);
    }

    public <T> Mono<T> execute(Mono<T> work) {
        Objects.requireNonNull(work, "work");
        return transactions == null ? work : transactions.transactional(work);
    }
}
