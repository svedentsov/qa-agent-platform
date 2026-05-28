package com.svedentsov.qa.aiagenttesting.domain.run.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_testbench_baselines")
public class TestbenchBaseline {

    @Id
    private UUID id;
    private String agentName;
    private UUID scenarioId;
    private UUID scenarioVersionId;
    private UUID runId;
    private String baselineVersion;
    private String status;
    private String approvedBy;
    private OffsetDateTime approvedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
