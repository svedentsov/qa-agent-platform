package com.svedentsov.qa.agentops.domain.scenariobuilder.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_evaluation_run_steps")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEvaluationRunStep {

    @Id
    private UUID id;

    @Column("run_id")
    private UUID runId;

    @Column("step_key")
    private String stepKey;

    @Column("step_order")
    private int stepOrder;

    @Column("title")
    private String title;

    @Column("description")
    private String description;

    @Column("status")
    private String status;

    @Column("badge")
    private String badge;

    @Column("color_token")
    private String colorToken;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("finished_at")
    private OffsetDateTime finishedAt;

    @Column("duration_ms")
    private Long durationMs;

    @Column("metrics")
    private Json metrics;

    @Column("error_message")
    private String errorMessage;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
