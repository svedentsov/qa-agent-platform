package com.example.ragollama.tms.agent.domain.repository;

import com.example.ragollama.tms.agent.domain.entity.AgentTestCaseMapping;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentTestCaseMappingRepository extends R2dbcRepository<AgentTestCaseMapping, UUID> {

    Flux<AgentTestCaseMapping> findAllByAgentName(String agentName);

    Flux<AgentTestCaseMapping> findAllByTestCaseId(UUID testCaseId);

    Flux<AgentTestCaseMapping> findAllByProjectId(UUID projectId);

    Flux<AgentTestCaseMapping> findAllByAgentNameAndIsActiveTrue(String agentName);

    Flux<AgentTestCaseMapping> findAllByTestCaseIdAndIsActiveTrue(UUID testCaseId);

    Mono<AgentTestCaseMapping> findByAgentNameAndTestCaseId(String agentName, UUID testCaseId);

    Mono<Boolean> existsByAgentNameAndTestCaseId(String agentName, UUID testCaseId);

    Mono<Void> deleteByAgentNameAndTestCaseId(String agentName, UUID testCaseId);

    @Query("SELECT COUNT(*) FROM agent_testcase_mapping WHERE agent_name = :agentName AND is_active = true")
    Mono<Long> countActiveByAgentName(@Param("agentName") String agentName);

    @Query("SELECT DISTINCT agent_name FROM agent_testcase_mapping WHERE is_active = true")
    Flux<String> findAllActiveAgentNames();
}
