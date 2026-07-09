package com.svedentsov.qa.orchestration.memory;

import java.util.List;
import java.util.Map;

/**
 * Хранит компактный набор данных Agent Experience Retrieve Response, передаваемый внутри контура памяти опыта агентов.
 */
public record AgentExperienceRetrieveResponse(
        List<AgentExperienceRetrievedRecord> records,
        int tokenEstimate,
        List<Map<String, Object>> omitted
) {
    public AgentExperienceRetrieveResponse {
        records = List.copyOf(records == null ? List.of() : records);
        omitted = List.copyOf(omitted == null ? List.of() : omitted);
    }
}
