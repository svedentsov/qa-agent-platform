package com.svedentsov.qa.orchestration.skillcurator;

import java.time.Instant;
import java.util.List;

/**
 * Происхождение кандидата, proposal или утвержденного навыка.
 */
public record SkillProvenance(
    String createdBy,
    String createdByAgent,
    String sourceTraceId,
    String sourceTaskId,
    List<String> evidenceArtifactIds,
    String modelProvider,
    String modelName,
    String runtimeModeId,
    String runtimeModeFingerprint,
    Instant createdAt
) {
    public SkillProvenance {
        createdBy = SkillCuratorCollections.text(createdBy);
        createdByAgent = SkillCuratorCollections.text(createdByAgent);
        sourceTraceId = SkillCuratorCollections.text(sourceTraceId);
        sourceTaskId = SkillCuratorCollections.text(sourceTaskId);
        evidenceArtifactIds = SkillCuratorCollections.strings(evidenceArtifactIds);
        modelProvider = SkillCuratorCollections.text(modelProvider);
        modelName = SkillCuratorCollections.text(modelName);
        runtimeModeId = SkillCuratorCollections.text(runtimeModeId);
        runtimeModeFingerprint = SkillCuratorCollections.text(runtimeModeFingerprint);
        if (createdAt == null) {
            throw new IllegalArgumentException("Время происхождения навыка обязательно");
        }
    }
}
