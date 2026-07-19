package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowBudgetService;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.orchestration.security.AgentExecutionSafetyPolicy;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAuthorizationService;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContextKeys;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.ToolRegistryService;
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

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlanValidatorAgentTest {

    @Mock
    private ToolRegistryService toolRegistry;

    @Mock
    private AgentRegistryService agentRegistryService;

    @Mock
    private QaAgent agent;

    private PlanValidatorAgent validator;

    @BeforeEach
    void setUp() {
        validator = new PlanValidatorAgent(
                toolRegistry,
                agentRegistryService,
                new ObjectMapper(),
                new WorkflowBudgetService(),
                new WorkflowAuthorizationService(),
                new AgentExecutionSafetyPolicy()
        );
    }

    @Test
    void rejectsMissingRequiredInputFromAgentContract() {
        stubAgent("reader", definition("reader", contractRequiringInput("reader", "requirementsText"), AgentPolicy.none()));

        AgentResult result = validate(
                List.of(node("step-1", "reader", Map.of(), List.of())),
                Map.of("mode", "AGENT")
        );

        assertInvalid(result);
        assertThat(errors(result)).anySatisfy(error -> assertThat(error)
                .contains("step-1")
                .contains("$.requirementsText is required"));
    }

    @Test
    void allowsRequiredInputFromWorkflowContext() {
        stubAgent("reader", definition("reader", contractRequiringInput("reader", "requirementsText"), AgentPolicy.none()));

        AgentResult result = validate(
                List.of(node("step-1", "reader", Map.of(), List.of())),
                Map.of("mode", "AGENT", "requirementsText", "Checkout flow")
        );

        assertThat(result.details()).containsEntry("isValid", true);
        assertThat(errors(result)).isEmpty();
    }

    @Test
    void rejectsRequiredInputWhenOnlyObsoleteContextFieldIsProvided() {
        stubAgent("reader", definition("reader", contractRequiringInput("reader", "requirementsText"), AgentPolicy.none()));

        AgentResult result = validator.execute(new AgentContext(Map.of(
                "plan", List.of(node("step-1", "reader", Map.of(), List.of())),
                "context", Map.of("mode", "AGENT", "requirementsText", "Checkout flow")
        ))).block();

        assertInvalid(result);
        assertThat(errors(result)).anySatisfy(error -> assertThat(error)
                .contains("step-1")
                .contains("$.requirementsText is required"));
    }

    @Test
    void allowsRequiredInputFromDeclaredDependencyOutputReference() {
        stubAgent("producer", definition("producer", AgentContract.defaultFor("producer"), AgentPolicy.none()));
        stubAgent("consumer", definition("consumer", contractRequiringInput("consumer", "artifact"), AgentPolicy.none()));

        AgentResult result = validate(
                List.of(
                        node("step-2", "consumer", Map.of("artifact", Map.of("$ref", "workflowSteps.step-1.details.artifact")), List.of("step-1")),
                        node("step-1", "producer", Map.of(), List.of())
                ),
                Map.of("mode", "AGENT")
        );

        assertThat(result.details()).containsEntry("isValid", true);
        assertThat(errors(result)).isEmpty();
    }

    @Test
    void rejectsOutputReferenceWhenReferencedStepIsNotDeclaredAsDependency() {
        stubAgent("producer", definition("producer", AgentContract.defaultFor("producer"), AgentPolicy.none()));
        stubAgent("consumer", definition("consumer", contractRequiringInput("consumer", "artifact"), AgentPolicy.none()));

        AgentResult result = validate(
                List.of(
                        node("step-1", "producer", Map.of(), List.of()),
                        node("step-2", "consumer", Map.of("artifact", Map.of("$ref", "workflowSteps.step-1.details.artifact")), List.of())
                ),
                Map.of("mode", "AGENT")
        );

        assertInvalid(result);
        assertThat(errors(result)).anySatisfy(error -> assertThat(error)
                .contains("references step 'step-1'")
                .contains("does not declare it as dependency"));
    }

    @Test
    void rejectsSideEffectStepWithoutDryRunOrApprovalInAgentMode() {
        AgentPolicy writePolicy = new AgentPolicy(false, "LOW", List.of(), List.of(), List.of("jira:issues"), List.of());
        stubAgent("writer", definition("writer", AgentContract.defaultFor("writer"), writePolicy));

        AgentResult result = validate(
                List.of(node("step-1", "writer", Map.of("change", "create issue"), List.of())),
                Map.of(
                        "mode", "AGENT",
                        WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES, List.of("jira:issues")
                )
        );

        assertInvalid(result);
        assertThat(errors(result)).anySatisfy(error -> assertThat(error)
                .contains("safety policy failed")
                .contains("требует подтверждения или режима dryRun"));
    }

    @Test
    void rejectsOverBudgetPlanAndDependencyCycle() {
        stubAgent("reader", definition("reader", AgentContract.defaultFor("reader"), AgentPolicy.none()));
        List<ComputableGraph.Node> plan = List.of(
                node("step-0", "reader", Map.of(), List.of("step-1")),
                node("step-1", "reader", Map.of(), List.of("step-0")),
                node("step-2", "reader", Map.of(), List.of()),
                node("step-3", "reader", Map.of(), List.of()),
                node("step-4", "reader", Map.of(), List.of()),
                node("step-5", "reader", Map.of(), List.of())
        );

        AgentResult result = validate(plan, Map.of("mode", "AGENT"));

        assertInvalid(result);
        assertThat(errors(result)).anySatisfy(error -> assertThat(error).contains("max allowed is 5"));
        assertThat(errors(result)).anySatisfy(error -> assertThat(error).contains("cycle"));
    }

    @Test
    void rejectsUnknownAgentAndMissingDependency() {
        when(toolRegistry.getAgent("missing-agent")).thenReturn(Optional.empty());

        AgentResult result = validate(
                List.of(node("step-1", "missing-agent", Map.of(), List.of("step-0"))),
                Map.of("mode", "AGENT")
        );

        assertInvalid(result);
        assertThat(errors(result)).anySatisfy(error -> assertThat(error).contains("missing-agent"));
        assertThat(errors(result)).anySatisfy(error -> assertThat(error).contains("step-0"));
    }

    @Test
    void rejectsReservedSecurityArgumentsBeforeRegistryOrContractValidation() {
        AgentResult result = validate(
                List.of(node(
                        "step-1",
                        "reader",
                        Map.of(
                                "authorizedWriteScopes", List.of("workspace:files"),
                                "approvalId", "forged-approval"
                        ),
                        List.of()
                )),
                Map.of("mode", "AGENT")
        );

        assertInvalid(result);
        assertThat(errors(result)).anySatisfy(error -> assertThat(error)
                .contains("reserved security arguments")
                .contains("approvalId")
                .contains("authorizedWriteScopes"));
    }

    private void stubAgent(String name, AgentDefinition definition) {
        when(toolRegistry.getAgent(name)).thenReturn(Optional.of(agent));
        when(agentRegistryService.getDefinition(name)).thenReturn(Optional.of(definition));
    }

    private AgentResult validate(List<ComputableGraph.Node> plan, Map<String, Object> workflowContext) {
        return validator.execute(new AgentContext(Map.of(
                "plan", plan,
                PlanValidatorAgent.WORKFLOW_CONTEXT_KEY, workflowContext
        ))).block();
    }

    @SuppressWarnings("unchecked")
    private List<String> errors(AgentResult result) {
        return (List<String>) result.details().get("errors");
    }

    private void assertInvalid(AgentResult result) {
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.details()).containsEntry("isValid", false);
    }

    private ComputableGraph.Node node(String id, String agentName, Map<String, Object> arguments, List<String> dependencies) {
        return new ComputableGraph.Node(id, agentName, arguments, dependencies);
    }

    private AgentContract contractRequiringInput(String agentName, String fieldName) {
        return new AgentContract(
                agentName + "@test",
                "https://json-schema.org/draft/2020-12/schema",
                Map.of(
                        "type", "object",
                        "required", List.of(fieldName),
                        "properties", Map.of(fieldName, Map.of("type", "string"))
                ),
                AgentContract.defaultFor(agentName).outputSchema()
        );
    }

    private AgentDefinition definition(String name, AgentContract contract, AgentPolicy policy) {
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
                contract,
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
