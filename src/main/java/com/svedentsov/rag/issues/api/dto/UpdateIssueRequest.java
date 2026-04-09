package com.svedentsov.rag.issues.api.dto;

import com.svedentsov.rag.issues.domain.model.*;
import jakarta.annotation.Nullable;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Запрос на обновление задачи.
 */
public record UpdateIssueRequest(
        @Nullable String title,
        @Nullable String description,
        @Nullable IssueType type,
        @Nullable IssuePriority priority,
        @Nullable IssueSeverity severity,
        @Nullable IssueStatus status,
        @Nullable IssueResolution resolution,
        @Nullable AssigneeType assigneeType,
        @Nullable UUID assigneeId,
        @Nullable OffsetDateTime dueDate,
        @Nullable Integer estimatedHours,
        @Nullable Integer actualHours,
        @Nullable List<String> labels
) {
}
