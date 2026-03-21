package com.example.ragollama.tms.domain.testcase.repository;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseComment;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestCaseCommentRepository extends R2dbcRepository<TestCaseComment, UUID> {

    Flux<TestCaseComment> findAllByTestCaseIdOrderByCreatedAtAsc(UUID testCaseId);

    Flux<TestCaseComment> findAllByTestCaseIdAndParentCommentIdIsNullOrderByCreatedAtAsc(UUID testCaseId);

    Flux<TestCaseComment> findAllByParentCommentIdOrderByCreatedAtAsc(UUID parentCommentId);

    Flux<TestCaseComment> findAllByCreatedByOrderByCreatedAtDesc(String createdBy);

    Flux<TestCaseComment> findAllByTestCaseIdAndCommentTypeOrderByCreatedAtAsc(
            UUID testCaseId, TestCaseComment.CommentType commentType);

    Mono<Long> countByTestCaseId(UUID testCaseId);

    Mono<Long> countByTestCaseIdAndIsResolvedFalse(UUID testCaseId);

    Mono<Long> countByParentCommentId(UUID parentCommentId);

    @Query("""
            SELECT * FROM test_case_comments 
            WHERE test_case_id = :testCaseId 
            AND is_deleted = FALSE
            ORDER BY created_at ASC
            """)
    Flux<TestCaseComment> findActiveByTestCaseId(@Param("testCaseId") UUID testCaseId);

    @Query("""
            SELECT * FROM test_case_comments 
            WHERE test_case_id = :testCaseId 
            AND comment_type = 'QUESTION' 
            AND is_resolved = FALSE
            ORDER BY created_at ASC
            """)
    Flux<TestCaseComment> findOpenQuestionsByTestCaseId(@Param("testCaseId") UUID testCaseId);

    @Query("""
            SELECT * FROM test_case_comments 
            WHERE :mention = ANY(mentions)
            ORDER BY created_at DESC
            """)
    Flux<TestCaseComment> findByMention(@Param("mention") String mention);

    @Query("""
            SELECT * FROM test_case_comments 
            WHERE :mention = ANY(mentions)
            AND is_read = FALSE
            ORDER BY created_at DESC
            """)
    Flux<TestCaseComment> findUnreadByMention(@Param("mention") String mention);

    @Modifying
    @Query("UPDATE test_case_comments SET is_deleted = TRUE, deleted_by = :deletedBy, deleted_at = NOW() WHERE id = :id")
    Mono<Integer> softDelete(@Param("id") UUID id, @Param("deletedBy") String deletedBy);

    @Modifying
    @Query("UPDATE test_case_comments SET is_resolved = TRUE, resolved_by = :resolvedBy, resolved_at = NOW() WHERE id = :id")
    Mono<Integer> resolve(@Param("id") UUID id, @Param("resolvedBy") String resolvedBy);

    @Query("""
            SELECT tc.* FROM test_case_comments tc
            JOIN test_cases t ON tc.test_case_id = t.id
            WHERE t.project_id = :projectId
            AND tc.is_deleted = FALSE
            ORDER BY tc.created_at DESC
            LIMIT :limit
            """)
    Flux<TestCaseComment> findRecentByProjectId(
            @Param("projectId") UUID projectId,
            @Param("limit") int limit);
}