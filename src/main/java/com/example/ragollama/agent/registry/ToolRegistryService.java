package com.example.ragollama.agent.registry;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.registry.model.AgentDefinition;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Динамический реестр для агентов-инструментов (L2/L3).
 * <p>
 * Хранит в памяти карту зарегистрированных агентов и их определений,
 * предоставляя их динамическому планировщику.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ToolRegistryService {

    private final AgentLoaderService agentLoaderService;
    private final ObjectMapper objectMapper;

    private final Map<String, QaAgent> agentMap = new ConcurrentHashMap<>();
    private final Map<String, AgentDefinition> definitionMap = new ConcurrentHashMap<>();
    private static final Set<AgentLevel> TOOL_LEVELS = Set.of(AgentLevel.L2, AgentLevel.L3);

    /**
     * Регистрирует новый агент на основе его бина.
     *
     * @param agentBean Бин агента.
     */
    public void register(ToolAgent agentBean) {
        AgentMetadata metadata = agentBean.getClass().getAnnotation(AgentMetadata.class);
        AgentLevel level = (metadata != null) ? metadata.level() : AgentLevel.L2; // L2 по умолчанию

        AgentDefinition definition = new AgentDefinition(
                agentBean.getName(),
                agentBean.getDescription(),
                agentBean.getClass().getName(),
                level
        );
        // Регистрируем только агентов уровня L2 и L3 как "инструменты"
        if (TOOL_LEVELS.contains(level)) {
            register(definition, agentBean);
        } else {
            log.debug("Агент '{}' уровня {} не является инструментом и не будет зарегистрирован в ToolRegistry.",
                    definition.name(), definition.level());
        }
    }

    /**
     * Регистрирует новый агент на основе его определения.
     *
     * @param definition DTO с описанием агента.
     */
    public void register(AgentDefinition definition) {
        if (TOOL_LEVELS.contains(definition.level())) {
            ToolAgent agentInstance = agentLoaderService.loadAgent(definition);
            register(definition, agentInstance);
        } else {
            log.warn("Попытка зарегистрировать агент '{}' уровня {}, который не является инструментом (L2/L3). Регистрация отклонена.",
                    definition.name(), definition.level());
        }
    }

    private void register(AgentDefinition definition, ToolAgent agentInstance) {
        agentMap.put(definition.name(), agentInstance);
        definitionMap.put(definition.name(), definition);
        log.info("Инструмент '{}' (Уровень: {}) успешно зарегистрирован.", definition.name(), definition.level());
    }

    /**
     * Удаляет агент из реестра.
     *
     * @param agentName Имя агента.
     */
    public void unregister(String agentName) {
        agentMap.remove(agentName);
        definitionMap.remove(agentName);
        log.info("Инструмент '{}' успешно удален из реестра.", agentName);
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
     * Возвращает список определений всех зарегистрированных агентов-инструментов.
     */
    public Collection<AgentDefinition> getAllAgents() {
        return definitionMap.values();
    }

    /**
     * Форматирует описания всех зарегистрированных агентов-инструментов в JSON.
     */
    public String getToolDescriptionsAsJson() {
        List<Map<String, String>> toolDescriptions = definitionMap.values().stream()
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
