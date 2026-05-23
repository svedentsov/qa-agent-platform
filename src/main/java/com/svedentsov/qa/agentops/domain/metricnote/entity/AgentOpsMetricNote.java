package com.svedentsov.qa.agentops.domain.metricnote.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_metric_notes")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsMetricNote {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("metric_code")
    private String metricCode;

    @Column("run_id")
    private UUID runId;

    @Column("scorecard_id")
    private UUID scorecardId;

    @Column("note_type")
    private String noteType;

    @Column("body")
    private String body;

    @Column("status")
    private String status;

    @Column("created_by")
    private String createdBy;

    @Column("updated_by")
    private String updatedBy;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
