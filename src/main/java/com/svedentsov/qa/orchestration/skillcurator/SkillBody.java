package com.svedentsov.qa.orchestration.skillcurator;

/**
 * Тело утвержденного навыка в формате, совместимом с существующей библиотекой SKILL.md.
 */
public record SkillBody(
        String format,
        String markdown
) {
    public SkillBody {
        format = SkillCuratorCollections.text(format).isBlank() ? "SKILL.md" : SkillCuratorCollections.text(format);
        markdown = SkillCuratorCollections.text(markdown);
        if (markdown.isBlank()) {
            throw new IllegalArgumentException("Тело навыка не может быть пустым");
        }
    }
}
