package com.svedentsov.qa.agenttesting.agent.tools;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingCapability;
import com.svedentsov.qa.agenttesting.domain.model.AgentTestingDomain;
import com.svedentsov.qa.agenttesting.domain.model.AiAgentTestingLevel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Component
public class AiAgentTestingToolRegistry {

    private final Map<String, AiAgentTestingTool<?, ?>> tools = new ConcurrentHashMap<>();

    public AiAgentTestingToolRegistry(java.util.List<AiAgentTestingTool<?, ?>> discoveredTools) {
        if (discoveredTools != null) {
            discoveredTools.forEach(this::register);
        }
        log.info("Реестр инструментов тестирования AI-агентов инициализирован: {} инструментов", tools.size());
    }

    public AiAgentTestingToolRegistry register(AiAgentTestingTool<?, ?> tool) {
        if (tool == null || tool.getName() == null || tool.getName().isBlank()) {
            log.warn("Попытка зарегистрировать инструмент тестирования AI-агентов с пустым именем");
            return this;
        }

        if (tools.containsKey(tool.getName())) {
            log.warn("Инструмент '{}' уже зарегистрирован в реестре тестирования AI-агентов, заменяем", tool.getName());
        }
        tools.put(tool.getName(), tool);
        return this;
    }

    public AiAgentTestingTool<?, ?> find(String name) {
        return tools.get(name);
    }

    public AiAgentTestingTool<?, ?> getTool(String name) {
        AiAgentTestingTool<?, ?> tool = tools.get(name);
        if (tool == null && name != null) {
            log.warn("Запрошенный инструмент '{}' не найден", name);
        }
        return tool;
    }

    public Set<String> getToolNames() {
        return Collections.unmodifiableSet(tools.keySet());
    }

    public Map<String, AiAgentTestingTool<?, ?>> getTools(Set<String> names) {
        if (names == null || names.isEmpty()) {
            return Map.of();
        }
        return names.stream()
                .filter(tools::containsKey)
                .collect(Collectors.toMap(name -> name, tools::get));
    }

    public boolean allToolsAvailable(Set<String> requiredTools) {
        return requiredTools == null || requiredTools.stream().allMatch(this::hasTool);
    }

    public boolean hasTool(String name) {
        return tools.containsKey(name);
    }

    public java.util.Collection<AiAgentTestingTool<?, ?>> all() {
        return tools.values();
    }

    public java.util.List<String> names() {
        return tools.keySet().stream().sorted().toList();
    }

    public java.util.List<AiAgentTestingCapability> capabilities() {
        return tools.values().stream()
                .map(tool -> new AiAgentTestingCapability(
                        tool.getName(),
                        tool.getDescription(),
                        AiAgentTestingLevel.L2_TOOL,
                        AgentTestingDomain.QUALITY_GATE,
                        tool.getSignals()
                ))
                .sorted(java.util.Comparator.comparing(AiAgentTestingCapability::name))
                .toList();
    }
}
