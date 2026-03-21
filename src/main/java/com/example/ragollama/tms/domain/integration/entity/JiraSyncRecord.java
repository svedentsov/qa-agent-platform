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

@Table("jira_sync_records")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JiraSyncRecord {

    @Id
    private UUID id;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("jira_issue_key")
    private String jiraIssueKey;

    @Column("jira_issue_id")
    private String jiraIssueId;

    @Column("project_key")
    private String projectKey;

    @Column("last_sync_status")
    private SyncStatus lastSyncStatus;

    @Column("last_sync_time")
    private OffsetDateTime lastSyncTime;

    @Column("last_sync_message")
    private String lastSyncMessage;

    @Column("local_modified_at")
    private OffsetDateTime localModifiedAt;

    @Column("remote_modified_at")
    private OffsetDateTime remoteModifiedAt;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    public enum SyncStatus {
        SYNCED, PENDING, CONFLICT, FAILED, NOT_LINKED
    }
}
