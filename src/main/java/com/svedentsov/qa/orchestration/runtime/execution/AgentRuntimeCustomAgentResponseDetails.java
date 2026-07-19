package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.agent.builder.api.dto.CustomAgentTestResponse;
import com.svedentsov.qa.assistant.contract.AssistantSkillInvocation;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Детали ответа пользовательского агента, вызванного через среду конструктора.
 *
 * <p>Контракт намеренно не включает отрендеренный промпт: в трассу/UI должны попадать
 * только безопасные метрики выполнения и краткий снимок использованных навыков.</p>
 */
public final record AgentRuntimeCustomAgentResponseDetails(
        String customAgentId,
        String customAgentName,
        String modelName,
        String runId,
        long promptTokens,
        long completionTokens,
        long totalTokens,
        long durationMs,
        List<Map<String, Object>> skillsUsed,
        int skillRunSnapshotCount
) {

    public AgentRuntimeCustomAgentResponseDetails {
        customAgentId = redactNullableText(customAgentId);
        customAgentName = redactNullableText(customAgentName);
        modelName = redactNullableText(modelName);
        runId = redactNullableText(runId);
        skillsUsed = skillsUsed == null ? List.of() : skillsUsed.stream()
                .map(AgentRuntimeRedactor::redactMap)
                .toList();
    }

    public static AgentRuntimeCustomAgentResponseDetails from(AgentInvocationDto mention, CustomAgentTestResponse response) {
        return new AgentRuntimeCustomAgentResponseDetails(
                mention.id(),
                mention.name(),
                response.modelName(),
                response.runId() == null ? null : response.runId().toString(),
                response.promptTokens(),
                response.completionTokens(),
                response.totalTokens(),
                response.durationMs(),
                skillsUsed(response.skillsUsed()),
                response.skillRunSnapshots() == null ? 0 : response.skillRunSnapshots().size()
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "customAgentId", customAgentId);
        putIfPresent(details, "customAgentName", customAgentName);
        putIfPresent(details, "modelName", modelName);
        putIfPresent(details, "runId", runId);
        details.put("promptTokens", promptTokens);
        details.put("completionTokens", completionTokens);
        details.put("totalTokens", totalTokens);
        details.put("durationMs", durationMs);
        details.put("skillsUsed", skillsUsed);
        details.put("skillRunSnapshotCount", skillRunSnapshotCount);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static List<Map<String, Object>> skillsUsed(List<AssistantSkillInvocation> skills) {
        if (skills == null || skills.isEmpty()) {
            return List.of();
        }
        return skills.stream()
                .map(skill -> AgentRuntimeCustomAgentSkillDetails.from(skill).toMap())
                .toList();
    }

    private static void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private static String redactNullableText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }

    /**
     * Хранит компактный набор данных Agent Runtime Custom Agent Skill Details, передаваемый внутри контура исполнения возможностей agent runtime.
     */
    private record AgentRuntimeCustomAgentSkillDetails(
            String id,
            String name,
            String version,
            String versionId,
            String contentHash,
            String validationStatus,
            String sourceType
    ) {

        AgentRuntimeCustomAgentSkillDetails {
            id = redactNullableText(id);
            name = redactNullableText(name);
            version = redactNullableText(version);
            versionId = redactNullableText(versionId);
            contentHash = redactNullableText(contentHash);
            validationStatus = redactNullableText(validationStatus);
            sourceType = redactNullableText(sourceType);
        }

        static AgentRuntimeCustomAgentSkillDetails from(AssistantSkillInvocation skill) {
            return new AgentRuntimeCustomAgentSkillDetails(
                    skill.id(),
                    skill.name(),
                    skill.version(),
                    skill.versionId(),
                    skill.contentHash(),
                    skill.validationStatus(),
                    skill.sourceType()
            );
        }

        Map<String, Object> toMap() {
            Map<String, Object> item = new LinkedHashMap<>();
            putIfPresent(item, "id", id);
            putIfPresent(item, "name", name);
            putIfPresent(item, "version", version);
            putIfPresent(item, "versionId", versionId);
            putIfPresent(item, "contentHash", contentHash);
            putIfPresent(item, "validationStatus", validationStatus);
            putIfPresent(item, "sourceType", sourceType);
            return AgentRuntimeImmutableMaps.copyNullableValues(item);
        }
    }
}
