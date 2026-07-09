package com.svedentsov.qa.orchestration.skillcurator;

import java.util.Set;

/**
 * Область применимости навыка: проект, домен, агенты, теги и допустимые runtime modes.
 *
 * <p>Глобальный scope считается расширением прав и требует отдельного approval. Проверка ширины
 * относительно evidence scope выполняется сервисным слоем Curator перед созданием proposal.</p>
 */
public record SkillScope(
        String projectId,
        String domain,
        Set<String> agentIds,
        Set<String> tags,
        Set<String> allowedRuntimeModes,
        boolean global
) {
    public SkillScope {
        projectId = SkillCuratorCollections.text(projectId);
        domain = SkillCuratorCollections.text(domain).toLowerCase(java.util.Locale.ROOT);
        agentIds = SkillCuratorCollections.normalizedSet(agentIds, false);
        tags = SkillCuratorCollections.normalizedSet(tags, false);
        allowedRuntimeModes = SkillCuratorCollections.normalizedSet(allowedRuntimeModes, true);
    }

    public boolean requiresGlobalApproval() {
        return global;
    }

    public boolean isWithin(SkillScope source) {
        if (source == null) {
            return !global;
        }
        if (global && !source.global()) {
            return false;
        }
        if (!source.projectId().isBlank() && !projectId.isBlank() && !source.projectId().equals(projectId)) {
            return false;
        }
        if (!source.domain().isBlank() && !domain.isBlank() && !source.domain().equals(domain)) {
            return false;
        }
        return containsAllOrSourceEmpty(source.agentIds(), agentIds)
                && containsAllOrSourceEmpty(source.allowedRuntimeModes(), allowedRuntimeModes);
    }

    private boolean containsAllOrSourceEmpty(Set<String> sourceValues, Set<String> proposedValues) {
        return sourceValues == null || sourceValues.isEmpty() || proposedValues == null || sourceValues.containsAll(proposedValues);
    }

    public static SkillScope workspace(String projectId, String domain, Set<String> agentIds, Set<String> runtimeModes) {
        return new SkillScope(projectId, domain, agentIds, Set.of(domain == null || domain.isBlank() ? "general" : domain), runtimeModes, false);
    }
}
