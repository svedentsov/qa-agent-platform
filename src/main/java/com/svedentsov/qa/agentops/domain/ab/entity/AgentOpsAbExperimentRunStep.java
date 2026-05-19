package com.svedentsov.qa.agentops.domain.ab.entity;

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

@Table("agentops_ab_experiment_run_steps")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsAbExperimentRunStep {

    @Id
    private UUID id;

    @Column("ab_run_id")
    private UUID abRunId;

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

    @Column("progress_percent")
    private BigDecimal progressPercent;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("finished_at")
    private OffsetDateTime finishedAt;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
