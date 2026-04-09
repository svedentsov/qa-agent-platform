package com.svedentsov.rag.issues.domain.workflow.repository;

import com.svedentsov.rag.issues.domain.workflow.entity.WorkflowTransition;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface WorkflowTransitionRepository extends R2dbcRepository<WorkflowTransition, UUID> {

    Flux<WorkflowTransition> findAllByWorkflowIdOrderByOrderIndexAsc(UUID workflowId);

    Flux<WorkflowTransition> findAllByWorkflowIdAndFromStateIdOrderByOrderIndexAsc(UUID workflowId, UUID fromStateId);

    Flux<WorkflowTransition> findAllByWorkflowIdAndToStateIdOrderByOrderIndexAsc(UUID workflowId, UUID toStateId);

    Flux<WorkflowTransition> findAllByFromStateIdOrderByOrderIndexAsc(UUID fromStateId);

    Mono<WorkflowTransition> findByWorkflowIdAndAction(UUID workflowId, String action);

    Mono<Long> countByWorkflowId(UUID workflowId);
}
