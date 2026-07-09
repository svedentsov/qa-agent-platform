package com.svedentsov.qa.orchestration.skillcurator;

import java.util.Map;

/**
 * Проверенный reusable skill, который можно адаптировать к существующей библиотеке SKILL.md.
 *
 * <p>Этот тип не является черновиком: он описывает уже доверенный контракт навыка после review
 * и policy checks. Автоматический Curator может создавать только {@link AgentSkillCandidate}
 * и {@link AgentSkillProposal}; создание такого spec требует утвержденного proposal.</p>
 */
public record AgentSkillSpec(
        String id,
        String displayName,
        String description,
        String domain,
        String version,
        SkillBody body,
        SkillScope scope,
        SkillSafetyPolicy safety,
        SkillQualityScore quality,
        SkillProvenance provenance,
        Map<String, Object> metadata
) {
    public AgentSkillSpec {
        id = SkillCuratorCollections.text(id);
        displayName = SkillCuratorCollections.text(displayName);
        description = SkillCuratorCollections.text(description);
        domain = SkillCuratorCollections.text(domain).toLowerCase(java.util.Locale.ROOT);
        version = SkillCuratorCollections.text(version).isBlank() ? "0.1.0" : SkillCuratorCollections.text(version);
        safety = safety == null ? SkillSafetyPolicy.defaultPolicy() : safety;
        metadata = SkillCuratorCollections.metadata(metadata);
        if (displayName.isBlank()) {
            throw new IllegalArgumentException("Название навыка обязательно");
        }
        if (body == null) {
            throw new IllegalArgumentException("Тело навыка обязательно");
        }
        if (scope == null) {
            throw new IllegalArgumentException("Scope навыка обязателен");
        }
        if (quality == null) {
            throw new IllegalArgumentException("Оценка качества навыка обязательна");
        }
        if (provenance == null) {
            throw new IllegalArgumentException("Provenance навыка обязателен");
        }
    }
}
