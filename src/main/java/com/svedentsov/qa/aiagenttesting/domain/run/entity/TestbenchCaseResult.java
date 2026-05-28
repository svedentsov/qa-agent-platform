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
@Table("agent_testbench_case_results")
public class TestbenchCaseResult {

    @Id
    private UUID id;
    private UUID runId;
    private String caseKey;
    private String title;
    private String status;
    private Double score;
    private Double latencyMs;
    private Double costUsd;
    private Json requestPayload;
    private Json responsePayload;
    private Json metadata;
    private Integer sortOrder;
    private OffsetDateTime createdAt;
}
