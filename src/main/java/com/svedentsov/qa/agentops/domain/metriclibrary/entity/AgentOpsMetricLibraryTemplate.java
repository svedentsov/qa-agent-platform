package com.svedentsov.qa.agentops.domain.metriclibrary.entity;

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

@Table("agentops_metric_library_templates")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsMetricLibraryTemplate {

    @Id
    private UUID id;

    @Column("code")
    private String code;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("status")
    private String status;

    @Column("version")
    private String version;

    @Column("recommended")
    private boolean recommended;

    @Column("supported_agent_types")
    private Json supportedAgentTypes;

    @Column("template_config")
    private Json templateConfig;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
