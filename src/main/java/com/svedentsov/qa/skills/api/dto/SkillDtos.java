package com.svedentsov.qa.skills.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class SkillDtos {

    private SkillDtos() {
    }

    public record SkillSummaryResponse(
            UUID id,
            String slug,
            String name,
            String description,
            String status,
            String visibility,
            String sourceType,
            String sourceUrl,
            String sourceHost,
            UUID currentVersionId,
            Integer currentVersionNumber,
            String contentHash,
            String validationStatus,
            long attachedAgentsCount,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    public record SkillDetailResponse(
            SkillSummaryResponse skill,
            SkillVersionResponse currentVersion,
            List<SkillVersionResponse> versions,
            List<SkillFileResponse> files,
            List<SkillBindingResponse> bindings
    ) {
    }

    public record SkillVersionResponse(
            UUID id,
            UUID skillId,
            int versionNumber,
            String summary,
            String skillMd,
            String contentHash,
            String validationStatus,
            List<String> validationErrors,
            OffsetDateTime createdAt
    ) {
    }

    public record SkillFileResponse(
            UUID id,
            UUID skillVersionId,
            String path,
            String mimeType,
            long sizeBytes,
            String sha256,
            String contentText,
            boolean executable
    ) {
    }

    public record SkillBindingResponse(
            UUID id,
            String customAgentId,
            UUID skillId,
            UUID pinnedVersionId,
            int sortOrder,
            boolean enabled,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    public record CreateSkillRequest(
            @Size(max = 120) String slug,
            @NotBlank @Size(max = 160) String name,
            @Size(max = 500) String description,
            @NotBlank @Size(max = 1_000_000) String skillMd,
            @Valid @Size(max = 100) List<SkillFileRequest> files
    ) {
    }

    public record UpdateSkillRequest(
            @Size(max = 160) String name,
            @Size(max = 500) String description,
            @Size(max = 20) String status,
            @Size(max = 20) String visibility
    ) {
    }

    public record CreateSkillVersionRequest(
            @NotBlank @Size(max = 1_000_000) String skillMd,
            @Valid @Size(max = 100) List<SkillFileRequest> files,
            @Size(max = 500) String summary
    ) {
    }

    public record SkillFileRequest(
            @NotBlank @Size(max = 512) String path,
            @Size(max = 120) String mimeType,
            @Size(max = 1_000_000) String contentText,
            Boolean executable
    ) {
    }

    public record ImportPreviewRequest(
            @NotBlank @Size(max = 2_000) String url
    ) {
    }

    public record ImportPreviewResponse(
            String previewToken,
            String sourceType,
            String sourceUrl,
            String resolvedUrl,
            String sourceHost,
            String slug,
            String name,
            String description,
            String skillMd,
            String contentHash,
            String validationStatus,
            List<String> warnings,
            List<SkillImportFileResponse> files,
            boolean blocked,
            String errorCode,
            String errorMessage,
            OffsetDateTime expiresAt
    ) {
    }

    public record SkillImportFileResponse(
            String path,
            String mimeType,
            long sizeBytes,
            String sha256,
            String contentText
    ) {
    }

    public record ImportCommitRequest(
            @NotBlank String previewToken,
            @Size(max = 120) String slug,
            @Size(max = 160) String name,
            @Size(max = 500) String description
    ) {
    }

    public record AgentSkillBindingRequest(
            @NotBlank @Size(max = 120) String skillId,
            Boolean enabled,
            @Size(max = 120) String pinnedVersionId
    ) {
    }

    public record UpdateAgentSkillBindingsRequest(
            @Valid @Size(max = 20) List<AgentSkillBindingRequest> skills
    ) {
    }

    public record SkillRunSnapshotResponse(
            UUID id,
            UUID runId,
            String customAgentId,
            UUID skillId,
            UUID skillVersionId,
            String contentHash,
            boolean truncated,
            OffsetDateTime appliedAt
    ) {
    }
}
