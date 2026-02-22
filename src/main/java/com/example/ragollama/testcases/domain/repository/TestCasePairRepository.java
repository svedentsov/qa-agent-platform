package com.example.ragollama.testcases.domain.repository;

import com.example.ragollama.testcases.domain.entity.TestCasePair;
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
}
