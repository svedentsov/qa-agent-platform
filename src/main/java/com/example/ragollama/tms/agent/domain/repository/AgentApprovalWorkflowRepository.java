package com.example.ragollama.tms.agent.domain.repository;

import com.example.ragollama.tms.agent.domain.entity.AgentApprovalWorkflow;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentApprovalWorkflowRepository extends R2dbcRepository<AgentApprovalWorkflow, UUID> {

    Flux<AgentApprovalWorkflow> findAllByTestCaseId(UUID testCaseId);

    Flux<AgentApprovalWorkflow> findAllByDraftId(UUID draftId);

    Flux<AgentApprovalWorkflow> findAllByProjectId(UUID projectId);

    Flux<AgentApprovalWorkflow> findAllByRequestingAgentOrderByCreatedAtDesc(String requestingAgent);

    Flux<AgentApprovalWorkflow> findAllByApprovingAgentOrderByCreatedAtDesc(String approvingAgent);

    Flux<AgentApprovalWorkflow> findAllByStatusOrderByCreatedAtDesc(String status);

    Flux<AgentApprovalWorkflow> findAllByStatusAndProjectId(String status, UUID projectId);

    Mono<AgentApprovalWorkflow> findByTestCaseIdAndStatus(UUID testCaseId, String status);
}
