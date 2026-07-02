package com.svedentsov.qa.orchestration.runtime.model;

import com.svedentsov.qa.shared.llm.ModelCapability;

/**
 * Решение маршрутизатора моделей для агентской среды.
 *
 * <p>Содержит выбранную возможность, имя локальной модели, поставщика и причину маршрута;
 * причина резервного перехода заполняется только когда основной маршрут не смог быть построен.</p>
 */
public record AgentModelRouteDecision(
        ModelCapability capability,
        String modelName,
        String provider,
        String routeReason,
        String fallbackReason
) {
}
