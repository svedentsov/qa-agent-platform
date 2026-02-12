package com.example.ragollama.testcases.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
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

    // JSON поле - будет обрабатываться через конвертер
    @Column("draft_items")
    private String draftItemsJson;

    @Column("generated_by_agent")
    private String generatedByAgent;

    @Builder.Default
    @Column("human_reviewed")
    private boolean humanReviewed = false;

    @Column("reviewed_by")
    private String reviewedBy;

    @Column("reviewed_at")
    private Instant reviewedAt;

    @Column("review_comments")
    private String reviewComments;

    @CreatedDate
    @Column("created_at")
    private Instant createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private Instant updatedAt;

    public enum DraftStatus {
        DRAFT, REVIEWING, APPROVED, REJECTED
    }

    // Вложенный класс для draft item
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
