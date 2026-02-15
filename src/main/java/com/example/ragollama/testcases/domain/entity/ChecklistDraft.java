package com.example.ragollama.testcases.domain.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Table("test_case_checklist_drafts")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChecklistDraft {

    @Id
    private UUID id;

    @Column("source_id")
    private UUID sourceId;

    @Column("project_id")
    private UUID projectId;

    @Builder.Default
    @Column("status")
    private DraftStatus status = DraftStatus.DRAFT;

    // Используем Json для корректного маппинга JSONB в R2DBC Postgres
    @Column("draft_items")
    private Json draftItemsJson;

    @Column("generated_by_agent")
    private String generatedByAgent;

    @Builder.Default
    @Column("human_reviewed")
    private boolean humanReviewed = false;

    @Column("reviewed_by")
    private String reviewedBy;

    @Column("reviewed_at")
    private OffsetDateTime reviewedAt;

    @Column("review_comments")
    private String reviewComments;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    public enum DraftStatus {
        DRAFT, REVIEWING, APPROVED, REJECTED
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DraftItem {
        private String id;
        private String title;
        private String description;
        private String priority;
        private List<String> tags;
    }
}
