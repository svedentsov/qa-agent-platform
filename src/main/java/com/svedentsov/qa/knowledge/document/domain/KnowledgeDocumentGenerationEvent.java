package com.svedentsov.qa.knowledge.document.domain;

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
@Table("knowledge_document_generation_events")
public class KnowledgeDocumentGenerationEvent {

    @Id
    private UUID id;
    private UUID runId;
    private UUID itemId;
    private String eventType;
    private String message;
    @Builder.Default
    private Json payloadJson = Json.of("{}");

    @CreatedDate
    private OffsetDateTime createdAt;
}
