package com.svedentsov.qa.agentops.domain.evaluation.entity;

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

@Table("agentops_evaluation_profile_agent_types")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEvaluationProfileAgentType {

    @Id
    private UUID id;

    @Column("model_id")
    private UUID modelId;

    @Column("agent_type")
    private String agentType;

    @Builder.Default
    @Column("is_supported")
    private boolean supported = true;

    @Column("added_by")
    private String addedBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;
}
