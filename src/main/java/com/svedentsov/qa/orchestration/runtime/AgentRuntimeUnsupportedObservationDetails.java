package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали контролируемого результата, когда возможность доступна, но текущий шаг не поддержан.
 */
record AgentRuntimeUnsupportedObservationDetails(boolean unsupported) {

    static AgentRuntimeUnsupportedObservationDetails markUnsupported() {
        return new AgentRuntimeUnsupportedObservationDetails(true);
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("unsupported", unsupported);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }
}
