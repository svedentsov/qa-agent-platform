package com.svedentsov.qa.agentops.domain.lineage.entity;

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

@Table("agentops_evidence_artifacts")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEvidenceArtifact {

    @Id
    private UUID id;

    @Column("run_id")
    private UUID runId;

    @Column("artifact_type")
    private String artifactType;

    @Column("name")
    private String name;

    @Column("uri")
    private String uri;

    @Column("content_hash")
    private String contentHash;

    @Column("metadata")
    private Json metadata;

    @Column("created_at")
    private OffsetDateTime createdAt;
}
