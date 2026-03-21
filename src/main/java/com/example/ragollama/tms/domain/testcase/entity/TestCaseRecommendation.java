package com.example.ragollama.tms.domain.testcase.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("test_case_recommendations")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TestCaseRecommendation {

    @Id
    private UUID id;

    @Column("source_test_case_id")
    private UUID sourceTestCaseId;

    @Column("recommended_test_case_id")
    private UUID recommendedTestCaseId;

    @Column("project_id")
    private UUID projectId;

    @Column("recommendation_type")
    private String recommendationType;

    @Column("confidence_score")
    private Float confidenceScore;

    @Column("reason")
    private String reason;

    @Column("generated_by_agent")
    private String generatedByAgent;

    @Column("is_relevant")
    private Boolean isRelevant;

    @Column("feedback_note")
    private String feedbackNote;

    @Column("created_at")
    private OffsetDateTime createdAt;

    public enum RecommendationType {
        SIMILAR,
        RELATED,
        BLOCKING,
        DEPENDENT,
        ALTERNATIVE
    }
}
