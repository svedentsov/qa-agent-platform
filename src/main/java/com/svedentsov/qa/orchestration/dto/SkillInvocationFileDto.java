package com.svedentsov.qa.orchestration.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

@Schema(description = "Text supporting file attached to a skill invocation.")
public record SkillInvocationFileDto(
        @Schema(description = "Relative path inside the skill pack")
        @Size(max = 512)
        String path,

        @Schema(description = "Detected or declared MIME type")
        @Size(max = 120)
        String mimeType,

        @Schema(description = "File content for text-like files")
        @Size(max = 50_000)
        String contentText,

        @Schema(description = "File size in bytes")
        Long sizeBytes,

        @Schema(description = "SHA-256 content hash")
        @Size(max = 64)
        String sha256
) {
}
