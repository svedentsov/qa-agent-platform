package com.svedentsov.qa.agentops.domain.scoring.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_scorecards")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScorecard {

    @Id
    private UUID id;

    @Column("model_version_id")
    private UUID modelVersionId;

    @Column("project_id")
    private UUID projectId;

    @Column("agent_name")
    private String agentName;

    @Column("agent_level")
    private String agentLevel;

    @Column("run_id")
    private UUID runId;

    @Column("period_start")
    private OffsetDateTime periodStart;

    @Column("period_end")
    private OffsetDateTime periodEnd;

    @Column("total_score")
    private BigDecimal totalScore;

    @Column("verdict")
    private String verdict;

    @Column("group_scores")
    private Json groupScores;

    @Column("metric_scores")
    private Json metricScores;

    @Column("hard_gate_results")
    private Json hardGateResults;

    @Column("recommendation_refs")
    private Json recommendationRefs;

    @Column("calculated_at")
    private OffsetDateTime calculatedAt;
}
