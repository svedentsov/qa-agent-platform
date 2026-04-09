package com.svedentsov.rag.issues.domain.repository;

import com.svedentsov.rag.issues.domain.entity.IssueComment;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface IssueCommentRepository extends R2dbcRepository<IssueComment, UUID> {

    Flux<IssueComment> findAllByIssueIdOrderByCreatedAtDesc(UUID IssueId);

    Flux<IssueComment> findAllByIssueIdOrderByCreatedAtAsc(UUID IssueId);

    Flux<IssueComment> findAllByParentCommentIdOrderByCreatedAtAsc(UUID parentCommentId);

    Flux<IssueComment> findAllByAuthorIdOrderByCreatedAtDesc(UUID authorId);

    Flux<IssueComment> findAllByIssueIdAndIsInternalFalseOrderByCreatedAtAsc(UUID IssueId);
}
