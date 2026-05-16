package com.svedentsov.qa.agentops.domain.alerting.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_escalation_steps")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEscalationStep {

    @Id
    private UUID id;

    @Column("chain_id")
    private UUID chainId;

    @Column("step_number")
    private int stepNumber;

    @Column("title")
    private String title;

    @Column("target_type")
    private String targetType;

    @Column("target")
    private String target;

    @Column("wait_minutes")
    private int waitMinutes;

    @Column("action_type")
    private String actionType;

    @Column("is_terminal")
    private boolean terminal;

    @Column("sort_order")
    private int sortOrder;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
