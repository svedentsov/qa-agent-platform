package com.svedentsov.qa.knowledge.domain;

import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("knowledge_pages")
public class KnowledgePage {
    @Id
    private UUID id;
    private String title;
    private String content;
    private String status;
    private String errorMessage;

    // Версионирование
    private Integer version;

    @Version
    @Column("edit_revision")
    private Long editRevision;

    private UUID previousVersionId;
    private UUID spaceId;
    private String changeDescription;
    private UUID sourceFileId;
    private String sourceOwnerId;
    private UUID ownerUserId;
    private io.r2dbc.postgresql.codec.Json artifactPayloadJson;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
