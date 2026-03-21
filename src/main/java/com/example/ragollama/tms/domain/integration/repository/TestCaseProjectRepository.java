package com.example.ragollama.tms.domain.integration.repository;

import com.example.ragollama.tms.domain.integration.entity.TestCaseProject;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestCaseProjectRepository extends R2dbcRepository<TestCaseProject, UUID> {

    Flux<TestCaseProject> findAllByStatusOrderByCreatedAtDesc(TestCaseProject.ProjectStatus status);

    Flux<TestCaseProject> findAllByOrderByCreatedAtDesc();

    Flux<TestCaseProject> findAllByOrderBySortOrderAscCreatedAtDesc();

    Flux<TestCaseProject> findAllByStatusOrderBySortOrderAscCreatedAtDesc(TestCaseProject.ProjectStatus status);

    Mono<TestCaseProject> findByName(String name);

    Mono<Boolean> existsByName(String name);

    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM test_case_projects")
    Mono<Integer> findMaxSortOrder();
}
