package com.example.ragollama.tms.domain.testplan.repository;

import com.example.ragollama.tms.domain.testplan.entity.TestPlanItem;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestPlanItemRepository extends R2dbcRepository<TestPlanItem, UUID> {

    Flux<TestPlanItem> findAllByPlanIdOrderBySortOrderAsc(UUID planId);

    Flux<TestPlanItem> findAllByPlanIdAndIsEnabledTrueOrderBySortOrderAsc(UUID planId);

    Mono<TestPlanItem> findByPlanIdAndTestCaseId(UUID planId, UUID testCaseId);

    Mono<Long> countByPlanId(UUID planId);

    Mono<Long> countByPlanIdAndIsEnabled(UUID planId, Boolean isEnabled);

    Mono<Boolean> existsByPlanIdAndTestCaseId(UUID planId, UUID testCaseId);

    @Query("SELECT * FROM test_plan_items WHERE plan_id = :planId ORDER BY sort_order LIMIT :limit OFFSET :offset")
    Flux<TestPlanItem> findByPlanIdWithPagination(
            @Param("planId") UUID planId,
            @Param("limit") int limit,
            @Param("offset") int offset);

    @Query("""
            SELECT tpi.* FROM test_plan_items tpi
            JOIN test_cases tc ON tpi.test_case_id = tc.id
            WHERE tpi.plan_id = :planId
            AND tc.status = 'ACTIVE'
            ORDER BY tpi.sort_order
            """)
    Flux<TestPlanItem> findActiveTestCasesByPlanId(UUID planId);

    @Query("DELETE FROM test_plan_items WHERE plan_id = :planId")
    Mono<Void> deleteAllByPlanId(UUID planId);
}
