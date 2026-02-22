package com.example.ragollama.testcases.domain.repository;

import com.example.ragollama.testcases.domain.entity.AgentEditLock;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public interface AgentEditLockRepository extends ReactiveCrudRepository<AgentEditLock, UUID> {
    
    Flux<AgentEditLock> findByTestCaseId(UUID testCaseId);
    
    Mono<AgentEditLock> findByLockToken(String lockToken);
    
    Mono<AgentEditLock> findByTestCaseIdAndLockType(UUID testCaseId, String lockType);
    
    Flux<AgentEditLock> findByExpiresAtGreaterThan(OffsetDateTime time);
    
    Flux<AgentEditLock> findByTestCaseIdAndExpiresAtGreaterThan(UUID testCaseId, OffsetDateTime time);
    
    Mono<AgentEditLock> findByTestCaseIdAndAgentNameAndExpiresAtGreaterThan(
            UUID testCaseId, String agentName, OffsetDateTime time);
    
    Mono<Long> deleteByExpiresAtLessThan(OffsetDateTime time);
}
