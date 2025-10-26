package com.example.ragollama.agent.registry;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.registry.model.AgentDefinition;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Динамический реестр для ВСЕХ агентов в системе (L2-L6).
 * <p>
 * Является единым источником правды о всех зарегистрированных агентах,
 * предоставляя унифицированный доступ для UI и оркестратора.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentRegistryService {

    private final AgentLoaderService agentLoaderService;
    private final ObjectMapper objectMapper;

    private final Map<String, QaAgent> agentMap = new ConcurrentHashMap<>();
    private final Map<String, AgentDefinition> definitionMap = new ConcurrentHashMap<>();

    /**
     * Регистрирует новый агент на основе его бина.
     *
     * @param agentBean Бин агента.
     */
    public void register(QaAgent agentBean) {
        AgentMetadata metadata = agentBean.getClass().getAnnotation(AgentMetadata.class);
        AgentLevel level = (metadata != null) ? metadata.level() : AgentLevel.L2; // L2 по умолчанию

        AgentDefinition definition = new AgentDefinition(
                agentBean.getName(),
                agentBean.getDescription(),
                agentBean.getClass().getName(),
                level
        );
        register(definition, agentBean);
    }

    /**
     * Регистрирует новый агент на основе его определения.
     *
     * @param definition DTO с описанием агента.
     */
    public void register(AgentDefinition definition) {
        QaAgent agentInstance = agentLoaderService.loadAgent(definition);
        register(definition, agentInstance);
    }

    private void register(AgentDefinition definition, QaAgent agentInstance) {
        if (agentMap.containsKey(definition.name())) {
            log.warn("Перерегистрация агента с именем '{}'. Старая реализация: {}, новая: {}",
                    definition.name(), agentMap.get(definition.name()).getClass().getName(), agentInstance.getClass().getName());
        }
        agentMap.put(definition.name(), agentInstance);
        definitionMap.put(definition.name(), definition);
        log.info("Агент '{}' (Уровень: {}) успешно зарегистрирован.", definition.name(), definition.level());
    }

    /**
     * Удаляет агент из реестра.
     *
     * @param agentName Имя агента.
     */
    public void unregister(String agentName) {
        agentMap.remove(agentName);
        definitionMap.remove(agentName);
        log.info("Агент '{}' успешно удален из реестра.", agentName);
    }

    /**
     * Находит агента по имени.
     *
     * @param agentName Имя агента.
     * @return {@link Optional} с агентом.
     */
    public Optional<QaAgent> getAgent(String agentName) {
        return Optional.ofNullable(agentMap.get(agentName));
    }

    /**
     * Возвращает список определений всех зарегистрированных агентов.
     *
     * @return Коллекция определений агентов.
     */
    public Collection<AgentDefinition> getAllAgents() {
        return definitionMap.values();
    }

    /**
     * Возвращает все определения агентов.
     *
     * @return Карта определений агентов.
     */
    public Map<String, AgentDefinition> getDefinitionMap() {
        return Collections.unmodifiableMap(definitionMap);
    }
}
