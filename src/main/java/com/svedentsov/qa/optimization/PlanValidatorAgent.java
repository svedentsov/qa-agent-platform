package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowBudgetService;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowOutputReferenceResolver;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.orchestration.security.AgentExecutionSafetyPolicy;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAuthorizationService;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContext;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.ToolRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentContract;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class PlanValidatorAgent implements ToolAgent {

    public static final String WORKFLOW_CONTEXT_KEY = "workflowContext";

    private final ToolRegistryService toolRegistry;
    private final AgentRegistryService agentRegistryService;
    private final ObjectMapper objectMapper;
    private final WorkflowBudgetService budgetService;
    private final WorkflowAuthorizationService authorizationService;
    private final AgentExecutionSafetyPolicy safetyPolicy;

    @Override
    public String getName() {
        return "plan-validator";
    }

    @Override
    public String getDescription() {
        return "Проверяет сгенерированный workflow DAG на корректность: существование агентов, валидность зависимостей, отсутствие циклов.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().get("plan") instanceof List;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
            List<String> errors = new ArrayList<>();
            List<ComputableGraph.Node> plan = readPlan(context, errors);
            AgentContext workflowContext = new AgentContext(workflowPayload(context));

            validatePlanSize(plan, workflowContext, errors);
            Map<String, Integer> nodePositions = collectNodePositions(plan, errors);

            for (int i = 0; i < plan.size(); i++) {
                validateNode(plan.get(i), i, nodePositions, workflowContext, errors);
            }
            validateDependencyCycles(plan, nodePositions, errors);

            if (errors.isEmpty()) {
                return new AgentResult(getName(), AgentResult.Status.SUCCESS, "План успешно прошел валидацию.", Map.of("isValid", true, "errors", Collections.emptyList()));
            } else {
                log.warn("Обнаружены ошибки в сгенерированном плане: {}", errors);
                return new AgentResult(getName(), AgentResult.Status.SUCCESS, "План содержит ошибки.", Map.of("isValid", false, "errors", errors));
            }
        });
    }

    private List<ComputableGraph.Node> readPlan(AgentContext context, List<String> errors) {
        Object rawPlan = context.payload().get("plan");
        if (!(rawPlan instanceof List<?>)) {
            errors.add("Workflow plan must be a JSON array.");
            return List.of();
        }
        try {
            return objectMapper.convertValue(rawPlan, new TypeReference<>() {
            });
        } catch (IllegalArgumentException error) {
            errors.add("Workflow plan cannot be parsed: " + error.getMessage());
            return List.of();
        }
    }

    private Map<String, Object> workflowPayload(AgentContext context) {
        Object rawWorkflowContext = context.payload().get(WORKFLOW_CONTEXT_KEY);
        if (rawWorkflowContext instanceof Map<?, ?> rawMap) {
            return toStringObjectMap(rawMap);
        }
        return Map.of();
    }

    private void validatePlanSize(List<ComputableGraph.Node> plan, AgentContext workflowContext, List<String> errors) {
        if (plan.isEmpty()) {
            errors.add("Workflow plan must contain at least one step.");
            return;
        }

        budgetService.validatePlan(new ComputableGraph(plan), workflowContext)
                .ifPresent(result -> errors.add(result.summary()));
    }

    private Map<String, Integer> collectNodePositions(List<ComputableGraph.Node> plan, List<String> errors) {
        Map<String, Integer> positions = new LinkedHashMap<>();
        for (int i = 0; i < plan.size(); i++) {
            ComputableGraph.Node node = plan.get(i);
            if (node == null) {
                errors.add("Workflow step at index " + i + " is null.");
                continue;
            }
            String id = trimToNull(node.id());
            if (id == null) {
                errors.add("Workflow step at index " + i + " has blank id.");
                continue;
            }
            if (positions.containsKey(id)) {
                errors.add("Workflow plan contains duplicate step id '" + id + "'.");
                continue;
            }
            positions.put(id, i);
        }
        return positions;
    }

    private void validateNode(
            ComputableGraph.Node node,
            int index,
            Map<String, Integer> nodePositions,
            AgentContext workflowContext,
            List<String> errors
    ) {
        if (node == null) {
            return;
        }

        String nodeId = displayNodeId(node, index);
        String agentName = trimToNull(node.agentName());
        if (agentName == null) {
            errors.add("Node '" + nodeId + "' has blank agentName.");
            return;
        }

        validateDependencies(node, index, nodePositions, errors);

        List<String> reservedKeys = WorkflowSecurityContext.reservedKeys(safeArguments(node));
        if (!reservedKeys.isEmpty()) {
            errors.add("Node '" + nodeId + "' contains reserved security arguments: "
                    + String.join(", ", reservedKeys) + ".");
            return;
        }

        if (toolRegistry.getAgent(agentName).isEmpty()) {
            errors.add(String.format("Узел '%s' ссылается на несуществующий или недоступный workflow-агент '%s'.", nodeId, agentName));
            return;
        }

        Optional<AgentDefinition> definition = agentRegistryService.getDefinition(agentName);
        if (definition.isEmpty()) {
            errors.add(String.format("Узел '%s' ссылается на агент '%s' без registry definition.", nodeId, agentName));
            return;
        }

        AgentContext stepContext = stepContext(workflowContext, node);
        authorizationService.denyReason(agentName, definition.get(), stepContext)
                .ifPresent(reason -> errors.add("Node '" + nodeId + "' authorization failed: " + reason));
        safetyPolicy.approvalRequiredReason(agentName, definition.get(), stepContext, false)
                .ifPresent(reason -> errors.add("Node '" + nodeId + "' safety policy failed: " + reason));
        validateOutputReferences(nodeId, node, nodePositions, errors);
        validateInputContract(nodeId, node, definition.get(), workflowContext, errors);
    }

    private void validateDependencies(
            ComputableGraph.Node node,
            int index,
            Map<String, Integer> nodePositions,
            List<String> errors
    ) {
        String nodeId = displayNodeId(node, index);
        Set<String> seen = new LinkedHashSet<>();
        for (String depId : safeDependencies(node)) {
            String dependency = trimToNull(depId);
            if (dependency == null) {
                errors.add("Node '" + nodeId + "' has blank dependency id.");
                continue;
            }
            if (!seen.add(dependency)) {
                errors.add("Node '" + nodeId + "' declares duplicate dependency '" + dependency + "'.");
            }
            Integer dependencyPosition = nodePositions.get(dependency);
            if (dependencyPosition == null) {
                errors.add(String.format("Узел '%s' имеет неразрешенную зависимость: '%s'.", nodeId, dependency));
                continue;
            }
            if (dependency.equals(node.id())) {
                errors.add("Node '" + nodeId + "' cannot depend on itself.");
            }
        }
    }

    private void validateDependencyCycles(
            List<ComputableGraph.Node> plan,
            Map<String, Integer> nodePositions,
            List<String> errors
    ) {
        Map<String, ComputableGraph.Node> nodesById = new LinkedHashMap<>();
        for (ComputableGraph.Node node : plan) {
            if (node != null && nodePositions.containsKey(node.id())) {
                nodesById.put(node.id(), node);
            }
        }

        Set<String> visiting = new LinkedHashSet<>();
        Set<String> visited = new LinkedHashSet<>();
        Set<String> reported = new LinkedHashSet<>();
        for (String nodeId : nodesById.keySet()) {
            detectCycle(nodeId, nodesById, visiting, visited, reported, errors);
        }
    }

    private void detectCycle(
            String nodeId,
            Map<String, ComputableGraph.Node> nodesById,
            Set<String> visiting,
            Set<String> visited,
            Set<String> reported,
            List<String> errors
    ) {
        if (visited.contains(nodeId)) {
            return;
        }
        if (!visiting.add(nodeId)) {
            if (reported.add(nodeId)) {
                errors.add("Workflow dependency graph contains a cycle involving step '" + nodeId + "'.");
            }
            return;
        }

        ComputableGraph.Node node = nodesById.get(nodeId);
        if (node != null) {
            for (String dependency : safeDependencies(node)) {
                if (nodesById.containsKey(dependency)) {
                    detectCycle(dependency, nodesById, visiting, visited, reported, errors);
                }
            }
        }

        visiting.remove(nodeId);
        visited.add(nodeId);
    }

    private void validateInputContract(
            String nodeId,
            ComputableGraph.Node node,
            AgentDefinition definition,
            AgentContext workflowContext,
            List<String> errors
    ) {
        AgentContract contract = definition.contract();
        if (contract == null || contract.inputSchema() == null || contract.inputSchema().isEmpty()) {
            return;
        }

        Map<String, Object> candidateInput = new LinkedHashMap<>(workflowContext.payload());
        candidateInput.putAll(safeArguments(node));

        List<String> schemaErrors = new ArrayList<>();
        validateObject(candidateInput, contract.inputSchema(), "$", schemaErrors);
        for (String schemaError : schemaErrors) {
            errors.add("Node '" + nodeId + "' input contract '" + contract.contractId() + "' violation: " + schemaError);
        }
    }

    private void validateOutputReferences(
            String nodeId,
            ComputableGraph.Node node,
            Map<String, Integer> nodePositions,
            List<String> errors
    ) {
        Set<String> declaredDependencies = new LinkedHashSet<>(safeDependencies(node));
        safeArguments(node).forEach((field, value) -> validateOutputReferenceValue(
                nodeId,
                field,
                value,
                declaredDependencies,
                nodePositions,
                errors
        ));
    }

    private void validateOutputReferenceValue(
            String nodeId,
            String path,
            Object value,
            Set<String> declaredDependencies,
            Map<String, Integer> nodePositions,
            List<String> errors
    ) {
        if (WorkflowOutputReferenceResolver.isOutputReference(value)) {
            String referencedStepId = WorkflowOutputReferenceResolver.referencedStepId(value);
            if (referencedStepId == null) {
                errors.add("Node '" + nodeId + "' argument '" + path + "' has invalid workflow output reference.");
                return;
            }
            if (!nodePositions.containsKey(referencedStepId)) {
                errors.add("Node '" + nodeId + "' argument '" + path + "' references missing step '" + referencedStepId + "'.");
                return;
            }
            if (!declaredDependencies.contains(referencedStepId)) {
                errors.add("Node '" + nodeId + "' argument '" + path + "' references step '" + referencedStepId
                        + "' but does not declare it as dependency.");
            }
            return;
        }
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, nestedValue) -> validateOutputReferenceValue(
                    nodeId,
                    path + "." + key,
                    nestedValue,
                    declaredDependencies,
                    nodePositions,
                    errors
            ));
        }
        if (value instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) {
                validateOutputReferenceValue(nodeId, path + "[" + i + "]", list.get(i), declaredDependencies, nodePositions, errors);
            }
        }
    }

    private AgentContext stepContext(AgentContext workflowContext, ComputableGraph.Node node) {
        Map<String, Object> payload = new LinkedHashMap<>(workflowContext.payload());
        payload.putAll(safeArguments(node));
        return new AgentContext(payload);
    }

    @SuppressWarnings("unchecked")
    private void validateObject(Object rawValue, Map<String, Object> schema, String path, List<String> errors) {
        if (!(rawValue instanceof Map<?, ?> rawMap)) {
            errors.add(path + " must be object");
            return;
        }
        Map<String, Object> value = (Map<String, Object>) rawMap;

        Object rawRequired = schema.get("required");
        if (rawRequired instanceof List<?> required) {
            for (Object rawField : required) {
                String field = String.valueOf(rawField);
                if (!value.containsKey(field) || value.get(field) == null) {
                    errors.add(path + "." + field + " is required");
                }
            }
        }

        Object rawProperties = schema.get("properties");
        if (!(rawProperties instanceof Map<?, ?> properties)) {
            return;
        }
        properties.forEach((rawField, rawPropertySchema) -> {
            String field = String.valueOf(rawField);
            if (!value.containsKey(field) || !(rawPropertySchema instanceof Map<?, ?> propertySchema)) {
                return;
            }
            validateValue(value.get(field), (Map<String, Object>) propertySchema, path + "." + field, errors);
        });
    }

    @SuppressWarnings("unchecked")
    private void validateValue(Object value, Map<String, Object> schema, String path, List<String> errors) {
        if (WorkflowOutputReferenceResolver.isOutputReference(value)) {
            return;
        }

        Object rawType = schema.get("type");
        if (rawType instanceof String type && !matchesType(value, type)) {
            errors.add(path + " must be " + type);
            return;
        }

        Object rawEnum = schema.get("enum");
        if (rawEnum instanceof List<?> allowedValues
                && !allowedValues.contains(value)
                && !allowedValues.contains(String.valueOf(value))) {
            errors.add(path + " must be one of " + allowedValues);
        }

        if (value instanceof Map<?, ?> && "object".equals(rawType)) {
            validateObject(value, schema, path, errors);
        }
        if (value instanceof List<?> list && "array".equals(rawType)) {
            Object rawItems = schema.get("items");
            if (rawItems instanceof Map<?, ?> itemSchema) {
                for (int i = 0; i < list.size(); i++) {
                    validateValue(list.get(i), (Map<String, Object>) itemSchema, path + "[" + i + "]", errors);
                }
            }
        }
    }

    private boolean matchesType(Object value, String type) {
        return switch (type) {
            case "object" -> value instanceof Map<?, ?>;
            case "array" -> value instanceof List<?>;
            case "string" -> value instanceof String;
            case "boolean" -> value instanceof Boolean;
            case "integer" -> value instanceof Integer || value instanceof Long || value instanceof Short;
            case "number" -> value instanceof Number;
            default -> true;
        };
    }

    private Map<String, Object> safeArguments(ComputableGraph.Node node) {
        return node.arguments() == null ? Map.of() : node.arguments();
    }

    private List<String> safeDependencies(ComputableGraph.Node node) {
        return node.dependencies() == null ? List.of() : node.dependencies();
    }

    private Map<String, Object> toStringObjectMap(Map<?, ?> rawMap) {
        Map<String, Object> converted = new LinkedHashMap<>();
        rawMap.forEach((key, value) -> converted.put(String.valueOf(key), value));
        return converted;
    }

    private String displayNodeId(ComputableGraph.Node node, int index) {
        String id = trimToNull(node.id());
        return id == null ? "#" + index : id;
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
