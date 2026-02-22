package com.example.ragollama.testcases.domain.repository;

import com.example.ragollama.testcases.domain.entity.TestExecutionLog;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestExecutionLogRepository extends ReactiveCrudRepository<TestExecutionLog, UUID> {
    
    Flux<TestExecutionLog> findByTestCaseId(UUID testCaseId);
    
    Flux<TestExecutionLog> findByProjectId(UUID projectId);
    
    Mono<TestExecutionLog> findByExecutionId(String executionId);
    
    Flux<TestExecutionLog> findByCicdProvider(String cicdProvider);
    
    Flux<TestExecutionLog> findByStatus(String status);
    
    Flux<TestExecutionLog> findByTestCaseIdOrderByStartedAtDesc(UUID testCaseId);
    
    Mono<TestExecutionLog> findTopByTestCaseIdOrderByStartedAtDesc(UUID testCaseId);
    
    Flux<TestExecutionLog> findByTriggeredByAgent(String agentName);
    
    Mono<Long> countByTestCaseIdAndStatus(UUID testCaseId, String status);
}
