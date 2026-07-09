package com.svedentsov.qa.orchestration.memory;

import java.time.Instant;
import java.util.Map;

/**
 * Хранит компактный набор данных Agent Experience Memory Diagnostics, передаваемый внутри контура памяти опыта агентов.
 */
public record AgentExperienceMemoryDiagnostics(
        boolean enabled,
        boolean extractionEnabled,
        boolean retrievalEnabled,
        boolean curatorEnabled,
        Map<String, Long> recordsByStatus,
        long totalRecords,
        Instant checkedAt
) {
}
