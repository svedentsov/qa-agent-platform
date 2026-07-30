package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.orchestration.security.AgentExecutionSafetyPolicy;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAuthorizationService;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContext;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class AgentStepPreflightService {

    private final AgentRegistryService agentRegistryService;
    private final WorkflowAuthorizationService authorizationService;
    private final StepIdempotencyGuard idempotencyGuard;
    private final AgentExecutionSafetyPolicy safetyPolicy;
    private final WorkflowOutputReferenceResolver outputReferenceResolver;

    public AgentStepPreflightResult validate(ComputableGraph.Node node, ExecutionState state) {
        String agentName = node.agentName();
        Optional<QaAgent> maybeAgent = agentRegistryService.getAgent(agentName);
        if (maybeAgent.isEmpty()) {
            return AgentStepPreflightResult.rejected(agentName, "Агент '" + agentName + "' не найден в реестре.");
        }

        QaAgent agent = maybeAgent.get();
        AgentContext stepContext;
        try {
            stepContext = prepareContext(node, state);
        } catch (ProcessingException error) {
            return AgentStepPreflightResult.rejected(agentName, error.getMessage());
        }
        Optional<AgentDefinition> definition = agentRegistryService.getDefinition(agentName);
        Optional<String> denyReason = authorizationService.denyReason(agentName, definition.orElse(null), stepContext);
        if (denyReason.isPresent()) {
            return AgentStepPreflightResult.rejected(agentName, denyReason.get());
        }

        AgentDefinition agentDefinition = definition.orElse(null);
        boolean controlledExecution = safetyPolicy.requiresControlledExecution(agentDefinition);
        Optional<String> approvalReason = safetyPolicy.approvalRequiredReason(
                agentName,
                agentDefinition,
                stepContext,
                state.isResumedAfterApproval()
        );
        if (approvalReason.isPresent()) {
            return AgentStepPreflightResult.approvalRequired(agentName, approvalReason.get());
        }
        Optional<String> duplicateReason = idempotencyGuard.duplicateReason(node, state, controlledExecution, stepContext);
        if (duplicateReason.isPresent()) {
            return AgentStepPreflightResult.rejected(agentName, duplicateReason.get());
        }
        stepContext = idempotencyGuard.withIdempotencyKey(node, state, controlledExecution, stepContext);

        if (shouldEnforceCanHandle(stepContext)) {
            try {
                if (!agent.canHandle(stepContext)) {
                    return AgentStepPreflightResult.rejected(
                            agentName,
                            "Агент '" + agentName + "' не может обработать подготовленный контекст сценария."
                    );
                }
            } catch (RuntimeException error) {
                return AgentStepPreflightResult.rejected(
                        agentName,
                        "Проверка canHandle агента '" + agentName + "' завершилась ошибкой: " + error.getMessage()
                );
            }
        }

        return AgentStepPreflightResult.allowed(agent, stepContext, agentDefinition);
    }

    private AgentContext prepareContext(ComputableGraph.Node node, ExecutionState state) {
        Map<String, Object> stepPayload = new HashMap<>(state.getAccumulatedContext());
        if (node.arguments() != null) {
            var reservedKeys = WorkflowSecurityContext.reservedKeys(node.arguments());
            if (!reservedKeys.isEmpty()) {
                throw new ProcessingException(
                        "Workflow node arguments contain reserved security fields: "
                                + String.join(", ", reservedKeys) + "."
                );
            }
            stepPayload.putAll(outputReferenceResolver.resolveArguments(node.arguments(), state.getAccumulatedContext()));
        }
        return AgentContext.builder()
                .sessionId(state.getSessionId())
                .traceId(state.getTraceId())
                .payload(stepPayload)
                .build();
    }

    private boolean shouldEnforceCanHandle(AgentContext context) {
        return safetyPolicy.isAgentMode(context);
    }
}
