package com.svedentsov.rag.issues.domain.repository;

import com.svedentsov.rag.issues.domain.entity.IssueAssignment;
import com.svedentsov.rag.issues.domain.model.AssigneeType;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface IssueAssignmentRepository extends R2dbcRepository<IssueAssignment, UUID> {

    Flux<IssueAssignment> findAllByIssueIdOrderByAssignedAtDesc(UUID IssueId);

    Flux<IssueAssignment> findAllByAssigneeIdOrderByAssignedAtDesc(UUID assigneeId);

    Flux<IssueAssignment> findAllByAssigneeIdAndAssigneeTypeOrderByAssignedAtDesc(UUID assigneeId, AssigneeType assigneeType);

    Flux<IssueAssignment> findAllByAssigneeIdAndStatus(UUID assigneeId, IssueAssignment.AssignmentStatus status);

    Flux<IssueAssignment> findAllByIssueIdAndStatus(UUID IssueId, IssueAssignment.AssignmentStatus status);

    Mono<IssueAssignment> findFirstByIssueIdOrderByAssignedAtDesc(UUID IssueId);

    Mono<IssueAssignment> findFirstByIssueIdAndStatusOrderByAssignedAtDesc(UUID IssueId, IssueAssignment.AssignmentStatus status);
}
