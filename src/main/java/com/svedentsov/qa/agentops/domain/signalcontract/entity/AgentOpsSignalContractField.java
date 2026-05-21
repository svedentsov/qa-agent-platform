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

@Table("agentops_signal_contract_fields")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsSignalContractField {

    @Id
    private UUID id;

    @Column("version_id")
    private UUID versionId;

    @Column("field_path")
    private String fieldPath;

    @Column("field_name")
    private String fieldName;

    @Column("parent_path")
    private String parentPath;

    @Column("json_type")
    private String jsonType;

    @Column("format")
    private String format;

    @Column("is_required")
    private boolean required;

    @Column("nullable")
    private boolean nullable;

    @Column("enum_values")
    private Json enumValues;

    @Column("description")
    private String description;

    @Column("source_signal_id")
    private UUID sourceSignalId;

    @Column("source_signal_code")
    private String sourceSignalCode;

    @Column("sort_order")
    private int sortOrder;

    @Column("created_at")
    private OffsetDateTime createdAt;
}
