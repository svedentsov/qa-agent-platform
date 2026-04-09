package com.svedentsov.rag.issues.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

/**
 * DTO для запроса поиска задач.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IssueSearchRequest {
    private UUID projectId;
    private List<String> status;
    private List<String> priority;
    private List<String> type;
    private UUID assigneeId;
    private UUID reporterId;
    private String searchText;
}
