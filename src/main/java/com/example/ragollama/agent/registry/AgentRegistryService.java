package com.example.ragollama.agent.registry;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.registry.model.AgentDefinition;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.support.AopUtils;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentRegistryService {

    private final Map<String, QaAgent> agentMap = new ConcurrentHashMap<>();
    private final Map<String, AgentDefinition> definitionMap = new ConcurrentHashMap<>();

    public void register(QaAgent agent) {
        Objects.requireNonNull(agent, "Agent bean must not be null");
        AgentDefinition definition = createDefinition(agent);
        String name = definition.name();

        if (agentMap.containsKey(name)) {
            log.warn("Overwriting existing agent registration: {}", name);
        }

        agentMap.put(name, agent);
        definitionMap.put(name, definition);
        log.info("Registered agent: {} [{}]", name, definition.level());
    }

    public Optional<QaAgent> getAgent(String agentName) {
        return Optional.ofNullable(agentMap.get(agentName));
    }

    public Collection<AgentDefinition> getAllAgents() {
        return definitionMap.values().stream()
                .sorted(Comparator.comparing(AgentDefinition::name))
                .collect(Collectors.toList());
    }

    public Map<String, AgentDefinition> getDefinitionMap() {
        return Map.copyOf(definitionMap);
    }

    private AgentDefinition createDefinition(QaAgent agent) {
        Class<?> targetClass = AopUtils.getTargetClass(agent);
        AgentMetadata metadata = targetClass.getAnnotation(AgentMetadata.class);
        AgentLevel level = (metadata != null) ? metadata.level() : AgentLevel.L2;

        return new AgentDefinition(
                agent.getName(),
                agent.getDescription(),
                targetClass.getName(),
                level
        );
    }
}
