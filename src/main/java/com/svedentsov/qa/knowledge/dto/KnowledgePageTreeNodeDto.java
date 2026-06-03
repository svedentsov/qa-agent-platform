package com.svedentsov.qa.knowledge.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class KnowledgePageTreeNodeDto {
    private UUID id;
    private UUID spaceId;
    private UUID parentId;
    private String itemType;
    private UUID itemId;
    private String title;
    private String status;
    private String errorMessage;
    private Integer sortOrder;
    private Long size;
    private UUID sourceFileId;
    private UUID sourcePageId;
    private String sourceFragmentType;
    private Boolean testModelSource;
    private String requirementType;
    private String requirementPriority;
    private Double classificationConfidence;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    @Builder.Default
    private List<KnowledgePageTreeNodeDto> children = new ArrayList<>();
}
