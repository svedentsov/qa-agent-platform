package com.example.ragollama.tms.domain.integration.repository;

import com.example.ragollama.tms.domain.integration.entity.TestCaseBulkOperation;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для работы с массовыми операциями.
 */
@Repository
public interface TestCaseBulkOperationRepository extends R2dbcRepository<TestCaseBulkOperation, UUID> {

    /**
     * Найти операции пользователя.
     */
    Flux<TestCaseBulkOperation> findByUserIdOrderByCreatedAtDesc(String userId);

    /**
     * Найти операции в проекте.
     */
    Flux<TestCaseBulkOperation> findByProjectIdOrderByCreatedAtDesc(UUID projectId);

    /**
     * Найти активные операции в проекте.
     */
    Flux<TestCaseBulkOperation> findByProjectIdAndStatusIn(
            UUID projectId,
            TestCaseBulkOperation.Status... statuses
    );

    /**
     * Найти операцию по ID и пользователю.
     */
    Mono<TestCaseBulkOperation> findByIdAndUserId(UUID id, String userId);
}