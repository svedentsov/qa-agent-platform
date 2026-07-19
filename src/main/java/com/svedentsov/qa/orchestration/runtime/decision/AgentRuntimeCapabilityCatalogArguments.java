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
        String tag,
        String domain,
        String scope,
        int limit
) {

    public static AgentRuntimeCapabilityCatalogArguments from(AgentRuntimeDecision decision) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        return new AgentRuntimeCapabilityCatalogArguments(
                arguments.firstTextByKeys("query", "q"),
                arguments.firstTextByKeys("type", "capabilityType"),
                arguments.firstTextByKeys("tag", "category"),
                arguments.firstTextByKeys("domain", "capabilityDomain"),
                arguments.firstTextByKeys("scope", "capabilityScope"),
                normalizedLimit(arguments.values().get("limit"))
        );
    }

    private static int normalizedLimit(Object raw) {
        if (raw instanceof Number number) {
            return Math.max(1, Math.min(number.intValue(), 10));
        }
        if (raw != null) {
            try {
                return Math.max(1, Math.min(Integer.parseInt(raw.toString().trim()), 10));
            } catch (NumberFormatException ignored) {
                // Use the deterministic default below.
            }
        }
        return 10;
    }
}
