package com.svedentsov.qa.tms.agent.api.controller;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.tms.agent.api.dto.AgentIntegrationStatusResponse;
import com.svedentsov.qa.tms.agent.domain.entity.AgentIntegrationConfig;
import com.svedentsov.qa.tms.agent.domain.repository.AgentIntegrationConfigRepository;
import com.svedentsov.qa.tms.domain.testrun.entity.TestExecutionLog;
import com.svedentsov.qa.tms.domain.testrun.repository.TestExecutionLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agent/integrations")
@RequiredArgsConstructor
public class AgentIntegrationController {

    private final AgentIntegrationConfigRepository integrationConfigRepository;
    private final TestExecutionLogRepository executionLogRepository;
    private final PermissionDecisionService permissionDecisionService;

    // ========== Integration Config Endpoints ==========

    @GetMapping("/configs")
    public Flux<AgentIntegrationConfig> getAllConfigs(@RequestParam(required = false) UUID projectId, @RequestParam(required = false) String integrationType) {
        return requireView().thenMany(Flux.defer(() -> {
            if (projectId != null && integrationType != null) {
                return integrationConfigRepository.findByProjectIdAndIntegrationType(projectId, integrationType);
            } else if (projectId != null) {
                return integrationConfigRepository.findByProjectId(projectId);
            }
            return integrationConfigRepository.findAll();
        }));
    }

    @PostMapping("/configs")
    public Mono<AgentIntegrationConfig> createConfig(@RequestBody AgentIntegrationConfig config) {
        return requireManage().then(Mono.defer(() -> {
            config.setId(UUID.randomUUID());
            return integrationConfigRepository.save(config);
        }));
    }

    @PutMapping("/configs/{id}")
    public Mono<AgentIntegrationConfig> updateConfig(@PathVariable UUID id, @RequestBody AgentIntegrationConfig config) {
        return requireManage().then(Mono.defer(() -> {
            config.setId(id);
            return integrationConfigRepository.save(config);
        }));
    }

    @DeleteMapping("/configs/{id}")
    public Mono<Void> deleteConfig(@PathVariable UUID id) {
        return requireManage().then(Mono.defer(() -> integrationConfigRepository.deleteById(id)));
    }

    // ========== CI/CD Integration Endpoints ==========

    @GetMapping("/cicd/executions")
    public Flux<TestExecutionLog> getExecutions(@RequestParam(required = false) UUID testCaseId,
                                                @RequestParam(required = false) UUID projectId,
                                                @RequestParam(required = false) String provider,
                                                @RequestParam(required = false) String status) {
        return requireView().thenMany(Flux.defer(() -> {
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
        }));
    }

    @GetMapping("/cicd/executions/{executionId}")
    public Mono<TestExecutionLog> getExecutionById(@PathVariable String executionId) {
        return requireView().then(Mono.defer(() -> executionLogRepository.findByExecutionId(executionId)));
    }

    @PostMapping("/cicd/executions")
    public Mono<TestExecutionLog> createExecution(@RequestBody TestExecutionLog execution) {
        return requireManage().then(Mono.defer(() -> {
            execution.setId(UUID.randomUUID());
            return executionLogRepository.save(execution);
        }));
    }

    @GetMapping("/cicd/executions/latest/{testCaseId}")
    public Mono<TestExecutionLog> getLatestExecution(@PathVariable UUID testCaseId) {
        return requireView().then(Mono.defer(
                () -> executionLogRepository.findTopByTestCaseIdOrderByStartedAtDesc(testCaseId)
        ));
    }

    // ========== Integration Status ==========

    @GetMapping("/status")
    public Mono<AgentIntegrationStatusResponse> getIntegrationStatus() {
        return requireView().then(Mono.defer(integrationConfigRepository::count))
                .map(count -> new AgentIntegrationStatusResponse(count, "ACTIVE"));
    }

    private Mono<Void> requireView() {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_VIEW);
    }

    private Mono<Void> requireManage() {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE);
    }
}
