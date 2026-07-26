package com.svedentsov.qa.agent.registry.api;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.orchestration.security.AgentExecutionSafetyPolicy;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclProperties;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.api.dto.AgentTestRequest;
import com.svedentsov.qa.agent.registry.model.AgentContract;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentLifecycleStatus;
import com.svedentsov.qa.agent.registry.model.AgentPolicy;
import com.svedentsov.qa.agent.registry.model.AgentRuntimeSummary;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRegistryTestControllerTest {

    private AgentRegistryService registryService;
    private AgentPipelineExecutionService executionService;
    private PermissionDecisionService permissions;
    private SecurityContextAccessor securityContext;
    private AgentRegistryTestController controller;

    @BeforeEach
    void setUp() {
        registryService = mock(AgentRegistryService.class);
        executionService = mock(AgentPipelineExecutionService.class);
        permissions = mock(PermissionDecisionService.class);
        securityContext = mock(SecurityContextAccessor.class);
        controller = new AgentRegistryTestController(
                registryService,
                executionService,
                permissions,
                securityContext,
                new WorkflowAclGrantResolver(new WorkflowAclProperties()),
                new AgentExecutionSafetyPolicy()
        );
    }

    @Test
    void shouldRequireAdministrativePermissionBeforeResolvingAgent() {
        when(permissions.require(IamPermissionCatalog.ORCHESTRATION_ADMIN))
                .thenReturn(Mono.error(new AccessDeniedException("denied")));

        StepVerifier.create(controller.testAgent("safe-agent", new AgentTestRequest(Map.of())))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(registryService, never()).getDefinition(any());
        verify(executionService, never()).runSingleAgent(any(), any());
    }

    @Test
    void shouldFailClosedWhenTrustedIdentityIsMissing() {
        when(permissions.require(IamPermissionCatalog.ORCHESTRATION_ADMIN)).thenReturn(Mono.empty());
        when(securityContext.getCurrentTrustedIdentity()).thenReturn(Mono.empty());

        StepVerifier.create(controller.testAgent("safe-agent", new AgentTestRequest(Map.of())))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(registryService, never()).getDefinition(any());
        verify(executionService, never()).runSingleAgent(any(), any());
    }

    @Test
    void shouldRejectControlledAgentWithoutInvokingPipeline() {
        RequestIdentity identity = adminIdentity();
        when(permissions.require(IamPermissionCatalog.ORCHESTRATION_ADMIN)).thenReturn(Mono.empty());
        when(securityContext.getCurrentTrustedIdentity()).thenReturn(Mono.just(identity));
        when(registryService.getDefinition("file-system"))
                .thenReturn(Optional.of(controlledDefinition("file-system")));

        StepVerifier.create(controller.testAgent("file-system", new AgentTestRequest(Map.of("operation", "read"))))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(executionService, never()).runSingleAgent(any(), any());
    }

    @Test
    void shouldReplaceClientSecurityFieldsWithAuthoritativeIdentity() {
        RequestIdentity identity = adminIdentity();
        AgentResult expected = AgentResult.success("safe-agent", Map.of("ok", true));
        when(permissions.require(IamPermissionCatalog.ORCHESTRATION_ADMIN)).thenReturn(Mono.empty());
        when(securityContext.getCurrentTrustedIdentity()).thenReturn(Mono.just(identity));
        when(registryService.getDefinition("safe-agent"))
                .thenReturn(Optional.of(new AgentDefinition(
                        "safe-agent", "Safe", "test.SafeAgent", AgentLevel.L2
                )));
        when(executionService.runSingleAgent(eq("safe-agent"), any(AgentContext.class)))
                .thenReturn(Mono.just(expected));

        AgentTestRequest request = new AgentTestRequest(Map.of(
                "query", "review",
                "mode", "CLIENT_CONTROLLED",
                "roles", List.of("ROLE_SUPERUSER"),
                "permissions", List.of("PROJECT_FILE_WRITE"),
                "requestIdentity", Map.of("userId", "attacker")
        ));

        StepVerifier.create(controller.testAgent("safe-agent", request))
                .expectNext(expected)
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(executionService).runSingleAgent(eq("safe-agent"), contextCaptor.capture());
        AgentContext context = contextCaptor.getValue();
        assertThat(context.payload())
                .containsEntry("query", "review")
                .containsEntry("mode", "AGENT")
                .doesNotContainKeys("roles", "permissions");
        assertThat(context.payload().get("requestIdentity"))
                .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsEntry("userId", "user-1")
                .containsEntry("roles", List.of("ROLE_ADMIN"));
    }

    private RequestIdentity adminIdentity() {
        return RequestIdentity.authenticated(
                "admin",
                "user-1",
                List.of("ADMIN"),
                List.of(IamPermissionCatalog.ORCHESTRATION_ADMIN),
                List.of(),
                List.of()
        );
    }

    private AgentDefinition controlledDefinition(String name) {
        return new AgentDefinition(
                name,
                "Controlled",
                "test.ControlledAgent",
                AgentLevel.L2,
                AgentCategory.INFRASTRUCTURE,
                List.of(),
                null,
                "1.0.0",
                "test",
                AgentLifecycleStatus.ACTIVE,
                AgentContract.defaultFor(name),
                new AgentPolicy(true, "HIGH", List.of(), List.of(), List.of("workspace:files"), List.of()),
                List.of(),
                List.of(),
                true,
                AgentRuntimeSummary.empty(),
                null,
                null,
                null
        );
    }
}
