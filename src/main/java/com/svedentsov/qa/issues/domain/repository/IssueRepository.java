package com.svedentsov.qa.issues.domain.repository;

import com.svedentsov.qa.issues.domain.entity.Issue;
import com.svedentsov.qa.issues.domain.model.AssigneeType;
import com.svedentsov.qa.issues.domain.model.IssuePriority;
import com.svedentsov.qa.issues.domain.model.IssueStatus;
import com.svedentsov.qa.issues.domain.model.IssueType;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface IssueRepository extends R2dbcRepository<Issue, UUID> {

    // ==================== Basic Queries ====================

    Flux<Issue> findAllByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Flux<Issue> findAllByParentIssueIdOrderByCreatedAtAsc(UUID parentIssueId);

    Mono<Long> countByProjectId(UUID projectId);

    Mono<Long> countByProjectIdAndStatus(UUID projectId, IssueStatus status);

    Mono<Long> countByProjectIdAndType(UUID projectId, IssueType type);

    // ==================== Assignee Queries ====================

    Flux<Issue> findAllByAssigneeIdOrderByPriorityAscCreatedAtDesc(UUID assigneeId);

    Flux<Issue> findAllByAssigneeTypeAndAssigneeIdOrderByPriorityAscCreatedAtDesc(AssigneeType assigneeType, UUID assigneeId);

    Flux<Issue> findAllByAssigneeTypeAndAgentTypeOrderByPriorityAscCreatedAtDesc(AssigneeType assigneeType, String agentType);

    Mono<Long> countByAssigneeIdAndStatus(UUID assigneeId, IssueStatus status);

    @Query("""
            SELECT * FROM Issues 
            WHERE assignee_type = :assigneeType 
            AND status = :status
            ORDER BY priority ASC, created_at DESC
            LIMIT :limit
            """)
    Flux<Issue> findByAssigneeTypeAndStatus(@Param("assigneeType") String assigneeType,
                                            @Param("status") String status,
                                            @Param("limit") int limit);

    @Query("""
            SELECT * FROM Issues 
            WHERE project_id = :projectId 
            AND due_date < NOW()
            AND status NOT IN ('CLOSED', 'CANCELLED')
            ORDER BY due_date ASC
            """)
    Flux<Issue> findOverdueIssues(@Param("projectId") UUID projectId);

    // ==================== Reporter Queries ====================

    Flux<Issue> findAllByReporterIdOrderByCreatedAtDesc(UUID reporterId);

    Mono<Long> countByReporterId(UUID reporterId);

    // ==================== Status Queries ====================

    Flux<Issue> findAllByStatusOrderByPriorityAscCreatedAtDesc(IssueStatus status);

    Flux<Issue> findAllByProjectIdAndStatusOrderByPriorityAscCreatedAtDesc(UUID projectId, IssueStatus status);

    // ==================== Type Queries ====================

    Flux<Issue> findAllByTypeOrderByCreatedAtDesc(IssueType type);

    Flux<Issue> findAllByProjectIdAndTypeOrderByCreatedAtDesc(UUID projectId, IssueType type);

    // ==================== Priority Queries ====================

    Flux<Issue> findAllByPriorityOrderByCreatedAtDesc(IssuePriority priority);

    Flux<Issue> findAllByProjectIdAndPriorityOrderByCreatedAtDesc(UUID projectId, IssuePriority priority);

    // ==================== FTS Queries ====================

    @Query("""
            SELECT * FROM Issues 
            WHERE search_vector @@ websearch_to_tsquery('public.russian_nostop', :query)
            ORDER BY ts_rank(search_vector, websearch_to_tsquery('public.russian_nostop', :query)) DESC
            LIMIT :limit OFFSET :offset
            """)
    Flux<Issue> searchByText(@Param("query") String query, @Param("limit") int limit, @Param("offset") int offset);

    @Query("SELECT COUNT(*) FROM Issues WHERE search_vector @@ websearch_to_tsquery('public.russian_nostop', :query)")
    Mono<Long> countSearchByText(@Param("query") String query);

    @Query("""
            SELECT * FROM Issues 
            WHERE project_id = :projectId
            AND search_vector @@ websearch_to_tsquery('public.russian_nostop', :query)
            ORDER BY ts_rank(search_vector, websearch_to_tsquery('public.russian_nostop', :query)) DESC
            LIMIT :limit OFFSET :offset
            """)
    Flux<Issue> searchByTextInProject(@Param("projectId") UUID projectId, @Param("query") String query,
                                      @Param("limit") int limit, @Param("offset") int offset);

    // ==================== Filtered Queries ====================

    @Query("""
            SELECT * FROM Issues 
            WHERE (:projectId IS NULL OR project_id = :projectId)
            AND (:types IS NULL OR type = ANY(:types))
            AND (:statuses IS NULL OR status = ANY(:statuses))
            AND (:priorities IS NULL OR priority = ANY(:priorities))
            AND (:assigneeId IS NULL OR assignee_id = :assigneeId)
            AND (:assigneeType IS NULL OR assignee_type = :assigneeType)
            AND (:searchText IS NULL OR search_vector @@ websearch_to_tsquery('public.russian_nostop', :searchText))
            ORDER BY 
                CASE WHEN :searchText IS NOT NULL THEN ts_rank(search_vector, websearch_to_tsquery('public.russian_nostop', :searchText)) ELSE NULL END DESC,
                priority ASC,
                created_at DESC
            LIMIT :limit OFFSET :offset
            """)
    Flux<Issue> searchWithFilters(
            @Param("projectId") UUID projectId,
            @Param("types") String[] types,
            @Param("statuses") String[] statuses,
            @Param("priorities") String[] priorities,
            @Param("assigneeId") UUID assigneeId,
            @Param("assigneeType") String assigneeType,
            @Param("searchText") String searchText,
            @Param("limit") int limit,
            @Param("offset") int offset
    );

    @Query("""
            SELECT COUNT(*) FROM Issues 
            WHERE (:projectId IS NULL OR project_id = :projectId)
            AND (:types IS NULL OR type = ANY(:types))
            AND (:statuses IS NULL OR status = ANY(:statuses))
            AND (:priorities IS NULL OR priority = ANY(:priorities))
            AND (:assigneeId IS NULL OR assignee_id = :assigneeId)
            AND (:assigneeType IS NULL OR assignee_type = :assigneeType)
            AND (:searchText IS NULL OR search_vector @@ websearch_to_tsquery('public.russian_nostop', :searchText))
            """)
    Mono<Long> countWithFilters(
            @Param("projectId") UUID projectId,
            @Param("types") String[] types,
            @Param("statuses") String[] statuses,
            @Param("priorities") String[] priorities,
            @Param("assigneeId") UUID assigneeId,
            @Param("assigneeType") String assigneeType,
            @Param("searchText") String searchText
    );

    // ==================== Similar Issues ====================

    @Query("""
            SELECT * FROM Issues 
            WHERE project_id = :projectId AND id != :excludeId
            AND search_vector @@ websearch_to_tsquery('public.russian_nostop', :textQuery)
            ORDER BY ts_rank(search_vector, websearch_to_tsquery('public.russian_nostop', :textQuery)) DESC
            LIMIT :limit
            """)
    Flux<Issue> findSimilarByText(
            @Param("projectId") UUID projectId,
            @Param("textQuery") String textQuery,
            @Param("excludeId") UUID excludeId,
            @Param("limit") int limit
    );

    // ==================== Analytics Queries ====================

    @Query("""
            SELECT COUNT(*) FROM Issues 
            WHERE project_id = :projectId 
            AND status IN ('OPEN', 'IN_PROGRESS', 'IN_REVIEW')
            """)
    Mono<Long> countActiveByProjectId(@Param("projectId") UUID projectId);

    @Query("""
            SELECT COUNT(*) FROM Issues 
            WHERE project_id = :projectId 
            AND type = 'BUG' 
            AND status IN ('OPEN', 'IN_PROGRESS')
            """)
    Mono<Long> countOpenBugsByProjectId(@Param("projectId") UUID projectId);

    @Query("""
            SELECT COUNT(*) FROM Issues 
            WHERE assignee_type = 'AGENT' 
            AND status IN ('OPEN', 'IN_PROGRESS')
            """)
    Mono<Long> countActiveAgentIssues();

    @Query("""
            SELECT COUNT(*) FROM Issues 
            WHERE assignee_type = :assigneeType 
            AND status IN ('OPEN', 'IN_PROGRESS')
            """)
    Mono<Long> countActiveByAssigneeType(@Param("assigneeType") String assigneeType);

    @Query("""
            SELECT COUNT(*) FROM Issues 
            WHERE project_id = :projectId 
            AND status IN ('OPEN', 'IN_PROGRESS', 'IN_REVIEW')
            AND due_date < NOW()
            """)
    Mono<Long> countOverdueByProjectId(@Param("projectId") UUID projectId);

    @Query("""
            SELECT * FROM Issues 
            WHERE project_id = :projectId 
            AND status = 'RESOLVED'
            AND resolved_at BETWEEN :from AND :to
            """)
    Flux<Issue> findResolvedBetween(@Param("projectId") UUID projectId,
                                    @Param("from") java.time.LocalDateTime from,
                                    @Param("to") java.time.LocalDateTime to);

    @Query("""
            SELECT * FROM Issues 
            WHERE project_id = :projectId 
            AND status = 'CLOSED'
            AND closed_at BETWEEN :from AND :to
            """)
    Flux<Issue> findClosedBetween(@Param("projectId") UUID projectId,
                                  @Param("from") java.time.LocalDateTime from,
                                  @Param("to") java.time.LocalDateTime to);

    @Query("""
            SELECT COUNT(*) FROM Issues 
            WHERE project_id = :projectId 
            AND status = 'CLOSED'
            AND closed_at BETWEEN :from AND :to
            """)
    Mono<Long> countClosedBetween(@Param("projectId") UUID projectId,
                                  @Param("from") java.time.LocalDateTime from,
                                  @Param("to") java.time.LocalDateTime to);

    // ==================== Workflow Queries ====================

    Flux<Issue> findAllByWorkflowStateIdOrderByPriorityAscCreatedAtDesc(UUID workflowStateId);

    Mono<Long> countByWorkflowStateId(UUID workflowStateId);

    // ==================== Bulk Operations ====================

    @Query("UPDATE issues SET status = 'ARCHIVED', updated_at = NOW(), updated_by = :updatedBy WHERE id = ANY(:ids)")
    Mono<Long> bulkArchive(@Param("ids") UUID[] ids, @Param("updatedBy") String updatedBy);

    @Query("UPDATE issues SET status = :status, updated_at = NOW(), updated_by = :updatedBy WHERE id = ANY(:ids)")
    Mono<Long> bulkUpdateStatus(@Param("ids") UUID[] ids, @Param("status") String status, @Param("updatedBy") String updatedBy);

    @Query("""
            UPDATE issues
               SET assignee_id = :assigneeId,
                   assignee_type = CASE
                       WHEN :assigneeId IS NULL THEN 'UNASSIGNED'
                       ELSE 'HUMAN'
                   END,
                   updated_at = NOW(),
                   updated_by = :updatedBy
             WHERE id = ANY(:ids)
            """)
    Mono<Long> bulkUpdateAssignee(@Param("ids") UUID[] ids, @Param("assigneeId") UUID assigneeId, @Param("updatedBy") String updatedBy);
}
