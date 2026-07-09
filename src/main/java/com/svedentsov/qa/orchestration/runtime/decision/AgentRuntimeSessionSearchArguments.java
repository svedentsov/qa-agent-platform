package com.svedentsov.qa.orchestration.runtime.decision;

/**
 * Нормализованные аргументы действия агентской среды {@code SESSION_SEARCH}.
 *
 * <p>Planner и явные команды поддерживают совместимые alias-ключи
 * {@code query/q/text} и {@code role/type}. Этот record удерживает сырой доступ к {@code Map}
 * на границе {@link AgentRuntimeDecision#arguments()}, чтобы исполнитель работал с
 * готовыми значениями поиска.</p>
 */
public record AgentRuntimeSessionSearchArguments(
        String query,
        String role,
        int limit
) {

    private static final int DEFAULT_LIMIT = 5;
    private static final int MIN_LIMIT = 1;
    private static final int MAX_LIMIT = 10;

    public static AgentRuntimeSessionSearchArguments from(AgentRuntimeDecision decision, String fallbackQuery) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        return new AgentRuntimeSessionSearchArguments(
                AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                        arguments.value("query"),
                        arguments.value("q"),
                        arguments.value("text"),
                        fallbackQuery
                ),
                AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(arguments.value("role"), arguments.value("type")),
                arguments.boundedIntegerValue("limit", DEFAULT_LIMIT, MIN_LIMIT, MAX_LIMIT)
        );
    }
}
