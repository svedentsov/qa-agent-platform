package com.example.ragollama.tms.domain.testplan.repository;

import com.example.ragollama.tms.domain.testplan.entity.TestPlan;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestPlanRepository extends R2dbcRepository<TestPlan, UUID> {

    Flux<TestPlan> findAllByProjectIdOrderByPriorityAscNameAsc(UUID projectId);

    Flux<TestPlan> findAllByProjectIdAndStatusOrderByPriorityAscNameAsc(
            UUID projectId, TestPlan.PlanStatus status);

    Flux<TestPlan> findAllByParentPlanIdOrderByPriorityAscNameAsc(UUID parentPlanId);

    Mono<Long> countByProjectId(UUID projectId);

    Mono<Long> countByProjectIdAndStatus(UUID projectId, TestPlan.PlanStatus status);

    Mono<Boolean> existsByNameAndProjectId(String name, UUID projectId);

    @Query("SELECT * FROM test_plans WHERE project_id = :projectId AND type = :type ORDER BY priority, name")
    Flux<TestPlan> findByProjectIdAndType(@Param("projectId") UUID projectId, @Param("type") TestPlan.PlanType type);

    @Query("""
            SELECT * FROM test_plans 
            WHERE project_id = :projectId 
            AND (name ILIKE '%' || :search || '%' OR description ILIKE '%' || :search || '%')
            ORDER BY name
            """)
    Flux<TestPlan> searchByProjectIdAndText(
            @Param("projectId") UUID projectId,
            @Param("search") String search);

    @Query("""
            SELECT tp.*, p.name as project_name 
            FROM test_plans tp 
            JOIN test_case_projects p ON tp.project_id = p.id 
            WHERE tp.status = 'ACTIVE' 
            ORDER BY tp.updated_at DESC 
            LIMIT :limit
            """)
    Flux<TestPlan> findRecentlyUpdated(@Param("limit") int limit);
}
