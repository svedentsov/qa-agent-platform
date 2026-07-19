package com.svedentsov.qa.orchestration.skillcurator;

import java.time.Instant;
import java.util.List;

/**
 * Отчет ручного или фонового запуска Curator.
 */
public record AgentSkillCuratorRunReport(
    int scanned,
    int candidatesCreated,
    int proposalsCreated,
    List<String> notes,
    Instant startedAt,
    Instant finishedAt
) {
    public AgentSkillCuratorRunReport {
        notes = SkillCuratorCollections.strings(notes);
        if (startedAt == null || finishedAt == null) {
            throw new IllegalArgumentException("Время начала и завершения отчёта обязательно");
        }
    }
}
