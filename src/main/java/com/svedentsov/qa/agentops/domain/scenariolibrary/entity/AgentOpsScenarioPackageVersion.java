package com.svedentsov.qa.agentops.domain.scenariolibrary.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_scenario_package_versions")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScenarioPackageVersion {

    @Id
    private UUID id;

    @Column("package_id")
    private UUID packageId;

    @Column("version")
    private String version;

    @Column("change_type")
    private String changeType;

    @Column("actor")
    private String actor;

    @Column("summary")
    private String summary;

    @Column("metadata")
    private Json metadata;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;
}
