package com.svedentsov.qa.shared.task.model;

import com.svedentsov.qa.shared.task.TaskStatus;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("async_tasks")
public class AsyncTask {

    @Id
    private UUID id;

    @Column("session_id")
    private UUID sessionId;

    @NotNull
    @Column
    private TaskStatus status;

    @Column("error_message")
    private String errorMessage;

    @Column("actor_user_id")
    private UUID actorUserId;

    @Column("authorization_stamp")
    private String authorizationStamp;

    @Column("required_permission")
    private String requiredPermission;

    @Column("resource_scope_type")
    private String resourceScopeType;

    @Column("resource_scope_id")
    private String resourceScopeId;

    @Column("authorization_captured_at")
    private OffsetDateTime authorizationCapturedAt;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    public void markAsFailed(String message) {
        this.status = TaskStatus.FAILED;
        this.errorMessage = message;
    }
}
