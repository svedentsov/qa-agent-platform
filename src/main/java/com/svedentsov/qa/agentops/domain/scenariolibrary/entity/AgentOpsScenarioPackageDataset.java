package com.svedentsov.qa.agentops.domain.scenariolibrary.entity;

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

@Table("agentops_scenario_package_datasets")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScenarioPackageDataset {

    @Id
    private UUID id;

    @Column("package_id")
    private UUID packageId;

    @Column("code")
    private String code;

    @Column("name")
    private String name;

    @Column("kind")
    private String kind;

    @Column("role")
    private String role;

    @Column("version")
    private String version;

    @Column("status")
    private String status;

    @Column("records")
    private Integer records;

    @Column("source")
    private String source;

    @Column("metadata")
    private Json metadata;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
