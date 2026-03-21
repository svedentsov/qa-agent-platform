package com.example.ragollama.tms.domain.testcase.entity;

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

@Table("test_case_sources")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseSource {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("source_type")
    private SourceType sourceType;

    @Column("confluence_url")
    private String confluenceUrl;

    @Column("confluence_page_id")
    private String confluencePageId;

    @Column("knowledge_page_id")
    private String knowledgePageId;

    @Column("title")
    private String title;

    @Column("content")
    private String content;

    @Column("content_hash")
    private String contentHash;

    @Column("extracted_at")
    private OffsetDateTime extractedAt;

    @Column("created_by")
    private String createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    public enum SourceType {
        CONFLUENCE, MANUAL, FILE, KNOWLEDGE_PAGE
    }
}
