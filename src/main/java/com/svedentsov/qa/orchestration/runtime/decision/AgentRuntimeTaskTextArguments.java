package com.svedentsov.qa.orchestration.runtime.decision;

/**
 * Нормализованные текстовые аргументы действий агентской среды с задачей.
 *
 * <p>Planner и явные команды исторически используют несколько совместимых
 * ключей: {@code subtask}, {@code task}, {@code query}. Этот record удерживает
 * сырой доступ к {@code Map} на границе {@link AgentRuntimeDecision#arguments()}, а
 * вызывающие классы выбирают порядок резервных переходов под свой сценарий.</p>
 */
public record AgentRuntimeTaskTextArguments(
        String subtask,
        String task,
        String query
) {

    public static AgentRuntimeTaskTextArguments from(AgentRuntimeDecision decision) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        return new AgentRuntimeTaskTextArguments(
                arguments.stringValue("subtask"),
                arguments.stringValue("task"),
                arguments.stringValue("query")
        );
    }

    public String taskOrQuery(String fallback, String defaultValue) {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(task, query, fallback, defaultValue);
    }

    public String subtaskTaskOrQuery(String fallback, String defaultValue) {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(subtask, task, query, fallback, defaultValue);
    }

    public String queryOrSubtask(String fallback) {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(query, subtask, fallback);
    }
}
