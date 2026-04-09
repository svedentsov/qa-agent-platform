package com.svedentsov.rag.issues.api.dto;

import com.svedentsov.rag.issues.domain.model.*;
import jakarta.annotation.Nullable;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Запрос на создание задачи.
 */
public record CreateIssueRequest(
        UUID projectId,
        String title,
        @Nullable String description,
        @Nullable IssueType type,
        @Nullable IssuePriority priority,
        @Nullable IssueSeverity severity,
        @Nullable IssueStatus status,
        @Nullable AssigneeType assigneeType,
        @Nullable UUID assigneeId,
        @Nullable UUID reporterId,
        @Nullable OffsetDateTime dueDate,
        @Nullable Integer estimatedHours,
        @Nullable List<String> labels
) {
}
