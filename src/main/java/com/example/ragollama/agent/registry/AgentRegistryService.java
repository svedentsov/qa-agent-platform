package com.example.ragollama.agent.registry;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.registry.model.AgentDefinition;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.support.AopUtils;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentRegistryService {

    private final Map<String, QaAgent> agentMap = new ConcurrentHashMap<>();
    private final Map<String, AgentDefinition> definitionMap = new ConcurrentHashMap<>();

    public void register(QaAgent agentBean) {
        Class<?> targetClass = AopUtils.getTargetClass(agentBean);
        AgentMetadata metadata = targetClass.getAnnotation(AgentMetadata.class);
        AgentLevel level = (metadata != null) ? metadata.level() : AgentLevel.L2;
        AgentDefinition definition = new AgentDefinition(agentBean.getName(), agentBean.getDescription(), targetClass.getName(), level);
        if (agentMap.containsKey(definition.name())) {
            log.warn("Перерегистрация агента с именем '{}'. Старая реализация: {}, новая: {}",
                    definition.name(), agentMap.get(definition.name()).getClass().getName(), agentBean.getClass().getName());
        }
        agentMap.put(definition.name(), agentBean);
        definitionMap.put(definition.name(), definition);
        log.info("Агент зарегистрирован: {}", definition.name());
    }

    public Optional<QaAgent> getAgent(String agentName) {
        return Optional.ofNullable(agentMap.get(agentName));
    }

    public Collection<AgentDefinition> getAllAgents() {
        return Collections.unmodifiableCollection(definitionMap.values());
    }

    public Map<String, AgentDefinition> getDefinitionMap() {
        return Collections.unmodifiableMap(definitionMap);
    }
}
