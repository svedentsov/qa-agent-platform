package com.svedentsov.qa.agentops.domain.signalcontract.entity;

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

@Table("agentops_signal_contract_versions")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsSignalContractVersion {

    @Id
    private UUID id;

    @Column("contract_id")
    private UUID contractId;

    @Column("version")
    private String version;

    @Column("version_order")
    private int versionOrder;

    @Column("lifecycle_status")
    private String lifecycleStatus;

    @Column("compatibility_status")
    private String compatibilityStatus;

    @Column("validation_status")
    private String validationStatus;

    @Column("json_schema")
    private Json jsonSchema;

    @Column("schema_hash")
    private String schemaHash;

    @Column("required_count")
    private int requiredCount;

    @Column("field_count")
    private int fieldCount;

    @Column("breaking_change_count")
    private int breakingChangeCount;

    @Column("previous_version_id")
    private UUID previousVersionId;

    @Column("change_summary")
    private Json changeSummary;

    @Column("published_at")
    private OffsetDateTime publishedAt;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;

    @Column("changed_by")
    private String changedBy;
}
