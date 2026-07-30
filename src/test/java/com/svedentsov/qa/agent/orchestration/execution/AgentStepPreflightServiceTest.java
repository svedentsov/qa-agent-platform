package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.orchestration.security.AgentExecutionSafetyPolicy;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAuthorizationService;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContextKeys;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentContract;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentLifecycleStatus;
import com.svedentsov.qa.agent.registry.model.AgentPolicy;
import com.svedentsov.qa.agent.registry.model.AgentRuntimeSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentStepPreflightServiceTest {

    @Mock
    private AgentRegistryService agentRegistryService;

    @Mock
    private QaAgent agent;

    private AgentStepPreflightService service;

    @BeforeEach
    void setUp() {
        service = new AgentStepPreflightService(
                agentRegistryService,
                new WorkflowAuthorizationService(),
                new StepIdempotencyGuard(),
                new AgentExecutionSafetyPolicy(),
                new WorkflowOutputReferenceResolver()
        );
    }

    @Test
    void allowsAgentModeStepWhenAgentCanHandlePreparedContext() {
        ComputableGraph.Node node = node("reader", Map.of("requirementsText", "Checkout flow"));
        ExecutionState state = state(Map.of("mode", "AGENT", "query", "Build tests"));

        when(agentRegistryService.getAgent("reader")).thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition("reader")).thenReturn(Optional.of(definition("reader", AgentPolicy.none())));
        when(agent.canHandle(any(AgentContext.class))).thenReturn(true);

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isTrue();
        assertThat(result.agent()).isSameAs(agent);
        assertThat(result.context().payload())
                .containsEntry("mode", "AGENT")
                .containsEntry("query", "Build tests")
                .containsEntry("requirementsText", "Checkout flow");
        verify(agent).canHandle(result.context());
    }

    @Test
    void preservesDurableSessionAndTraceCorrelationInPreparedContext() {
        ComputableGraph.Node node = node("reader", Map.of());
        ExecutionState state = state(Map.of("mode", "AGENT"));
        UUID sessionId = UUID.randomUUID();
        String traceId = "trace-" + UUID.randomUUID();
        state.setSessionId(sessionId);
        state.setTraceId(traceId);

        when(agentRegistryService.getAgent("reader"))
                .thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition("reader"))
                .thenReturn(Optional.of(
                        definition("reader", AgentPolicy.none())
                ));
        when(agent.canHandle(any(AgentContext.class))).thenReturn(true);

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isTrue();
        assertThat(result.context().sessionId()).isEqualTo(sessionId);
        assertThat(result.context().traceId()).isEqualTo(traceId);
        verify(agent).canHandle(result.context());
    }

    @Test
    void resolvesWorkflowOutputReferenceBeforeCanHandle() {
        ComputableGraph.Node node = node("reader", Map.of(
                "artifact", Map.of("$ref", "workflowSteps.step-1.details.artifact")
        ));
        ExecutionState state = state(Map.of(
                "mode", "AGENT",
                "workflowSteps", Map.of(
                        "step-1", Map.of("details", Map.of("artifact", "checkout-test"))
                )
        ));

        when(agentRegistryService.getAgent("reader")).thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition("reader")).thenReturn(Optional.of(definition("reader", AgentPolicy.none())));
        when(agent.canHandle(any(AgentContext.class))).thenReturn(true);

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isTrue();
        assertThat(result.context().payload()).containsEntry("artifact", "checkout-test");
        verify(agent).canHandle(result.context());
    }

    @Test
    void rejectsUnknownAgentBeforeExecution() {
        ComputableGraph.Node node = node("missing-agent", Map.of());
        ExecutionState state = state(Map.of("mode", "AGENT"));

        when(agentRegistryService.getAgent("missing-agent")).thenReturn(Optional.empty());

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isFalse();
        assertThat(result.blockingResult().status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.blockingResult().summary()).contains("не найден");
    }

    @Test
    void rejectsReservedSecurityArgumentsBeforeAuthorizationOrAgentExecution() {
        ComputableGraph.Node node = node("reader", Map.of(
                "AuthorizedReadScopes", List.of("database:anything"),
                "requestIdentity", Map.of("roles", List.of("ROLE_ADMIN"))
        ));
        ExecutionState state = state(Map.of(
                "mode", "AGENT",
                WorkflowSecurityContextKeys.AUTHORIZED_READ_SCOPES, List.of("database:schema")
        ));

        when(agentRegistryService.getAgent("reader")).thenReturn(Optional.of(agent));

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isFalse();
        assertThat(result.blockingResult().status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.blockingResult().summary())
                .contains("reserved security fields")
                .contains("AuthorizedReadScopes")
                .contains("requestIdentity");
        verify(agentRegistryService, never()).getDefinition("reader");
        verify(agent, never()).canHandle(any(AgentContext.class));
    }

    @Test
    void rejectsAgentModeStepWhenCanHandleReturnsFalse() {
        ComputableGraph.Node node = node("reader", Map.of("input", "unsupported"));
        ExecutionState state = state(Map.of("mode", "AGENT"));

        when(agentRegistryService.getAgent("reader")).thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition("reader")).thenReturn(Optional.of(definition("reader", AgentPolicy.none())));
        when(agent.canHandle(any(AgentContext.class))).thenReturn(false);

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isFalse();
        assertThat(result.blockingResult().status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.blockingResult().summary()).contains("не может обработать");
    }

    @Test
    void requiresApprovalForWriteScopedAgentInAgentMode() {
        ComputableGraph.Node node = node("writer", Map.of("change", "create issue"));
        ExecutionState state = state(Map.of(
                "mode", "AGENT",
                WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES, List.of("jira:issues")
        ));
        AgentPolicy writePolicy = new AgentPolicy(false, "LOW", List.of(), List.of(), List.of("jira:issues"), List.of());

        when(agentRegistryService.getAgent("writer")).thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition("writer")).thenReturn(Optional.of(definition("writer", writePolicy)));

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isFalse();
        assertThat(result.blockingResult().status()).isEqualTo(AgentResult.Status.PENDING);
        assertThat(result.blockingResult().details()).containsEntry("approvalRequired", true);
    }

    @Test
    void allowsWriteScopedAgentWhenDryRunIsExplicit() {
        ComputableGraph.Node node = node("writer", Map.of("change", "create issue"));
        ExecutionState state = state(Map.of(
                "mode", "AGENT",
                "dryRun", true,
                WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES, List.of("jira:issues")
        ));
        AgentPolicy writePolicy = new AgentPolicy(false, "LOW", List.of(), List.of(), List.of("jira:issues"), List.of());

        when(agentRegistryService.getAgent("writer")).thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition("writer")).thenReturn(Optional.of(definition("writer", writePolicy)));
        when(agent.canHandle(any(AgentContext.class))).thenReturn(true);

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isTrue();
        assertThat(result.context().payload()).containsEntry("dryRun", true);
    }

    @Test
    void rejectsAgentModeStepWhenRequiredPermissionIsMissing() {
        ComputableGraph.Node node = node("restricted-reader", Map.of("input", "restricted"));
        ExecutionState state = state(Map.of(
                "mode", "AGENT",
                WorkflowSecurityContextKeys.REQUEST_IDENTITY, identity(List.of("AGENTOPS_VIEW"), List.of())
        ));
        AgentPolicy policy = new AgentPolicy(false, "LOW", List.of("AGENTOPS_MODEL_EDIT"), List.of(), List.of(), List.of());

        when(agentRegistryService.getAgent("restricted-reader")).thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition("restricted-reader"))
                .thenReturn(Optional.of(definition("restricted-reader", policy)));

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isFalse();
        assertThat(result.blockingResult().status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.blockingResult().summary()).contains("отсутствующие права").contains("AGENTOPS_MODEL_EDIT");
    }

    @Test
    void allowsAgentModeStepWhenRequiredPermissionIsGranted() {
        ComputableGraph.Node node = node("restricted-reader", Map.of("input", "restricted"));
        ExecutionState state = state(Map.of(
                "mode", "AGENT",
                WorkflowSecurityContextKeys.REQUEST_IDENTITY, identity(List.of("AGENTOPS_MODEL_EDIT"), List.of())
        ));
        AgentPolicy policy = new AgentPolicy(false, "LOW", List.of("AGENTOPS_MODEL_EDIT"), List.of(), List.of(), List.of());

        when(agentRegistryService.getAgent("restricted-reader")).thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition("restricted-reader"))
                .thenReturn(Optional.of(definition("restricted-reader", policy)));
        when(agent.canHandle(any(AgentContext.class))).thenReturn(true);

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isTrue();
        assertThat(result.context().payload()).containsKey(WorkflowSecurityContextKeys.REQUEST_IDENTITY);
    }

    @Test
    void rejectsAgentModeStepWhenRequestedProjectIsOutsideAuthorizedScope() {
        ComputableGraph.Node node = node("reader", Map.of("input", "restricted project"));
        ExecutionState state = state(Map.of(
                "mode", "AGENT",
                "projectId", "project-b",
                WorkflowSecurityContextKeys.AUTHORIZED_PROJECT_IDS, List.of("project-a")
        ));

        when(agentRegistryService.getAgent("reader")).thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition("reader")).thenReturn(Optional.of(definition("reader", AgentPolicy.none())));

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isFalse();
        assertThat(result.blockingResult().status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.blockingResult().summary()).contains("область доступа project").contains("project-b");
    }

    @Test
    void allowsDryRunWhenRequiredWriteScopeIsMissing() {
        ComputableGraph.Node node = node("writer", Map.of("change", "create issue"));
        ExecutionState state = state(Map.of(
                "mode", "AGENT",
                "dryRun", true,
                WorkflowSecurityContextKeys.REQUEST_IDENTITY, identity(List.of(), List.of("ROLE_QA"))
        ));
        AgentPolicy policy = new AgentPolicy(false, "LOW", List.of(), List.of(), List.of("jira:issues"), List.of());

        when(agentRegistryService.getAgent("writer")).thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition("writer")).thenReturn(Optional.of(definition("writer", policy)));
        when(agent.canHandle(any(AgentContext.class))).thenReturn(true);

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isTrue();
        assertThat(result.context().payload()).containsEntry("dryRun", true);
    }

    @Test
    void rejectsNonDryRunWhenRequiredWriteScopeIsMissing() {
        ComputableGraph.Node node = node("writer", Map.of("change", "create issue"));
        ExecutionState state = state(Map.of(
                "mode", "AGENT",
                WorkflowSecurityContextKeys.REQUEST_IDENTITY, identity(List.of(), List.of("ROLE_QA"))
        ));
        AgentPolicy policy = new AgentPolicy(false, "LOW", List.of(), List.of(), List.of("jira:issues"), List.of());

        when(agentRegistryService.getAgent("writer")).thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition("writer")).thenReturn(Optional.of(definition("writer", policy)));

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isFalse();
        assertThat(result.blockingResult().status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.blockingResult().summary()).contains("отсутствующие области write").contains("JIRA:ISSUES");
    }

    @Test
    void addsIdempotencyKeyForApprovedSideEffectStep() {
        ComputableGraph.Node node = node("writer", Map.of("change", "create issue"));
        ExecutionState state = state(Map.of(
                "mode", "AGENT",
                WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES, List.of("jira:issues")
        ));
        state.setResumedAfterApproval(true);
        AgentPolicy policy = new AgentPolicy(false, "LOW", List.of(), List.of(), List.of("jira:issues"), List.of());

        when(agentRegistryService.getAgent("writer")).thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition("writer")).thenReturn(Optional.of(definition("writer", policy)));
        when(agent.canHandle(any(AgentContext.class))).thenReturn(true);

        AgentStepPreflightResult result = service.validate(node, state);

        String expectedKey = state.getId() + ":step-1:writer";
        assertThat(result.allowed()).isTrue();
        assertThat(result.context().payload())
                .containsEntry(StepIdempotencyGuard.IDEMPOTENCY_KEY, expectedKey)
                .containsEntry(StepIdempotencyGuard.WORKFLOW_STEP_IDEMPOTENCY_KEY, expectedKey)
                .containsEntry("workflowStepId", "step-1");
    }

    @Test
    void rejectsDuplicateApprovedSideEffectStepByIdempotencyKey() {
        ComputableGraph.Node node = node("writer", Map.of("change", "create issue"));
        ExecutionState state = state(Map.of(
                "mode", "AGENT",
                WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES, List.of("jira:issues")
        ));
        state.setResumedAfterApproval(true);
        state.getAccumulatedContext().put(
                StepIdempotencyGuard.EXECUTED_IDEMPOTENCY_KEYS,
                List.of(state.getId() + ":step-1:writer")
        );
        AgentPolicy policy = new AgentPolicy(false, "LOW", List.of(), List.of(), List.of("jira:issues"), List.of());

        when(agentRegistryService.getAgent("writer")).thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition("writer")).thenReturn(Optional.of(definition("writer", policy)));

        AgentStepPreflightResult result = service.validate(node, state);

        assertThat(result.allowed()).isFalse();
        assertThat(result.blockingResult().summary()).contains("already executed").contains("step-1");
    }

    private ComputableGraph.Node node(String agentName, Map<String, Object> arguments) {
        return new ComputableGraph.Node("step-1", agentName, arguments, List.of());
    }

    private ExecutionState state(Map<String, Object> payload) {
        return ExecutionState.builder()
                .id(UUID.randomUUID())
                .status(ExecutionState.Status.RUNNING)
                .planSteps(List.of())
                .accumulatedContext(new HashMap<>(payload))
                .executionHistory(new ArrayList<>())
                .currentStepIndex(0)
                .build();
    }

    private Map<String, Object> identity(List<String> permissions, List<String> roles) {
        return Map.of(
                "permissions", permissions,
                "roles", roles
        );
    }

    private AgentDefinition definition(String name, AgentPolicy policy) {
        return new AgentDefinition(
                name,
                "Test agent",
                "test." + name,
                AgentLevel.L2,
                AgentCategory.ANALYTICS,
                List.of(),
                null,
                "1.0.0",
                "test",
                AgentLifecycleStatus.ACTIVE,
                AgentContract.defaultFor(name),
                policy,
                List.of(),
                policy.permissions(),
                policy.requiresApproval(),
                AgentRuntimeSummary.empty(),
                null,
                null,
                null
        );
    }
}
