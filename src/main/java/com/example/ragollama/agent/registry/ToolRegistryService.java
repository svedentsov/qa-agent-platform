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

/**
 * Специализированный сервис, предоставляющий доступ ТОЛЬКО к агентам-инструментам (L2/L3).
 * <p>
 * Является фасадом над {@link AgentRegistryService} и служит защитным слоем,
 * гарантируя, что динамические планировщики могут выбирать только из пула
 * безопасных, атомарных инструментов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ToolRegistryService {

    private final AgentRegistryService agentRegistryService;
    private final ObjectMapper objectMapper;

    private static final Set<AgentLevel> TOOL_LEVELS = Set.of(AgentLevel.L2, AgentLevel.L3);

    /**
     * Находит агент-инструмент по имени.
     *
     * @param agentName Имя агента.
     * @return {@link Optional} с агентом, если он является инструментом.
     */
    public Optional<QaAgent> getAgent(String agentName) {
        return agentRegistryService.getAgent(agentName)
                .filter(ToolAgent.class::isInstance);
    }

    /**
     * Форматирует описания всех зарегистрированных агентов-инструментов (L2/L3) в JSON.
     *
     * @return JSON-строка с описаниями.
     */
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
