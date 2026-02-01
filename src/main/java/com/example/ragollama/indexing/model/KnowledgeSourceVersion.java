package com.example.ragollama.indexing.model;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.Map;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("knowledge_source_versions")
public class KnowledgeSourceVersion {
    @Id
    private Integer id;

    @NotNull
    @Column("document_id")
    private String documentId;

    @NotNull
    @Column("source_name")
    private String sourceName;

    @Column("source_metadata")
    private Map<String, Object> sourceMetadata;

    @CreatedDate
    @Column("ingested_at")
    private OffsetDateTime ingestedAt;
}
