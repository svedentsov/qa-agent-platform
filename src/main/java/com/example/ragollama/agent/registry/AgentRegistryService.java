package com.example.ragollama.agent.registry;

import com.example.ragollama.agent.AgentCategory;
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
        log.info("Registered agent: {} [{}] category={}", name, definition.level(), definition.category());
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

    /**
     * Получить всех агентов определенной категории.
     */
    public List<AgentDefinition> getAgentsByCategory(AgentCategory category) {
        return definitionMap.values().stream()
                .filter(def -> def.category() == category)
                .sorted(Comparator.comparing(AgentDefinition::name))
                .collect(Collectors.toList());
    }

    /**
     * Получить все уникальные категории агентов.
     */
    public Set<AgentCategory> getUsedCategories() {
        return definitionMap.values().stream()
                .map(AgentDefinition::category)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(AgentCategory.class)));
    }

    /**
     * Получить количество агентов по категориям.
     */
    public Map<AgentCategory, Long> getAgentCountByCategory() {
        return definitionMap.values().stream()
                .collect(Collectors.groupingBy(
                        def -> def.category() != null ? def.category() : AgentCategory.ANALYTICS,
                        Collectors.counting()
                ));
    }

    private AgentDefinition createDefinition(QaAgent agent) {
        Class<?> targetClass = AopUtils.getTargetClass(agent);
        AgentMetadata metadata = targetClass.getAnnotation(AgentMetadata.class);
        
        AgentLevel level = (metadata != null) ? metadata.level() : AgentLevel.L2;
        AgentCategory category = (metadata != null) ? metadata.category() : AgentCategory.ANALYTICS;
        List<String> tags = (metadata != null) ? Arrays.asList(metadata.tags()) : List.of();
        boolean requiresApproval = agent.requiresApproval();

        return new AgentDefinition(
                agent.getName(),
                agent.getDescription(),
                targetClass.getName(),
                level,
                category,
                tags,
                requiresApproval,
                null,  // lastRunAt - will be populated from history
                null,  // createdAt
                null   // updatedAt
        );
    }
}
