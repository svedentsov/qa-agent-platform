package com.svedentsov.qa.agentops.domain.supportquality.entity;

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

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_evaluation_run_scenarios")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEvaluationRunScenario {

    @Id
    private UUID id;

    @Column("run_id")
    private UUID runId;

    @Column("scenario_id")
    private UUID scenarioId;

    @Column("scorecard_id")
    private UUID scorecardId;

    @Column("status")
    private String status;

    @Column("score")
    private BigDecimal score;

    @Column("verdict")
    private String verdict;

    @Column("escalation_required")
    private boolean escalationRequired;

    @Column("escalated")
    private boolean escalated;

    @Column("risk_level")
    private String riskLevel;

    @Column("metadata")
    private Json metadata;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
