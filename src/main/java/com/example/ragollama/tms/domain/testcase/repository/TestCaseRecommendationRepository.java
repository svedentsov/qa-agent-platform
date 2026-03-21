package com.example.ragollama.tms.domain.testcase.repository;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseRecommendation;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface TestCaseRecommendationRepository extends R2dbcRepository<TestCaseRecommendation, UUID> {

    Flux<TestCaseRecommendation> findAllBySourceTestCaseId(UUID sourceTestCaseId);

    Flux<TestCaseRecommendation> findAllByRecommendedTestCaseId(UUID recommendedTestCaseId);

    Flux<TestCaseRecommendation> findAllByProjectId(UUID projectId);

    Flux<TestCaseRecommendation> findAllByRecommendationType(String recommendationType);

    Flux<TestCaseRecommendation> findAllBySourceTestCaseIdAndIsRelevantIsNull(UUID sourceTestCaseId);

    Mono<TestCaseRecommendation> findBySourceTestCaseIdAndRecommendedTestCaseIdAndRecommendationType(
            UUID sourceTestCaseId, UUID recommendedTestCaseId, String recommendationType);

    Mono<Boolean> existsBySourceTestCaseIdAndRecommendedTestCaseId(UUID sourceTestCaseId, UUID recommendedTestCaseId);
}
