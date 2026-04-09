package com.svedentsov.rag.issues.domain.workflow.repository;

import com.svedentsov.rag.issues.domain.workflow.entity.WorkflowState;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface WorkflowStateRepository extends R2dbcRepository<WorkflowState, UUID> {

    Flux<WorkflowState> findAllByWorkflowIdOrderByOrderIndexAsc(UUID workflowId);

    Mono<WorkflowState> findByWorkflowIdAndIsInitialTrue(UUID workflowId);

    Flux<WorkflowState> findAllByWorkflowIdAndIsFinalTrue(UUID workflowId);

    Mono<Long> countByWorkflowId(UUID workflowId);
}
