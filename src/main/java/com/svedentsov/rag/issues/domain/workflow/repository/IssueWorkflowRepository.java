package com.svedentsov.rag.issues.domain.workflow.repository;

import com.svedentsov.rag.issues.domain.workflow.entity.IssueWorkflow;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface IssueWorkflowRepository extends R2dbcRepository<IssueWorkflow, UUID> {

    Flux<IssueWorkflow> findAllByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Flux<IssueWorkflow> findAllByIsActiveTrueOrderByCreatedAtDesc();

    Flux<IssueWorkflow> findAllByProjectIdIsNullOrderByCreatedAtDesc();

    Mono<IssueWorkflow> findByProjectIdAndIsDefaultTrue(UUID projectId);

    Mono<IssueWorkflow> findByProjectIdIsNullAndIsDefaultTrue();

    Mono<IssueWorkflow> findByProjectIdAndIssueType(UUID projectId, String IssueType);

    Mono<IssueWorkflow> findByProjectIdIsNullAndIssueType(String IssueType);

    Flux<IssueWorkflow> findAllByIssueType(String IssueType);

    /**
     * Находит активный workflow для проекта.
     * Сначала ищет специфичный для проекта, затем дефолтный.
     */
    default Mono<IssueWorkflow> findActiveWorkflowForProject(UUID projectId) {
        if (projectId == null) {
            return findByProjectIdIsNullAndIsDefaultTrue()
                    .switchIfEmpty(findAllByProjectIdIsNullOrderByCreatedAtDesc().next());
        }
        return findByProjectIdAndIsDefaultTrue(projectId)
                .switchIfEmpty(findAllByProjectIdOrderByCreatedAtDesc(projectId).next());
    }
}
