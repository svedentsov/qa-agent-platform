package com.example.ragollama.tms.domain.testcase.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("test_case_jira_links")
public class TestCaseJiraLink {

    @Id
    private UUID id;

    private UUID testCaseId;
    private UUID projectId;

    // Jira details
    private String jiraIssueKey;
    private String jiraIssueType;
    private String jiraStatus;
    private String jiraPriority;
    private String jiraUrl;

    // Link type
    private String linkType; // BLOCKED_BY, VALIDATES, COVERS, DUPLICATES

    // Sync status
    private String syncStatus; // SYNCED, PENDING, ERROR
    private OffsetDateTime lastSyncAt;
    private String syncError;

    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public enum LinkType {
        BLOCKED_BY,
        VALIDATES,
        COVERS,
        DUPLICATES
    }
}
