package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.registry.model.AgentContract;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class AgentOutputContractValidator {

    public AgentResult validate(AgentResult result, AgentDefinition definition) {
        if (result == null || definition == null || definition.contract() == null) {
            return result;
        }

        AgentContract contract = definition.contract();
        Map<String, Object> outputSchema = contract.outputSchema();
        if (outputSchema == null || outputSchema.isEmpty()) {
            return result;
        }

        Map<String, Object> output = Map.of(
                "agentName", result.agentName() == null ? "" : result.agentName(),
                "status", result.status() == null ? "" : result.status().name(),
                "summary", result.summary() == null ? "" : result.summary(),
                "details", result.details() == null ? Map.of() : result.details()
        );
        List<String> errors = new ArrayList<>();
        validateObject(output, outputSchema, "$", errors);
        if (errors.isEmpty()) {
            return result;
        }

        return new AgentResult(
                result.agentName(),
                AgentResult.Status.FAILURE,
                "Agent output contract violation: " + String.join("; ", errors),
                Map.of(
                        "contractId", contract.contractId(),
                        "schemaVersion", contract.schemaVersion(),
                        "errors", errors,
                        "originalStatus", result.status() == null ? "UNKNOWN" : result.status().name()
                )
        );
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
        Object rawType = schema.get("type");
        if (rawType instanceof String type && !matchesType(value, type)) {
            errors.add(path + " must be " + type);
            return;
        }

        Object rawEnum = schema.get("enum");
        if (rawEnum instanceof List<?> allowedValues && !allowedValues.contains(String.valueOf(value))) {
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
}
