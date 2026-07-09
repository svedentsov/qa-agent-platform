package com.svedentsov.qa.orchestration.memory;

import java.util.List;
import java.util.UUID;

/**
 * Хранит компактный набор данных Agent Experience Retrieved Record, передаваемый внутри контура памяти опыта агентов.
 */
public record AgentExperienceRetrievedRecord(
        UUID recordId,
        String title,
        String summary,
        String lesson,
        double confidence,
        double relevance,
        List<String> citations,
        List<String> reasons
) {
    public AgentExperienceRetrievedRecord {
        citations = List.copyOf(citations == null ? List.of() : citations);
        reasons = List.copyOf(reasons == null ? List.of() : reasons);
    }
}
