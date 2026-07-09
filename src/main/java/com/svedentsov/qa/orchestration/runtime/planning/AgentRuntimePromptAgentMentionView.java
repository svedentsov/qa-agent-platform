package com.svedentsov.qa.orchestration.runtime.planning;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;

/**
 * Отредактированный видимый планировщику снимок выбранного пользователем агента.
 *
 * <p>Промпт пользовательского агента намеренно не сериализуется: планировщик видит только
 * наличие промпта и счетчики навыков.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AgentRuntimePromptAgentMentionView(
        String id,
        String name,
        String description,
        String modelName,
        boolean custom,
        boolean hasPrompt,
        boolean promptRedacted,
        int skillCount,
        int skillIdCount
) {

    public AgentRuntimePromptAgentMentionView {
        id = trimToNull(id);
        name = trimToNull(name);
        description = trimToNull(description);
        modelName = trimToNull(modelName);
    }

    public static AgentRuntimePromptAgentMentionView from(AgentInvocationDto mention) {
        boolean hasPrompt = mention != null && mention.prompt() != null && !mention.prompt().isBlank();
        return new AgentRuntimePromptAgentMentionView(
                mention == null ? null : mention.id(),
                mention == null ? null : mention.name(),
                mention == null ? null : mention.description(),
                mention == null ? null : mention.modelName(),
                mention != null && mention.isCustomAgent(),
                hasPrompt,
                hasPrompt,
                mention == null || mention.skills() == null ? 0 : mention.skills().size(),
                mention == null || mention.skillIds() == null ? 0 : mention.skillIds().size()
        );
    }

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
