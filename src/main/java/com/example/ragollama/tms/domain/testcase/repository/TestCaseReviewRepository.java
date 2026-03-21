package com.example.ragollama.tms.domain.testcase.repository;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseReview;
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
