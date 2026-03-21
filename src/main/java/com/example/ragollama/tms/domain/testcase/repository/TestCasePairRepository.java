package com.example.ragollama.tms.domain.testcase.repository;

import com.example.ragollama.tms.domain.testcase.entity.TestCasePair;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface TestCasePairRepository extends R2dbcRepository<TestCasePair, UUID> {

    Flux<TestCasePair> findAllByPrimaryTestCaseId(UUID primaryTestCaseId);

    Flux<TestCasePair> findAllByPairedTestCaseId(UUID pairedTestCaseId);

    Flux<TestCasePair> findAllByProjectId(UUID projectId);

    Flux<TestCasePair> findAllByPairType(String pairType);

    Flux<TestCasePair> findAllByPrimaryTestCaseIdAndIsActiveTrue(UUID primaryTestCaseId);

    Mono<TestCasePair> findByPrimaryTestCaseIdAndPairedTestCaseId(UUID primaryTestCaseId, UUID pairedTestCaseId);

    Mono<Boolean> existsByPrimaryTestCaseIdAndPairedTestCaseId(UUID primaryTestCaseId, UUID pairedTestCaseId);

    /**
     * Найти пару в любом направлении (A->B или B->A).
     */
    @Query("SELECT * FROM test_case_pairs WHERE (primary_test_case_id = :id1 AND paired_test_case_id = :id2) OR (primary_test_case_id = :id2 AND paired_test_case_id = :id1) LIMIT 1")
    Mono<TestCasePair> findPairInAnyDirection(UUID id1, UUID id2);

    /**
     * Проверить существование пары в любом направлении.
     */
    @Query("SELECT EXISTS(SELECT 1 FROM test_case_pairs WHERE (primary_test_case_id = :id1 AND paired_test_case_id = :id2) OR (primary_test_case_id = :id2 AND paired_test_case_id = :id1))")
    Mono<Boolean> existsPairInAnyDirection(UUID id1, UUID id2);

    /**
     * Найти все пары по сессии сканирования.
     */
    Flux<TestCasePair> findAllByScanSessionId(UUID scanSessionId);

    /**
     * Найти все пары по категории.
     */
    Flux<TestCasePair> findAllByCategory(String category);

    /**
     * Найти все пары по проекту и категории.
     */
    Flux<TestCasePair> findAllByProjectIdAndCategory(UUID projectId, String category);
}
