package com.svedentsov.qa.agentops.domain.signalusage.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_signal_domain_usage_rules")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsSignalDomainUsageRule {

    @Id
    private UUID id;

    @Column("signal_id")
    private UUID signalId;

    @Column("domain_code")
    private String domainCode;

    @Column("usage_status")
    private String usageStatus;

    @Column("priority")
    private int priority;

    @Column("override_reason")
    private String overrideReason;

    @Column("changed_by")
    private String changedBy;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
