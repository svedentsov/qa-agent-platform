package com.svedentsov.qa.knowledge.artifact.domain;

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
@Table("artifact_citations")
public class ArtifactCitation {

    public static final String SOURCE_TYPE_PAGE = "PAGE";
    public static final String SOURCE_TYPE_FILE = "FILE";
    public static final String SOURCE_TYPE_FRAGMENT = "FRAGMENT";

    @Id
    private UUID id;
    private UUID artifactId;
    private String artifactFieldPath;
    private String sourceType;
    private UUID sourcePageId;
    private UUID sourceFileId;
    private UUID analysisFragmentId;
    private String sourceFragmentKey;
    private String sourcePath;
    private String sourceSnippet;
    private Double confidence;

    @CreatedDate
    private OffsetDateTime createdAt;
}
