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
@Table("agent_testbench_artifacts")
public class TestbenchArtifact {

    @Id
    private UUID id;
    private UUID runId;
    private String artifactType;
    private String title;
    private String internalUri;
    private Json metadata;
    private OffsetDateTime createdAt;
}
