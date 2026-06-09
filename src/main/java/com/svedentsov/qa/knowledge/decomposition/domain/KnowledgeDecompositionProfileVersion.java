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
@Table("knowledge_decomposition_profile_versions")
public class KnowledgeDecompositionProfileVersion {

    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_ARCHIVED = "ARCHIVED";

    @Id
    private UUID id;
    private UUID profileId;
    private Integer version;
    @Builder.Default
    private Json configJson = Json.of("{}");
    @Builder.Default
    private String status = STATUS_DRAFT;
    private String createdBy;

    @CreatedDate
    private OffsetDateTime createdAt;
}
