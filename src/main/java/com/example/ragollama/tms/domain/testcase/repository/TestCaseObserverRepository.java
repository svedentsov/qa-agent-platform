package com.example.ragollama.tms.domain.testcase.repository;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseObserver;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface TestCaseObserverRepository extends R2dbcRepository<TestCaseObserver, UUID> {

    Flux<TestCaseObserver> findAllByTestCaseId(UUID testCaseId);

    Flux<TestCaseObserver> findAllByProjectId(UUID projectId);

    Flux<TestCaseObserver> findAllByObserverIdentifier(String observerIdentifier);

    Flux<TestCaseObserver> findAllByTestCaseIdAndIsActiveTrue(UUID testCaseId);

    Mono<TestCaseObserver> findByTestCaseIdAndObserverTypeAndObserverIdentifier(
            UUID testCaseId, String observerType, String observerIdentifier);

    Mono<Boolean> existsByTestCaseIdAndObserverTypeAndObserverIdentifier(
            UUID testCaseId, String observerType, String observerIdentifier);

    Mono<Void> deleteByTestCaseIdAndObserverTypeAndObserverIdentifier(
            UUID testCaseId, String observerType, String observerIdentifier);
}
