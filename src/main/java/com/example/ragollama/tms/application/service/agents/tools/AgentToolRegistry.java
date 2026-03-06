package com.example.ragollama.tms.application.service.agents.tools;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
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
     * Регистрирует несколько инструментов.
     *
     * @param toolList список инструментов
     * @return этот реестр
     */
    public AgentToolRegistry registerAll(List<AgentTool<?, ?>> toolList) {
        toolList.forEach(this::register);
        return this;
    }

    /**
     * Регистрирует несколько инструментов.
     *
     * @param toolArray массив инструментов
     * @return этот реестр
     */
    public AgentToolRegistry registerAll(AgentTool<?, ?>... toolArray) {
        Arrays.stream(toolArray).forEach(this::register);
        return this;
    }

    /**
     * Отменяет регистрацию инструмента.
     *
     * @param name имя инструмента
     * @return удалённый инструмент или null
     */
    public AgentTool<?, ?> unregister(String name) {
        AgentTool<?, ?> removed = tools.remove(name);
        if (removed != null) {
            log.debug("Unregistered tool: {}", name);
        }
        return removed;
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
     * Получает инструмент по имени с приведением типа.
     *
     * @param name имя инструмента
     * @param type ожидаемый тип инструмента
     * @return инструмент
     * @throws IllegalArgumentException если инструмент не найден или тип не совпадает
     */
    @SuppressWarnings("unchecked")
    public <T extends AgentTool<?, ?>> T getTool(String name, Class<T> type) {
        AgentTool<?, ?> tool = tools.get(name);
        if (tool == null) {
            throw new IllegalArgumentException("Tool not found: " + name);
        }
        if (!type.isInstance(tool)) {
            throw new IllegalArgumentException(
                    "Tool '%s' is not of expected type. Expected: %s, Actual: %s"
                            .formatted(name, type.getName(), tool.getClass().getName()));
        }
        return (T) tool;
    }

    /**
     * Получает инструмент по имени или выбрасывает исключение.
     *
     * @param name имя инструмента
     * @return инструмент
     * @throws IllegalArgumentException если инструмент не найден
     */
    public AgentTool<?, ?> getToolOrThrow(String name) {
        AgentTool<?, ?> tool = tools.get(name);
        if (tool == null) {
            throw new IllegalArgumentException("Tool not found: " + name);
        }
        return tool;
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
     * Получает все зарегистрированные инструменты.
     *
     * @return карта всех инструментов
     */
    public Map<String, AgentTool<?, ?>> getAllTools() {
        return Collections.unmodifiableMap(tools);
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
     * Возвращает количество зарегистрированных инструментов.
     */
    public int size() {
        return tools.size();
    }

    /**
     * Возвращает имена всех зарегистрированных инструментов.
     */
    public Set<String> getToolNames() {
        return Collections.unmodifiableSet(tools.keySet());
    }

    /**
     * Возвращает информацию о всех инструментах.
     */
    public List<ToolInfo> getToolInfoList() {
        return tools.values().stream()
                .map(tool -> new ToolInfo(tool.getName(), tool.getDescription()))
                .sorted(Comparator.comparing(ToolInfo::name))
                .toList();
    }

    /**
     * Очищает реестр (полезно для тестов).
     */
    public void clear() {
        tools.clear();
        log.debug("Tool registry cleared");
    }

    /**
     * Информация об инструменте.
     */
    public record ToolInfo(String name, String description) {
    }
}