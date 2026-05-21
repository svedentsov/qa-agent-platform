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

@Table("agentops_signal_contract_validation_results")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsSignalContractValidationResult {

    @Id
    private UUID id;

    @Column("run_id")
    private UUID runId;

    @Column("severity")
    private String severity;

    @Column("field_path")
    private String fieldPath;

    @Column("message")
    private String message;

    @Column("expected_value")
    private Json expectedValue;

    @Column("actual_value")
    private Json actualValue;

    @Column("sample_ref")
    private String sampleRef;

    @Column("created_at")
    private OffsetDateTime createdAt;
}
