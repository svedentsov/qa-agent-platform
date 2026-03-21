package com.example.ragollama.tms.domain.integration.entity;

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
import java.util.UUID;

@Table("test_case_projects")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseProject {

    @Id
    private UUID id;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("confluence_url")
    private String confluenceUrl;

    @Column("jira_project_key")
    private String jiraProjectKey;

    @Builder.Default
    @Column("status")
    private ProjectStatus status = ProjectStatus.ACTIVE;

    @Builder.Default
    @Column("sort_order")
    private Integer sortOrder = 0;

    @Column("created_by")
    private String createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    public enum ProjectStatus {
        ACTIVE, ARCHIVED
    }
}
