package com.svedentsov.qa.knowledge.decomposition.domain;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("knowledge_decomposition_run_events")
public class KnowledgeDecompositionRunEvent {

    @Id
    private UUID id;
    private UUID runId;
    private String stage;
    private String status;
    private String message;
    @Builder.Default
    private Json payloadJson = Json.of("{}");

    @CreatedDate
    private OffsetDateTime createdAt;
}
