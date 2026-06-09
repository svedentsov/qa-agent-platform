package com.svedentsov.qa.knowledge.analysis.domain;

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
@Table("knowledge_analysis_fragment_relations")
public class KnowledgeAnalysisFragmentRelation {

    @Id
    private UUID id;
    private UUID runId;
    private UUID sourceFragmentId;
    private UUID targetFragmentId;
    private String relationType;
    private Double confidence;
    private String reason;

    @CreatedDate
    private OffsetDateTime createdAt;
}
