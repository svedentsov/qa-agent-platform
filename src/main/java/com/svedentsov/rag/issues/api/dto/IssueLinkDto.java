package com.svedentsov.rag.issues.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * DTO связи между задачами.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IssueLinkDto {
    private UUID id;
    private UUID sourceIssueId;
    private UUID targetIssueId;
    private String linkType;
    private String createdBy;
    private LocalDateTime createdAt;
}
