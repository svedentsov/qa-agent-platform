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

@Table("agentops_signal_contract_validation_runs")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsSignalContractValidationRun {

    @Id
    private UUID id;

    @Column("contract_id")
    private UUID contractId;

    @Column("version_id")
    private UUID versionId;

    @Column("run_scope")
    private String runScope;

    @Column("status")
    private String status;

    @Column("error_count")
    private int errorCount;

    @Column("warning_count")
    private int warningCount;

    @Column("sample_size")
    private int sampleSize;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @Column("created_by")
    private String createdBy;

    @Column("context")
    private Json context;
}
