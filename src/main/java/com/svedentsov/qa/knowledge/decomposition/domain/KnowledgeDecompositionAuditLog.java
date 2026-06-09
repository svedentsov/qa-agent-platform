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
@Table("knowledge_decomposition_audit_logs")
public class KnowledgeDecompositionAuditLog {

    @Id
    private UUID id;
    private UUID runId;
    private String actionType;
    private String actor;
    private String targetType;
    private UUID targetId;
    private String summary;
    @Builder.Default
    private Json payloadJson = Json.of("{}");

    @CreatedDate
    private OffsetDateTime createdAt;
}
