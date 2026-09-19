package com.svedentsov.qa.tms.domain.integration.repository;

import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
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

    @Query("""
            SELECT *
              FROM test_case_projects
             WHERE LOWER(BTRIM(name)) = LOWER(BTRIM(:name))
             LIMIT 1
            """)
    Mono<TestCaseProject> findByNormalizedName(@Param("name") String name);

    @Query("""
            SELECT EXISTS (
                SELECT 1
                  FROM test_case_projects
                 WHERE LOWER(BTRIM(name)) = LOWER(BTRIM(:name))
            )
            """)
    Mono<Boolean> existsByNormalizedName(@Param("name") String name);

    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM test_case_projects")
    Mono<Integer> findMaxSortOrder();

    @Query("""
            UPDATE test_case_projects
               SET name = :name,
                   description = :description,
                   confluence_url = :confluenceUrl,
                   jira_project_key = :jiraProjectKey,
                   updated_at = GREATEST(:updatedAt, updated_at + INTERVAL '1 microsecond')
             WHERE id = :id
               AND updated_at = :expectedUpdatedAt
            RETURNING *
            """)
    Mono<TestCaseProject> updateMetadataIfVersionMatches(
            @Param("id") UUID id,
            @Param("name") String name,
            @Param("description") String description,
            @Param("confluenceUrl") String confluenceUrl,
            @Param("jiraProjectKey") String jiraProjectKey,
            @Param("updatedAt") java.time.OffsetDateTime updatedAt,
            @Param("expectedUpdatedAt") java.time.OffsetDateTime expectedUpdatedAt
    );

    @Modifying
    @Query("""
            UPDATE test_case_projects
               SET status = :status,
                   updated_at = GREATEST(:updatedAt, updated_at + INTERVAL '1 microsecond')
             WHERE id = :id AND updated_at = :expectedUpdatedAt
            """)
    Mono<Integer> updateStatusIfVersionMatches(
            @Param("id") UUID id,
            @Param("status") String status,
            @Param("updatedAt") java.time.OffsetDateTime updatedAt,
            @Param("expectedUpdatedAt") java.time.OffsetDateTime expectedUpdatedAt);

    @Modifying
    @Query("""
            UPDATE test_case_projects
               SET sort_order = :sortOrder,
                   updated_at = GREATEST(:updatedAt, updated_at + INTERVAL '1 microsecond')
             WHERE id = :id AND updated_at = :expectedUpdatedAt
            """)
    Mono<Integer> updateSortOrderIfVersionMatches(
            @Param("id") UUID id,
            @Param("sortOrder") int sortOrder,
            @Param("updatedAt") java.time.OffsetDateTime updatedAt,
            @Param("expectedUpdatedAt") java.time.OffsetDateTime expectedUpdatedAt);
}
