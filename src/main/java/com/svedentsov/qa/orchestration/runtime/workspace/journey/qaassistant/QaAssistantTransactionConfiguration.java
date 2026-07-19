package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.util.Objects;

@Configuration(proxyBeanMethods = false)
public class QaAssistantTransactionConfiguration {

    static final String TRANSACTIONAL_OPERATOR = "transactionalOperator";

    @Bean
    QaAssistantTransactionBoundary qaAssistantStartRunTransactionBoundary(
        @Qualifier(TRANSACTIONAL_OPERATOR)
        TransactionalOperator transactionalOperator
    ) {
        TransactionalOperator transactions = Objects.requireNonNull(
            transactionalOperator, "transactionalOperator");
        return new QaAssistantTransactionBoundary() {
            @Override
            public <T> Mono<T> execute(Mono<T> operation) {
                return transactions.transactional(operation);
            }
        };
    }
}
