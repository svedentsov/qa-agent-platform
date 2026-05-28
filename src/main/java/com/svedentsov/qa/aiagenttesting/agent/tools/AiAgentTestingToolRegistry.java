package com.svedentsov.qa.aiagenttesting.agent.tools;

import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingCapability;
import com.svedentsov.qa.aiagenttesting.domain.model.AgentTestingDomain;
import com.svedentsov.qa.aiagenttesting.domain.model.AiAgentTestingLevel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Component
public class AiAgentTestingToolRegistry {

    private final Map<String, AiAgentTestingTool<?, ?>> tools = new ConcurrentHashMap<>();

    public AiAgentTestingToolRegistry(List<AiAgentTestingTool<?, ?>> discoveredTools) {
        discoveredTools.forEach(this::register);
        log.info("AI Agent Testing tool registry initialized with {} tools", tools.size());
    }

    public void register(AiAgentTestingTool<?, ?> tool) {
        tools.put(tool.getName(), tool);
    }

    public Optional<AiAgentTestingTool<?, ?>> find(String name) {
        return Optional.ofNullable(tools.get(name));
    }

    public boolean hasTool(String name) {
        return tools.containsKey(name);
    }

    public Map<String, AiAgentTestingTool<?, ?>> getTools(Set<String> names) {
        return names.stream()
                .filter(tools::containsKey)
                .collect(Collectors.toMap(name -> name, tools::get));
    }

    public Collection<AiAgentTestingTool<?, ?>> all() {
        return tools.values();
    }

    public List<AiAgentTestingCapability> capabilities() {
        return tools.values().stream()
                .map(tool -> new AiAgentTestingCapability(
                        tool.getName(),
                        tool.getDescription(),
                        AiAgentTestingLevel.L2_TOOL,
                        AgentTestingDomain.QUALITY_GATE,
                        tool.getSignals()
                ))
                .sorted(Comparator.comparing(AiAgentTestingCapability::name))
                .toList();
    }
}
