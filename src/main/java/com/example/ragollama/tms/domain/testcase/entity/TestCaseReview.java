package com.example.ragollama.tms.domain.testcase.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("test_case_reviews")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseReview {

    @Id
    private UUID id;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("draft_id")
    private UUID draftId;

    @Column("reviewer")
    private String reviewer;

    @Column("decision")
    private ReviewDecision decision;

    @Column("comments")
    private String comments;

    @Column("changes")
    private Json changesJson;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    public enum ReviewDecision {
        APPROVED, REJECTED, NEEDS_CHANGES
    }
}
