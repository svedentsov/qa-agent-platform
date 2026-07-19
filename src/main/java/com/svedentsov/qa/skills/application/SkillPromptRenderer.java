package com.svedentsov.qa.skills.application;

import com.svedentsov.qa.assistant.contract.AssistantSkillFile;
import com.svedentsov.qa.assistant.contract.AssistantSkillInvocation;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class SkillPromptRenderer {

    private static final int MAX_TOTAL_CHARS = 80_000;
    private static final int MAX_FILE_CHARS = 12_000;

    public String render(List<AssistantSkillInvocation> skills) {
        List<AssistantSkillInvocation> usableSkills = usableSkills(skills);
        if (usableSkills.isEmpty()) {
            return "No skills attached.";
        }

        StringBuilder builder = new StringBuilder();
        builder.append("Use these skills only when their description or SKILL.md matches the task.\n\n");
        for (int index = 0; index < usableSkills.size(); index++) {
            AssistantSkillInvocation skill = usableSkills.get(index);
            appendSkill(builder, skill, index);
            if (builder.length() >= MAX_TOTAL_CHARS) {
                builder.append("\n\nAdditional skills were omitted because the skill context budget was reached.");
                break;
            }
            if (index < usableSkills.size() - 1) {
                builder.append("\n\n");
            }
        }
        return builder.toString();
    }

    public String renderForAgentSection(List<AssistantSkillInvocation> skills) {
        List<AssistantSkillInvocation> usableSkills = usableSkills(skills);
        if (usableSkills.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < usableSkills.size(); index++) {
            AssistantSkillInvocation skill = usableSkills.get(index);
            String name = safe(skill.name()).isBlank() ? "Skill " + (index + 1) : safe(skill.name());
            builder.append("#### ").append(name).append("\n");
            appendLine(builder, "Description", skill.description());
            appendLine(builder, "Source", firstNonBlank(skill.sourceUrl(), skill.sourceType()));
            appendLine(builder, "Version", skill.version());
            appendLine(builder, "Version ID", skill.versionId());
            appendLine(builder, "Content hash", skill.contentHash());
            appendLine(builder, "Validation", skill.validationStatus());
            builder.append("SKILL.md:\n");
            appendBudgeted(builder, safe(skill.skillMd()), MAX_TOTAL_CHARS - builder.length());
            if (!skill.filesOrEmpty().isEmpty()) {
                builder.append("\n\nSupporting files:\n");
                for (AssistantSkillFile file : skill.filesOrEmpty()) {
                    builder.append("- `").append(safe(file.path())).append("`\n");
                }
            }
            if (index < usableSkills.size() - 1) {
                builder.append("\n\n");
            }
        }
        return builder.toString();
    }

    private void appendSkill(StringBuilder builder, AssistantSkillInvocation skill, int index) {
        String skillName = safe(skill.name()).isBlank() ? "Skill " + (index + 1) : safe(skill.name());
        builder.append("### Skill ").append(index + 1).append(": ").append(skillName).append("\n");
        appendLine(builder, "Description", skill.description());
        appendLine(builder, "Source", firstNonBlank(skill.sourceUrl(), skill.sourceType()));
        appendLine(builder, "Version", skill.version());
        appendLine(builder, "Version ID", skill.versionId());
        appendLine(builder, "Content hash", skill.contentHash());
        appendLine(builder, "Validation", skill.validationStatus());
        builder.append("\nSKILL.md:\n");
        appendBudgeted(builder, safe(skill.skillMd()), MAX_TOTAL_CHARS);

        List<AssistantSkillFile> files = skill.filesOrEmpty();
        if (!files.isEmpty() && builder.length() < MAX_TOTAL_CHARS) {
            builder.append("\n\n#### Supporting files\n");
            for (AssistantSkillFile file : files) {
                if (builder.length() >= MAX_TOTAL_CHARS) {
                    builder.append("- Additional files omitted because the skill context budget was reached.\n");
                    break;
                }
                builder.append("- `").append(safe(file.path())).append("`");
                if (!safe(file.sha256()).isBlank()) {
                    builder.append(" (sha256: ").append(safe(file.sha256())).append(")");
                }
                builder.append("\n");
                String content = safe(file.contentText());
                if (!content.isBlank()) {
                    builder.append("```").append(languageHint(file.path())).append("\n");
                    appendBudgeted(builder, content, Math.min(MAX_FILE_CHARS, MAX_TOTAL_CHARS - builder.length()));
                    builder.append("\n```\n");
                }
            }
        }
    }

    private List<AssistantSkillInvocation> usableSkills(List<AssistantSkillInvocation> skills) {
        if (skills == null || skills.isEmpty()) {
            return List.of();
        }
        return skills.stream()
                .filter(skill -> skill != null && !safe(skill.skillMd()).isBlank())
                .limit(20)
                .toList();
    }

    private void appendLine(StringBuilder builder, String label, String value) {
        String normalized = safe(value);
        if (!normalized.isBlank()) {
            builder.append(label).append(": ").append(normalized).append("\n");
        }
    }

    private void appendBudgeted(StringBuilder builder, String content, int remainingBudget) {
        if (remainingBudget <= 0) {
            builder.append("[content omitted]");
            return;
        }
        if (content.length() <= remainingBudget) {
            builder.append(content);
            return;
        }
        builder.append(content, 0, Math.max(0, remainingBudget));
        builder.append("\n[content truncated]");
    }

    private String languageHint(String path) {
        String normalized = safe(path).toLowerCase();
        if (normalized.endsWith(".json")) {
            return "json";
        }
        if (normalized.endsWith(".yml") || normalized.endsWith(".yaml")) {
            return "yaml";
        }
        if (normalized.endsWith(".md")) {
            return "md";
        }
        return "";
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            String normalized = safe(value);
            if (!normalized.isBlank()) {
                return normalized;
            }
        }
        return "";
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
