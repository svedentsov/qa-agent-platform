package com.example.ragollama.tms.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("test_case_pairs")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TestCasePair {

    @Id
    private UUID id;

    @Column("primary_test_case_id")
    private UUID primaryTestCaseId;

    @Column("paired_test_case_id")
    private UUID pairedTestCaseId;

    @Column("project_id")
    private UUID projectId;

    @Column("pair_type")
    private String pairType;

    @Column("similarity_score")
    private Float similarityScore;

    @Column("reason")
    private String reason;

    @Column("is_active")
    private Boolean isActive;

    @Column("created_by_agent")
    private String createdByAgent;

    @Column("created_at")
    private OffsetDateTime createdAt;

    public enum PairType {
        REGRESSION,
        DEPENDENCY,
        SIMILAR,
        COMPLEMENTARY
    }
}
