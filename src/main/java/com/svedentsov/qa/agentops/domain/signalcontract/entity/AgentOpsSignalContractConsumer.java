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

@Table("agentops_signal_contract_consumers")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsSignalContractConsumer {

    @Id
    private UUID id;

    @Column("contract_id")
    private UUID contractId;

    @Column("version_id")
    private UUID versionId;

    @Column("consumer_type")
    private String consumerType;

    @Column("consumer_id")
    private UUID consumerId;

    @Column("consumer_code")
    private String consumerCode;

    @Column("consumer_name")
    private String consumerName;

    @Column("relation_role")
    private String relationRole;

    @Column("impact_level")
    private String impactLevel;

    @Column("requires_update")
    private boolean requiresUpdate;

    @Column("details")
    private Json details;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
