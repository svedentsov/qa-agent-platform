package com.svedentsov.qa.agentops.domain.lineage.entity;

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

@Table("agentops_evidence_links")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEvidenceLink {

    @Id
    private UUID id;

    @Column("run_id")
    private UUID runId;

    @Column("scorecard_id")
    private UUID scorecardId;

    @Column("evidence_artifact_id")
    private UUID evidenceArtifactId;

    @Column("metric_code")
    private String metricCode;

    @Column("signal_code")
    private String signalCode;

    @Column("object_type")
    private String objectType;

    @Column("object_ref")
    private String objectRef;

    @Column("relation_type")
    private String relationType;

    @Column("relation_status")
    private String relationStatus;

    @Column("coverage_percent")
    private BigDecimal coveragePercent;

    @Column("required")
    private boolean required;

    @Column("verified")
    private boolean verified;

    @Column("reviewer_id")
    private String reviewerId;

    @Column("reviewer_note")
    private String reviewerNote;

    @Column("metadata")
    private Json metadata;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
