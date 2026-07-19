package com.svedentsov.qa.orchestration.skillcurator;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Сжатое доказательство, из которого кандидат был получен без сохранения raw prompt/content.
 */
public record SkillEvidence(
    UUID trajectoryId,
    UUID sessionId,
    UUID taskId,
    List<String> evidenceRefs,
    List<String> eventNames,
    String summary,
    SkillScope sourceScope,
    Instant observedAt
) {
    public SkillEvidence {
        evidenceRefs = SkillCuratorCollections.strings(evidenceRefs);
        eventNames = SkillCuratorCollections.strings(eventNames);
        summary = SkillCuratorCollections.text(summary);
        sourceScope = sourceScope == null ? SkillScope.workspace("", "general", java.util.Set.of(), java.util.Set.of()) : sourceScope;
        if (observedAt == null) {
            throw new IllegalArgumentException("Время наблюдения доказательства обязательно");
        }
    }
}
