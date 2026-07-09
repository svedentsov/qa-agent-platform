package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationFileDto;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированные details успешной загрузки навыка для `SKILL_VIEW`.
 */
public record AgentRuntimeSkillViewDetails(
        String capabilityName,
        String ownerAgent,
        SkillInvocationDto skill
) {

    public static AgentRuntimeSkillViewDetails from(
            AgentCapability capability,
            AgentInvocationDto ownerMention,
            SkillInvocationDto skill
    ) {
        return new AgentRuntimeSkillViewDetails(
                capability == null ? null : capability.name(),
                customAgentCapabilityName(ownerMention),
                skill
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "capabilityName", capabilityName);
        putIfPresent(details, "ownerAgent", ownerAgent);
        if (skill != null) {
            putIfPresent(details, "id", skill.id());
            putIfPresent(details, "name", skill.name());
            putIfPresent(details, "version", skill.version());
            putIfPresent(details, "versionId", skill.versionId());
            putIfPresent(details, "contentHash", skill.contentHash());
            putIfPresent(details, "validationStatus", skill.validationStatus());
            putIfPresent(details, "sourceType", skill.sourceType());
            details.put("contentRedacted", true);
            details.put("sourceUrlRedacted", hasText(skill.sourceUrl()));
            details.put("skillUsage", skillUsageTrace());
            details.put("skillMdChars", length(skill.skillMd()));
            details.put("fileCount", skill.filesOrEmpty().size());
            details.put("files", skill.filesOrEmpty().stream().map(AgentRuntimeSkillViewDetails::safeSkillFileDetails).toList());
        } else {
            details.put("contentRedacted", true);
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private Map<String, Object> skillUsageTrace() {
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("eventType", "SKILL_VIEW");
        usage.put("traceRecorded", true);
        usage.put("persistentCountersUpdated", false);
        usage.put("viewCountDelta", 1);
        usage.put("useCountDelta", 0);
        usage.put("patchCountDelta", 0);
        putIfPresent(usage, "capabilityName", capabilityName);
        putIfPresent(usage, "ownerAgent", ownerAgent);
        if (skill != null) {
            putIfPresent(usage, "skillId", skill.id());
            putIfPresent(usage, "skillVersionId", skill.versionId());
            putIfPresent(usage, "contentHash", skill.contentHash());
        }
        return AgentRuntimeImmutableMaps.copyNullableValues(usage);
    }

    private static Map<String, Object> safeSkillFileDetails(SkillInvocationFileDto file) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (file == null) {
            return details;
        }
        putIfPresent(details, "path", file.path());
        putIfPresent(details, "mimeType", file.mimeType());
        putIfPresent(details, "sizeBytes", file.sizeBytes());
        putIfPresent(details, "sha256", file.sha256());
        details.put("contentTextChars", length(file.contentText()));
        details.put("contentRedacted", true);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static String customAgentCapabilityName(AgentInvocationDto mention) {
        if (mention == null) {
            return "custom-agent";
        }
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(mention.id(), mention.name(), "custom-agent");
    }

    private static int length(String value) {
        return value == null ? 0 : value.length();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, AgentRuntimeRedactor.redactValue(key, value));
        }
    }
}
