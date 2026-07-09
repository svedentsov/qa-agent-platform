package com.svedentsov.qa.orchestration.runtime.decision;

/**
 * Нормализованные аргументы чтения каталога возможностей.
 *
 * <p>Planner может прислать несколько совместимых имен одного поля (`query`/`q`,
 * {@code type/capabilityType}, {@code tag/category}). Эта запись удерживает ключи-псевдонимы
 * на границе {@code AgentRuntimeDecision.arguments()}, чтобы исполнитель работал с
 * явными значениями, а не с сырым доступом к {@code Map}.</p>
 */
public record AgentRuntimeCapabilityCatalogArguments(
        String query,
        String type,
        String tag
) {

    public static AgentRuntimeCapabilityCatalogArguments from(AgentRuntimeDecision decision) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        return new AgentRuntimeCapabilityCatalogArguments(
                arguments.firstTextByKeys("query", "q"),
                arguments.firstTextByKeys("type", "capabilityType"),
                arguments.firstTextByKeys("tag", "category")
        );
    }
}
