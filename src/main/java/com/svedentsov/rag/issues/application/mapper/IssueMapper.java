package com.svedentsov.rag.issues.application.mapper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.issues.api.dto.CreateIssueRequest;
import com.svedentsov.rag.issues.api.dto.IssueResponse;
import com.svedentsov.rag.issues.api.dto.UpdateIssueRequest;
import com.svedentsov.rag.issues.domain.entity.Issue;
import com.svedentsov.rag.issues.domain.model.IssuePriority;
import com.svedentsov.rag.issues.domain.model.IssueStatus;
import com.svedentsov.rag.issues.domain.model.IssueType;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Маппер для преобразования между сущностями Issue и DTO.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IssueMapper {

    private final ObjectMapper objectMapper;

    public IssueResponse toIssueResponse(Issue Issue) {
        String key = "ISS-" + Issue.getId().toString().substring(0, 8).toUpperCase();
        String summary = Issue.getTitle() != null && Issue.getTitle().length() > 50 
                ? Issue.getTitle().substring(0, 50) + "..." 
                : Issue.getTitle();
        
        return new IssueResponse(
                Issue.getId(),
                key,
                Issue.getProjectId(),
                Issue.getTitle(),
                summary,
                Issue.getDescription(),
                Issue.getType(),
                Issue.getPriority(),
                Issue.getSeverity(),
                Issue.getStatus(),
                Issue.getResolution(),
                Issue.getAssigneeType(),
                Issue.getAssigneeId(),
                null,
                Issue.getReporterId(),
                Issue.getDueDate(),
                Issue.getEstimatedHours(),
                Issue.getActualHours(),
                Issue.getWorkflowStateId(),
                Issue.getCreatedBy(),
                Issue.getCreatedAt(),
                Issue.getUpdatedBy(),
                Issue.getUpdatedAt(),
                Issue.getResolvedAt(),
                0,
                null
        );
    }

    /**
     * Alias for toIssueResponse for convenience.
     */
    public IssueResponse toResponse(Issue Issue) {
        return toIssueResponse(Issue);
    }

    public Issue toIssueEntity(CreateIssueRequest request, String createdBy) {
        return Issue.builder()
                .id(UUID.randomUUID())
                .projectId(request.projectId())
                .title(request.title())
                .description(request.description())
                .type(request.type() != null ? request.type() : IssueType.ISSUE)
                .priority(request.priority() != null ? request.priority() : IssuePriority.MEDIUM)
                .severity(request.severity())
                .status(request.status() != null ? request.status() : IssueStatus.OPEN)
                .assigneeType(request.assigneeType())
                .assigneeId(request.assigneeId())
                .reporterId(request.reporterId())
                .dueDate(request.dueDate())
                .estimatedHours(request.estimatedHours())
                .labelsJson(toJsonString(request.labels()))
                .createdBy(createdBy)
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build();
    }

    public void updateIssueFromRequest(Issue issue, UpdateIssueRequest request) {
        if (request.title() != null) {
            issue.setTitle(request.title());
        }
        if (request.description() != null) {
            issue.setDescription(request.description());
        }
        if (request.type() != null) {
            issue.setType(request.type());
        }
        if (request.priority() != null) {
            issue.setPriority(request.priority());
        }
        if (request.severity() != null) {
            issue.setSeverity(request.severity());
        }
        if (request.status() != null) {
            issue.setStatus(request.status());
        }
        if (request.resolution() != null) {
            issue.setResolution(request.resolution());
        }
        if (request.assigneeType() != null) {
            issue.setAssigneeType(request.assigneeType());
        }
        if (request.assigneeId() != null) {
            issue.setAssigneeId(request.assigneeId());
        }
        if (request.dueDate() != null) {
            issue.setDueDate(request.dueDate());
        }
        if (request.estimatedHours() != null) {
            issue.setEstimatedHours(request.estimatedHours());
        }
        if (request.actualHours() != null) {
            issue.setActualHours(request.actualHours());
        }
        if (request.labels() != null) {
            issue.setLabelsJson(toJsonString(request.labels()));
        }
    }

    public Issue cloneIssue(Issue original, String createdBy) {
        return Issue.builder()
                .id(UUID.randomUUID())
                .projectId(original.getProjectId())
                .title("Копия: " + original.getTitle())
                .description(original.getDescription())
                .type(original.getType())
                .priority(original.getPriority())
                .severity(original.getSeverity())
                .status(IssueStatus.OPEN)
                .assigneeType(original.getAssigneeType())
                .assigneeId(original.getAssigneeId())
                .dueDate(null)
                .estimatedHours(original.getEstimatedHours())
                .labelsJson(original.getLabelsJson())
                .createdBy(createdBy)
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build();
    }

    private String toJsonString(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize to JSON", e);
            return "[]";
        }
    }

    private <T> T parseJson(Json json, TypeReference<T> typeReference, T defaultValue) {
        if (json == null || json.asString() == null || json.asString().isBlank()) {
            return defaultValue;
        }
        try {
            return objectMapper.readValue(json.asString(), typeReference);
        } catch (JsonProcessingException e) {
            log.error("Failed to parse JSON field: {}", json.asString(), e);
            return defaultValue;
        }
    }
}
