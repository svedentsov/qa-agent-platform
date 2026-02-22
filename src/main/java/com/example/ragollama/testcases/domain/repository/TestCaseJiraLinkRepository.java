package com.example.ragollama.testcases.domain.repository;

import com.example.ragollama.testcases.domain.entity.TestCaseJiraLink;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestCaseJiraLinkRepository extends ReactiveCrudRepository<TestCaseJiraLink, UUID> {
    
    Flux<TestCaseJiraLink> findByTestCaseId(UUID testCaseId);
    
    Flux<TestCaseJiraLink> findByProjectId(UUID projectId);
    
    Mono<TestCaseJiraLink> findByTestCaseIdAndJiraIssueKey(UUID testCaseId, String jiraIssueKey);
    
    Mono<TestCaseJiraLink> findByJiraIssueKey(String jiraIssueKey);
    
    Flux<TestCaseJiraLink> findBySyncStatus(String syncStatus);
    
    Mono<Long> countByTestCaseId(UUID testCaseId);
    
    Mono<Void> deleteByTestCaseId(UUID testCaseId);
}
