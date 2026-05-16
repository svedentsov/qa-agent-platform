package com.svedentsov.qa.issues.api.dto;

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
    private List<String> severity;
    private UUID assigneeId;
    private String assigneeType;
    private UUID reporterId;
    private String searchText;

    @Builder.Default
    private int page = 0;
    @Builder.Default
    private int size = 20;
    @Builder.Default
    private String sort = "createdAt";
    @Builder.Default
    private String sortDir = "DESC";
}
