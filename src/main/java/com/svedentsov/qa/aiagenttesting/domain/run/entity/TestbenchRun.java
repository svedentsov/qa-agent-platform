package com.svedentsov.qa.aiagenttesting.domain.run.entity;

import io.r2dbc.postgresql.codec.Json;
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
@Table("agent_testbench_runs")
public class TestbenchRun {

    @Id
    private UUID id;
    private String agentName;
    private UUID scenarioVersionId;
    private UUID runSetId;
    private String status;
    private String verdict;
    private Integer progress;
    private String currentStage;
    private Json inputPayload;
    private String renderedPrompt;
    private String rawModelOutput;
    private Json parsedOutput;
    private Json trace;
    private Json metrics;
    private String errorMessage;
    private UUID baselineId;
    private OffsetDateTime startedAt;
    private OffsetDateTime completedAt;
    private String createdBy;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
