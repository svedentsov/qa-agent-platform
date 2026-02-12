package com.example.ragollama.testcases.domain.repository;

import com.example.ragollama.testcases.domain.entity.TestCase;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestCaseRepository extends R2dbcRepository<TestCase, UUID> {

    Flux<TestCase> findAllByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Flux<TestCase> findAllBySourceIdOrderByCreatedAtDesc(UUID sourceId);

    Flux<TestCase> findAllByChecklistDraftIdOrderByCreatedAtAsc(UUID draftId);

    Flux<TestCase> findAllByStatusOrderByCreatedAtDesc(TestCase.TestCaseStatus status);

    Flux<TestCase> findAllByProjectIdAndStatusOrderByCreatedAtDesc(UUID projectId, TestCase.TestCaseStatus status);

    Flux<TestCase> findAllByProjectIdAndTypeOrderByCreatedAtDesc(UUID projectId, TestCase.TestType type);

    Flux<TestCase> findAllByProjectIdAndPriorityOrderByCreatedAtDesc(UUID projectId, TestCase.Priority priority);

    Mono<Long> countByProjectIdAndStatus(UUID projectId, TestCase.TestCaseStatus status);

    Mono<Long> countByProjectId(UUID projectId);

    Mono<TestCase> findByTitleAndProjectId(String title, UUID projectId);
}
