package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Неизменяемое описание границы промпта и сессии, которое попадает в контекст и трассу агентской среды.
 *
 * <p>Record хранит машинно-читаемые списки immutable/mutable surfaces и русское правило для
 * видимой планировщику подсказки. Поля requestShape не должны содержать полный пользовательский промпт,
 * только безопасную форму запроса.</p>
 */
public record AgentRuntimePromptBoundaryPolicy(
        String boundaryId,
        String scope,
        boolean sessionScoped,
        boolean promptCacheAllowed,
        Map<String, Object> requestShape,
        List<String> immutablePayloadKeys,
        List<String> immutableRuntimeSurfaces,
        List<String> mutableTurnSurfaces,
        List<String> reviewOnlyMutationActions,
        String rule
) {

    public AgentRuntimePromptBoundaryPolicy {
        boundaryId = hasText(boundaryId) ? boundaryId.trim() : "turn:stateless";
        scope = hasText(scope) ? scope.trim() : "turn";
        requestShape = AgentRuntimeImmutableMaps.copyNestedNullableValues(requestShape);
        immutablePayloadKeys = List.copyOf(immutablePayloadKeys == null ? List.of() : immutablePayloadKeys);
        immutableRuntimeSurfaces = List.copyOf(immutableRuntimeSurfaces == null ? List.of() : immutableRuntimeSurfaces);
        mutableTurnSurfaces = List.copyOf(mutableTurnSurfaces == null ? List.of() : mutableTurnSurfaces);
        reviewOnlyMutationActions = List.copyOf(reviewOnlyMutationActions == null ? List.of() : reviewOnlyMutationActions);
        rule = hasText(rule)
                ? rule.trim()
                : "Прошлый контекст, память, навыки, системный промпт и каталог инструментов заморожены внутри хода.";
    }

    public Map<String, Object> traceSummary() {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("boundaryId", boundaryId);
        summary.put("scope", scope);
        summary.put("sessionScoped", sessionScoped);
        summary.put("promptCacheAllowed", promptCacheAllowed);
        summary.put("immutableRuntimeSurfaces", immutableRuntimeSurfaces);
        summary.put("mutableTurnSurfaces", mutableTurnSurfaces);
        summary.put("reviewOnlyMutationActions", reviewOnlyMutationActions);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(summary);
    }

    public static AgentRuntimePromptBoundaryPolicy empty() {
        return new AgentRuntimePromptBoundaryPolicy(
                "turn:stateless",
                "turn",
                false,
                true,
                Map.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                "Прошлый контекст, память, навыки, системный промпт и каталог инструментов заморожены внутри хода."
        );
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
