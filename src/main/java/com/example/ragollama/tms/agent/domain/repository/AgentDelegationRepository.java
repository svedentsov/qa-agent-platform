package com.example.ragollama.tms.agent.domain.repository;

import com.example.ragollama.tms.agent.domain.entity.AgentDelegation;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentDelegationRepository extends R2dbcRepository<AgentDelegation, UUID> {

    Flux<AgentDelegation> findAllByDelegatorAgent(String delegatorAgent);

    Flux<AgentDelegation> findAllByDelegateAgent(String delegateAgent);

    Flux<AgentDelegation> findAllByTestCaseId(UUID testCaseId);

    Flux<AgentDelegation> findAllByProjectId(UUID projectId);

    Flux<AgentDelegation> findAllByStatus(String status);

    Flux<AgentDelegation> findAllByDelegateAgentAndStatus(String delegateAgent, String status);

    Mono<AgentDelegation> findByDelegatorAgentAndDelegateAgentAndTestCaseId(
            String delegatorAgent, String delegateAgent, UUID testCaseId);
}
