package com.svedentsov.rag.tms.agent.tools;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Реестр инструментов (Tools) для AI-агентов.
 * <p>
 * Предоставляет:
 * - Централизованную регистрацию инструментов
 * - Поиск инструментов по имени
 * - Получение набора инструментов по списку имён
 * - Автоматическое внедрение через Spring
 */
@Slf4j
@Component
public class AgentToolRegistry {

    private final Map<String, AgentTool<?, ?>> tools = new ConcurrentHashMap<>();

    /**
     * Регистрирует инструмент в реестре.
     *
     * @param tool инструмент для регистрации
     * @return этот реестр для цепочки вызовов
     */
    public AgentToolRegistry register(AgentTool<?, ?> tool) {
        String name = tool.getName();
        if (tools.containsKey(name)) {
            log.warn("Tool '{}' already registered, replacing", name);
        }
        tools.put(name, tool);
        log.debug("Registered tool: {}", name);
        return this;
    }

    /**
     * Получает инструмент по имени.
     *
     * @param name имя инструмента
     * @return инструмент или null если не найден
     */
    public AgentTool<?, ?> getTool(String name) {
        return tools.get(name);
    }

    /**
     * Получает набор инструментов по списку имён.
     *
     * @param names список имён инструментов
     * @return карта имя -> инструмент (только найденные)
     */
    public Map<String, AgentTool<?, ?>> getTools(Set<String> names) {
        Map<String, AgentTool<?, ?>> result = new HashMap<>();
        for (String name : names) {
            AgentTool<?, ?> tool = tools.get(name);
            if (tool != null) {
                result.put(name, tool);
            } else {
                log.warn("Requested tool not found: {}", name);
            }
        }
        return result;
    }

    /**
     * Проверяет, зарегистрирован ли инструмент.
     *
     * @param name имя инструмента
     * @return true если инструмент зарегистрирован
     */
    public boolean hasTool(String name) {
        return tools.containsKey(name);
    }

    /**
     * Возвращает имена всех зарегистрированных инструментов.
     */
    public Set<String> getToolNames() {
        return Collections.unmodifiableSet(tools.keySet());
    }
}
