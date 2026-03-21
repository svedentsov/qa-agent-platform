package com.example.ragollama.tms.agent.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_performance_metrics")
public class AgentPerformanceMetrics {

    @Id
    private UUID id;

    private String agentName;
    private UUID projectId;

    // Task metrics
    private Integer tasksCompleted;
    private Integer tasksFailed;
    private Integer tasksPending;
    private Double successRate;

    // Time metrics
    private Long avgExecutionTimeSeconds;
    private Long avgResponseTimeMs;

    // Quality metrics
    private Integer bugsFound;
    private Integer testCasesWritten;
    private Integer testCasesReviewed;

    // Coverage metrics
    private Double coveragePercentage;
    private String[] domainsCovered;

    // Collaboration metrics
    private Integer collaborationsCount;
    private Integer delegationsCompleted;
    private Integer approvalsGiven;
    private Integer approvalsReceived;
    private Integer commentsCount;
    private Integer mentionsCount;

    // Collaboration score (0-100)
    private Double collaborationScore;

    // Period
    private OffsetDateTime periodStart;
    private OffsetDateTime periodEnd;

    // Meta
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
