package com.svedentsov.qa.agentops.domain.signalcontract.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_signal_contracts")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsSignalContract {

    @Id
    private UUID id;

    @Column("code")
    private String code;

    @Column("display_name")
    private String displayName;

    @Column("description")
    private String description;

    @Column("source_id")
    private UUID sourceId;

    @Column("owner")
    private String owner;

    @Column("domain")
    private String domain;

    @Column("status")
    private String status;

    @Column("current_version_id")
    private UUID currentVersionId;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;

    @Column("changed_by")
    private String changedBy;
}
