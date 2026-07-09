package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.*;
import java.util.Map;

/**
 * Читатель метаданных использования из уже сериализованного элемента трассы.
 *
 * <p>Это JSON-подобная граница: трасса приходит как {@code Map}, поэтому парсинг ключей локализован здесь,
 * а основной loop работает с готовой доменной моделью {@link AgentRuntimeProviderUsage}.</p>
 */
final class AgentRuntimeProviderUsageTraceReader {

    private static final String DETAILS = "details";
    private static final String PROVIDER_USAGE = "providerUsage";
    private static final String PROMPT_TOKENS = "promptTokens";
    private static final String COMPLETION_TOKENS = "completionTokens";
    private static final String SOURCE = "source";
    private static final String DEFAULT_SOURCE = "trace";

    private AgentRuntimeProviderUsageTraceReader() {
    }

    static AgentRuntimeProviderUsage fromTraceItem(Map<String, Object> item) {
        if (item == null) {
            return null;
        }
        Object detailsRaw = item.get(DETAILS);
        if (!(detailsRaw instanceof Map<?, ?> details)) {
            return null;
        }
        Object usageRaw = details.get(PROVIDER_USAGE);
        if (!(usageRaw instanceof Map<?, ?> usage)) {
            return null;
        }
        return new AgentRuntimeProviderUsage(
                longValue(usage.get(PROMPT_TOKENS)),
                longValue(usage.get(COMPLETION_TOKENS)),
                source(usage.get(SOURCE))
        );
    }

    private static String source(Object value) {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(value, DEFAULT_SOURCE);
    }

    private static long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value));
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }
}
