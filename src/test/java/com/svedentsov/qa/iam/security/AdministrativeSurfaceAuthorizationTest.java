package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.assistant.contract.AssistantModelTaskPort;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.assistant.contract.AssistantTurnPort;
import com.svedentsov.qa.optimization.IndexOptimizerService;
import com.svedentsov.qa.optimization.RagOptimizationController;
import com.svedentsov.qa.rag.api.RagController;
import com.svedentsov.qa.rag.cache.SemanticCacheService;
import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.shared.SystemMetricsService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.llm.OllamaManagementService;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.tms.agent.api.controller.AgentIntegrationController;
import com.svedentsov.qa.tms.agent.domain.repository.AgentIntegrationConfigRepository;
import com.svedentsov.qa.tms.domain.testrun.repository.TestExecutionLogRepository;
import com.svedentsov.qa.web.api.controller.ModelsController;
import com.svedentsov.qa.web.api.controller.SystemMetricsController;
import com.svedentsov.qa.web.api.dto.PullModelRequest;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdministrativeSurfaceAuthorizationTest {

    @Test
    void deniedModelOperationsDoNotPrepareOrStartTasks() {
        PermissionDecisionService permissions = deniedPermissions();
        OllamaManagementService ollama = mock(OllamaManagementService.class);
        AssistantModelTaskPort modelTasks = mock(AssistantModelTaskPort.class);
        AssistantTaskEventPort events = mock(AssistantTaskEventPort.class);
        TaskLifecycleService lifecycle = mock(TaskLifecycleService.class);
        BackgroundAuthorizationService backgroundAuthorization = mock(BackgroundAuthorizationService.class);
        ModelsController controller = new ModelsController(
                ollama, modelTasks, events, lifecycle, permissions,
                backgroundAuthorization
        );

        assertDenied(controller.list());
        assertDenied(controller.delete("restricted-model"));
        assertDenied(controller.pull(new PullModelRequest("restricted-model")));
        assertDenied(controller.trackTask(UUID.randomUUID()).then());
        assertDenied(controller.cancelTask(UUID.randomUUID()));

        verifyNoInteractions(ollama, modelTasks, events, lifecycle, backgroundAuthorization);
    }

    @Test
    void deniedMaintenanceOperationsDoNotReachOperationalServices() {
        PermissionDecisionService permissions = deniedPermissions();
        AssistantTurnPort turns = mock(AssistantTurnPort.class);
        SemanticCacheService cache = mock(SemanticCacheService.class);
        AgentPipelineExecutionService pipelines = mock(AgentPipelineExecutionService.class);
        IndexOptimizerService index = mock(IndexOptimizerService.class);
        SystemMetricsService metrics = mock(SystemMetricsService.class);

        assertDenied(new RagController(turns, cache, permissions, mock(ProjectAccessPolicy.class)).clearCache());
        assertDenied(new RagOptimizationController(pipelines, index, permissions).runIndexOptimization());
        assertDenied(new SystemMetricsController(metrics, permissions).getMetrics());

        verifyNoInteractions(turns, cache, pipelines, index, metrics);
    }

    @Test
    void deniedIntegrationOperationsDoNotQueryOrMutateRepositories() {
        PermissionDecisionService permissions = deniedPermissions();
        AgentIntegrationConfigRepository configs = mock(AgentIntegrationConfigRepository.class);
        TestExecutionLogRepository executions = mock(TestExecutionLogRepository.class);
        AgentIntegrationController controller = new AgentIntegrationController(
                configs, executions, permissions
        );

        assertDenied(controller.getAllConfigs(null, null).then());
        assertDenied(controller.deleteConfig(UUID.randomUUID()));
        assertDenied(controller.getExecutions(null, null, null, null).then());

        verifyNoInteractions(configs, executions);
    }

    private PermissionDecisionService deniedPermissions() {
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(permissions.requireAdminControlPlane(anyString()))
                .thenReturn(Mono.error(new AccessDeniedException("denied")));
        return permissions;
    }

    private void assertDenied(org.reactivestreams.Publisher<?> publisher) {
        StepVerifier.create(publisher)
                .expectError(AccessDeniedException.class)
                .verify();
    }
}
