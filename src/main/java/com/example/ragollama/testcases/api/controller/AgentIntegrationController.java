package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.testcases.domain.entity.AgentIntegrationConfig;
import com.example.ragollama.testcases.domain.entity.TestCaseJiraLink;
import com.example.ragollama.testcases.domain.entity.TestExecutionLog;
import com.example.ragollama.testcases.domain.repository.AgentIntegrationConfigRepository;
import com.example.ragollama.testcases.domain.repository.TestCaseJiraLinkRepository;
import com.example.ragollama.testcases.domain.repository.TestExecutionLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agent/integrations")
@RequiredArgsConstructor
public class AgentIntegrationController {

    private final AgentIntegrationConfigRepository integrationConfigRepository;
    private final TestCaseJiraLinkRepository jiraLinkRepository;
    private final TestExecutionLogRepository executionLogRepository;

    // ========== Integration Config Endpoints ==========

    @GetMapping("/configs")
    public Flux<AgentIntegrationConfig> getAllConfigs(@RequestParam(required = false) UUID projectId,
                                                       @RequestParam(required = false) String integrationType) {
        if (projectId != null && integrationType != null) {
            return integrationConfigRepository.findByProjectIdAndIntegrationType(projectId, integrationType);
        } else if (projectId != null) {
            return integrationConfigRepository.findByProjectId(projectId);
        }
        return integrationConfigRepository.findAll();
    }

    @PostMapping("/configs")
    public Mono<AgentIntegrationConfig> createConfig(@RequestBody AgentIntegrationConfig config) {
        config.setId(UUID.randomUUID());
        return integrationConfigRepository.save(config);
    }

    @PutMapping("/configs/{id}")
    public Mono<AgentIntegrationConfig> updateConfig(@PathVariable UUID id, @RequestBody AgentIntegrationConfig config) {
        config.setId(id);
        return integrationConfigRepository.save(config);
    }

    @DeleteMapping("/configs/{id}")
    public Mono<Void> deleteConfig(@PathVariable UUID id) {
        return integrationConfigRepository.deleteById(id);
    }

    // ========== Jira Integration Endpoints ==========

    @GetMapping("/jira/links")
    public Flux<TestCaseJiraLink> getJiraLinks(@RequestParam(required = false) UUID testCaseId,
                                                @RequestParam(required = false) UUID projectId) {
        if (testCaseId != null) {
            return jiraLinkRepository.findByTestCaseId(testCaseId);
        } else if (projectId != null) {
            return jiraLinkRepository.findByProjectId(projectId);
        }
        return jiraLinkRepository.findAll();
    }

    @PostMapping("/jira/links")
    public Mono<TestCaseJiraLink> createJiraLink(@RequestBody TestCaseJiraLink link) {
        link.setId(UUID.randomUUID());
        return jiraLinkRepository.save(link);
    }

    @GetMapping("/jira/links/sync-status/{status}")
    public Flux<TestCaseJiraLink> getJiraLinksBySyncStatus(@PathVariable String status) {
        return jiraLinkRepository.findBySyncStatus(status);
    }

    // ========== CI/CD Integration Endpoints ==========

    @GetMapping("/cicd/executions")
    public Flux<TestExecutionLog> getExecutions(@RequestParam(required = false) UUID testCaseId,
                                                 @RequestParam(required = false) UUID projectId,
                                                 @RequestParam(required = false) String provider,
                                                 @RequestParam(required = false) String status) {
        if (testCaseId != null) {
            return executionLogRepository.findByTestCaseId(testCaseId);
        } else if (provider != null) {
            return executionLogRepository.findByCicdProvider(provider);
        } else if (status != null) {
            return executionLogRepository.findByStatus(status);
        } else if (projectId != null) {
            return executionLogRepository.findByProjectId(projectId);
        }
        return executionLogRepository.findAll();
    }

    @GetMapping("/cicd/executions/{executionId}")
    public Mono<TestExecutionLog> getExecutionById(@PathVariable String executionId) {
        return executionLogRepository.findByExecutionId(executionId);
    }

    @PostMapping("/cicd/executions")
    public Mono<TestExecutionLog> createExecution(@RequestBody TestExecutionLog execution) {
        execution.setId(UUID.randomUUID());
        return executionLogRepository.save(execution);
    }

    @GetMapping("/cicd/executions/latest/{testCaseId}")
    public Mono<TestExecutionLog> getLatestExecution(@PathVariable UUID testCaseId) {
        return executionLogRepository.findTopByTestCaseIdOrderByStartedAtDesc(testCaseId);
    }

    // ========== Integration Status ==========

    @GetMapping("/status")
    public Mono<Map<String, Object>> getIntegrationStatus() {
        return integrationConfigRepository.count()
                .map(count -> Map.of(
                        "totalConfigs", count,
                        "status", "ACTIVE"
                ));
    }
}
