package com.example.ragollama.tms.agent.domain.repository;

import com.example.ragollama.tms.agent.domain.entity.AgentActivityLog;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Репозиторий для работы с активностью агентов.
 */
@Repository
public interface AgentActivityLogRepository extends ReactiveCrudRepository<AgentActivityLog, UUID> {

    /**
     * Найти все активности агента.
     */
    Flux<AgentActivityLog> findByAgentName(String agentName);

    /**
     * Найти активные сессии агента.
     */
    Flux<AgentActivityLog> findByAgentNameAndStatus(String agentName, String status);

    /**
     * Найти активности по тест-кейсу.
     */
    Flux<AgentActivityLog> findByTestCaseId(UUID testCaseId);

    /**
     * Найти активные сессии по тест-кейсу.
     */
    Flux<AgentActivityLog> findByTestCaseIdAndStatus(UUID testCaseId, String status);

    /**
     * Найти активности по проекту.
     */
    Flux<AgentActivityLog> findByProjectId(UUID projectId);

    /**
     * Найти активные сессии по проекту.
     */
    Flux<AgentActivityLog> findByProjectIdAndStatus(UUID projectId, String status);

    /**
     * Найти все активные сессии.
     */
    Flux<AgentActivityLog> findByStatus(String status);

    /**
     * Найти активности по типу.
     */
    Flux<AgentActivityLog> findByActivityType(String activityType);

    /**
     * Найти активные сессии с heartbeat позже указанного времени.
     */
    Flux<AgentActivityLog> findByStatusAndLastHeartbeatGreaterThan(String status, OffsetDateTime heartbeat);

    /**
     * Найти неактивные сессии (heartbeat раньше указанного времени).
     */
    Flux<AgentActivityLog> findByStatusAndLastHeartbeatLessThan(String status, OffsetDateTime heartbeat);

    /**
     * Найти активную сессию агента для тест-кейса.
     */
    Mono<AgentActivityLog> findByAgentNameAndTestCaseIdAndStatus(
            String agentName, UUID testCaseId, String status);

    /**
     * Найти активную сессию агента для проекта.
     */
    Mono<AgentActivityLog> findByAgentNameAndProjectIdAndStatus(
            String agentName, UUID projectId, String status);

    /**
     * Удалить неактивные сессии.
     */
    Mono<Long> deleteByStatusAndLastHeartbeatLessThan(String status, OffsetDateTime heartbeat);

    /**
     * Подсчитать активные сессии для тест-кейса.
     */
    Mono<Long> countByTestCaseIdAndStatus(UUID testCaseId, String status);

    /**
     * Подсчитать активные сессии для проекта.
     */
    Mono<Long> countByProjectIdAndStatus(UUID projectId, String status);

    /**
     * Подсчитать активные сессии агента.
     */
    Mono<Long> countByAgentNameAndStatus(String agentName, String status);
}
