package com.svedentsov.qa.agent.registry;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.registry.model.AgentContract;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ToolRegistryService {

    private final AgentRegistryService agentRegistryService;
    private final ObjectMapper objectMapper;

    private static final Set<AgentLevel> TOOL_LEVELS = Set.of(AgentLevel.L2, AgentLevel.L3);

    public Optional<QaAgent> getAgent(String agentName) {
        return agentRegistryService.getAgent(agentName)
                .filter(ToolAgent.class::isInstance);
    }

    public List<Map<String, Object>> getToolDescriptors() {
        return agentRegistryService.getDefinitionMap().values().stream()
                .filter(def -> TOOL_LEVELS.contains(def.level()))
                .map(this::plannerDescriptor)
                .collect(Collectors.toList());
    }

    public String getToolDescriptionsAsJson() {
        List<Map<String, Object>> toolDescriptions = getToolDescriptors();
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(toolDescriptions);
        } catch (JsonProcessingException e) {
            log.error("Не удалось сериализовать описания инструментов в JSON", e);
            return "[]";
        }
    }

    private Map<String, Object> plannerDescriptor(AgentDefinition definition) {
        Map<String, Object> descriptor = new LinkedHashMap<>();
        descriptor.put("name", definition.name());
        descriptor.put("description", definition.description());
        descriptor.put("level", definition.level().name());
        descriptor.put("category", definition.category() == null ? null : definition.category().name());
        descriptor.put("tags", definition.tags());
        descriptor.put("contract", compactContract(definition.contract()));
        descriptor.put("policy", compactPolicy(definition));
        return descriptor;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> compactContract(AgentContract contract) {
        if (contract == null || contract.inputSchema() == null) {
            return Map.of();
        }

        Map<String, Object> compact = new LinkedHashMap<>();
        compact.put("contractId", contract.contractId());
        // Runtime preflight and provider-native tool schemas need the exact
        // contract, not only a display-oriented list of field names.
        compact.put("inputSchema", contract.inputSchema());
        Object rawRequired = contract.inputSchema().get("required");
        compact.put("requiredFields", rawRequired instanceof List<?> required ? required : List.of());

        Object rawProperties = contract.inputSchema().get("properties");
        if (rawProperties instanceof Map<?, ?> properties) {
            Map<String, Object> fields = new LinkedHashMap<>();
            properties.forEach((field, schema) -> {
                Map<String, Object> fieldDescriptor = new LinkedHashMap<>();
                if (schema instanceof Map<?, ?> schemaMap) {
                    if (schemaMap.containsKey("type")) {
                        fieldDescriptor.put("type", schemaMap.get("type"));
                    }
                    if (schemaMap.containsKey("enum")) {
                        fieldDescriptor.put("enum", schemaMap.get("enum"));
                    }
                    if (schemaMap.containsKey("description")) {
                        fieldDescriptor.put("description", schemaMap.get("description"));
                    }
                }
                fields.put(String.valueOf(field), fieldDescriptor);
            });
            compact.put("fields", fields);
        }
        return compact;
    }

    private Map<String, Object> compactPolicy(AgentDefinition definition) {
        AgentPolicy policy = definition.policy();
        Map<String, Object> compact = new LinkedHashMap<>();
        compact.put("riskLevel", policy.riskLevel());
        compact.put("requiresApproval", definition.requiresApproval() || policy.requiresApproval());
        compact.put("permissions", policy.permissions());
        compact.put("readScopes", policy.readScopes());
        compact.put("writeScopes", policy.writeScopes());
        compact.put("externalIntegrations", policy.externalIntegrations());
        return compact;
    }
}
