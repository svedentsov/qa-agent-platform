package com.svedentsov.rag.issues.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * DTO аналитики по задачам.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IssueAnalyticsDto {
    private Long openCount;
    private Long inProgressCount;
    private Long resolvedCount;
    private Long closedCount;
    private Long overdueCount;
    private LocalDateTime periodFrom;
    private LocalDateTime periodTo;
    private Double averageResolutionTimeHours;
    private Double averageCycleTimeHours;
    private Long throughput;
}
