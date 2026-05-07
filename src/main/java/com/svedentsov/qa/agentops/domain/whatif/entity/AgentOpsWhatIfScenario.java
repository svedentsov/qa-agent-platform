package com.svedentsov.qa.agentops.domain.whatif.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_what_if_scenarios")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsWhatIfScenario {

    @Id
    private UUID id;

    @Column("model_version_id")
    private UUID modelVersionId;

    @Column("project_id")
    private UUID projectId;

    @Column("agent_name")
    private String agentName;

    @Column("agent_level")
    private String agentLevel;

    @Column("source_run_id")
    private UUID sourceRunId;

    @Column("name")
    private String name;

    @Column("request_payload")
    private Json requestPayload;

    @Column("response_summary")
    private Json responseSummary;

    @Column("total_score")
    private BigDecimal totalScore;

    @Column("verdict")
    private String verdict;

    @Column("created_by")
    private String createdBy;

    @Column("created_at")
    private OffsetDateTime createdAt;
}
