package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Отредактированные метаданные одного навыка в видимом планировщику индексе навыков.
 *
 * <p>Полный {@code skill.md}, URL источника и промпт пользовательского агента сюда не попадают.
 * Map-представление остается только для совместимости с текущей полезной нагрузкой промпта.</p>
 */
record AgentRuntimeSkillMetadata(
        String id,
        String name,
        String description,
        String version,
        String versionId,
        String contentHash,
        String validationStatus,
        String sourceType,
        String ownerAgent,
        Integer fileCount,
        Boolean hasSkillMd,
        Boolean resolved
) {

    private static final String SKILL_LIFECYCLE_POLICY = "progressive_disclosure";

    AgentRuntimeSkillMetadata {
        id = safeTextToNull(id);
        name = safeTextToNull(name);
        description = safeTextToNull(description);
        version = safeTextToNull(version);
        versionId = safeTextToNull(versionId);
        contentHash = safeTextToNull(contentHash);
        validationStatus = safeTextToNull(validationStatus);
        sourceType = safeTextToNull(sourceType);
        ownerAgent = safeTextToNull(ownerAgent);
    }

    static AgentRuntimeSkillMetadata fromSkill(
            SkillInvocationDto skill,
            String ownerAgent,
            int maxDescriptionChars
    ) {
        return new AgentRuntimeSkillMetadata(
                skill == null ? null : skill.id(),
                skill == null ? null : skill.name(),
                skill == null ? null : truncate(skill.description(), maxDescriptionChars),
                skill == null ? null : skill.version(),
                skill == null ? null : skill.versionId(),
                skill == null ? null : skill.contentHash(),
                skill == null ? null : skill.validationStatus(),
                skill == null ? null : skill.sourceType(),
                ownerAgent,
                skill == null ? 0 : skill.filesOrEmpty().size(),
                skill != null && skill.skillMd() != null && !skill.skillMd().isBlank(),
                null
        );
    }

    static AgentRuntimeSkillMetadata unresolvedReference(String skillId, String ownerAgent) {
        return new AgentRuntimeSkillMetadata(
                skillId,
                "skill:" + skillId,
                null,
                null,
                null,
                null,
                null,
                null,
                ownerAgent,
                null,
                null,
                false
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        putIfPresent(metadata, "id", id);
        putIfPresent(metadata, "name", name);
        putIfPresent(metadata, "description", description);
        putIfPresent(metadata, "version", version);
        putIfPresent(metadata, "versionId", versionId);
        putIfPresent(metadata, "contentHash", contentHash);
        putIfPresent(metadata, "validationStatus", validationStatus);
        putIfPresent(metadata, "sourceType", sourceType);
        putIfPresent(metadata, "ownerAgent", ownerAgent);
        putIfPresent(metadata, "fileCount", fileCount);
        putIfPresent(metadata, "hasSkillMd", hasSkillMd);
        putIfPresent(metadata, "resolved", resolved);
        metadata.put("contentRedacted", true);
        metadata.put("lazyLoadRequired", true);
        metadata.put("skillLifecyclePolicy", SKILL_LIFECYCLE_POLICY);
        metadata.put("writeRequiresProposal", true);
        metadata.put("protectedPinnedGuard", true);
        metadata.put("platformGateChecked", true);
        return AgentRuntimeImmutableMaps.copyNullableValues(metadata);
    }

    private static void putIfPresent(Map<String, Object> metadata, String key, Object value) {
        if (value != null && (!(value instanceof String stringValue) || !stringValue.isBlank())) {
            metadata.put(key, value);
        }
    }

    private static String truncate(String value, int maxChars) {
        if (value == null || value.length() <= maxChars) {
            return value;
        }
        return value.substring(0, Math.max(0, maxChars - 1)).trim() + "...";
    }

    private static String safeTextToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String redacted = AgentRuntimeRedactor.redactText(value.trim());
        return redacted == null || redacted.isBlank() ? null : redacted;
    }
}
