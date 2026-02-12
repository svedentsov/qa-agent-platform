package com.example.ragollama.testcases.domain.repository;

import com.example.ragollama.testcases.domain.entity.TestCaseReview;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface TestCaseReviewRepository extends R2dbcRepository<TestCaseReview, UUID> {
    Flux<TestCaseReview> findAllByTestCaseIdOrderByCreatedAtDesc(UUID testCaseId);

    Flux<TestCaseReview> findAllByDraftIdOrderByCreatedAtDesc(UUID draftId);

    Flux<TestCaseReview> findAllByReviewerOrderByCreatedAtDesc(String reviewer);

    Flux<TestCaseReview> findAllByDecisionOrderByCreatedAtDesc(TestCaseReview.ReviewDecision decision);
}
