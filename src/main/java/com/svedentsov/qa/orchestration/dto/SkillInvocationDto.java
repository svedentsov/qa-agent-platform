package com.svedentsov.qa.orchestration.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.List;

@Schema(description = "Skill content attached to a custom agent invocation.")
public record SkillInvocationDto(
        @Schema(description = "Frontend/local skill id")
        @Size(max = 120)
        String id,

        @Schema(description = "Skill display name")
        @Size(max = 160)
        String name,

        @Schema(description = "Short description of when to use the skill")
        @Size(max = 500)
        String description,

        @Schema(description = "SKILL.md markdown content")
        @Size(max = 50_000)
        String skillMd,

        @Schema(description = "Original import URL, when the skill was imported")
        @Size(max = 2_000)
        String sourceUrl,

        @Schema(description = "Local version number or label")
        @Size(max = 80)
        String version,

        @Schema(description = "Persisted skill version id, when resolved by backend")
        @Size(max = 120)
        String versionId,

        @Schema(description = "SHA-256 hash of the resolved SKILL.md")
        @Size(max = 128)
        String contentHash,

        @Schema(description = "Backend validation status")
        @Size(max = 20)
        String validationStatus,

        @Schema(description = "Skill source type")
        @Size(max = 20)
        String sourceType,

        @Schema(description = "Text supporting files available to the agent")
        @Valid
        @Size(max = 100)
        List<SkillInvocationFileDto> files
) {
    public SkillInvocationDto(
            String id,
            String name,
            String description,
            String skillMd,
            String sourceUrl,
            String version
    ) {
        this(id, name, description, skillMd, sourceUrl, version, null, null, null, null, List.of());
    }

    public List<SkillInvocationFileDto> filesOrEmpty() {
        return files == null ? List.of() : files;
    }
}
