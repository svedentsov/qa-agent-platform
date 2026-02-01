package com.example.ragollama.agent.registry;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.ToolAgent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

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

    public String getToolDescriptionsAsJson() {
        List<Map<String, String>> toolDescriptions = agentRegistryService.getDefinitionMap().values().stream()
                .filter(def -> TOOL_LEVELS.contains(def.level()))
                .map(def -> Map.of("name", def.name(), "description", def.description()))
                .collect(Collectors.toList());
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(toolDescriptions);
        } catch (JsonProcessingException e) {
            log.error("Не удалось сериализовать описания инструментов в JSON", e);
            return "[]";
        }
    }
}
