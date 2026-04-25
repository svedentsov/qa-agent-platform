package com.svedentsov.qa.agentops.domain.sourcehealth.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_signal_sources")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsSignalSource {

    @Id
    private UUID id;

    @Column("code")
    private String code;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("source_type")
    private String sourceType;

    @Column("owner")
    private String owner;

    @Column("schema_version")
    private String schemaVersion;

    @Column("is_active")
    private boolean active;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
