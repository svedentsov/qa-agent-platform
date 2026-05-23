package com.svedentsov.qa.agentops.domain.recommendation.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_recommendations")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsRecommendation {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("agent_name")
    private String agentName;

    @Column("source_id")
    private UUID sourceId;

    @Column("metric_id")
    private UUID metricId;

    @Column("scorecard_id")
    private UUID scorecardId;

    @Column("priority")
    private String priority;

    @Column("title")
    private String title;

    @Column("description")
    private String description;

    @Column("expected_impact")
    private Json expectedImpact;

    @Column("status")
    private String status;

    @Column("assigned_to")
    private String assignedTo;

    @Column("due_at")
    private OffsetDateTime dueAt;

    @Column("last_comment")
    private String lastComment;

    @Column("last_status_changed_at")
    private OffsetDateTime lastStatusChangedAt;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @Column("actual_impact")
    private Json actualImpact;

    @Column("closed_at")
    private OffsetDateTime closedAt;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
