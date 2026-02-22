package com.example.ragollama.testcases.domain.repository;

import com.example.ragollama.testcases.domain.entity.AgentNotification;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentNotificationRepository extends R2dbcRepository<AgentNotification, UUID> {

    Flux<AgentNotification> findAllByAgentNameOrderByCreatedAtDesc(String agentName);

    Flux<AgentNotification> findAllByTestCaseId(UUID testCaseId);

    Flux<AgentNotification> findAllByProjectId(UUID projectId);

    Flux<AgentNotification> findAllByAgentNameAndStatusOrderByCreatedAtDesc(String agentName, String status);

    Flux<AgentNotification> findAllByAgentNameAndPriorityOrderByCreatedAtDesc(String agentName, String priority);

    Mono<Long> countByAgentNameAndStatus(String agentName, String status);

    @Modifying
    @Query("UPDATE agent_notifications SET status = 'READ', read_at = NOW() WHERE agent_name = :agentName AND status != 'READ'")
    Mono<Void> markAsReadByAgentName(@Param("agentName") String agentName);
    
    @Modifying
    @Query("DELETE FROM agent_notifications WHERE agent_name = :agentName AND status = :status")
    Mono<Void> deleteByAgentNameAndStatus(@Param("agentName") String agentName, @Param("status") String status);
}
