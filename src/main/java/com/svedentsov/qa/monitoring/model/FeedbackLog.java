package com.svedentsov.qa.monitoring.model;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@ToString
@EqualsAndHashCode(of = "id")
@Table("feedback_log")
public class FeedbackLog {

    @Id
    private UUID id;

    @NotNull
    @Column("request_id")
    private String requestId;

    /** Null is retained only for historical rows whose project is unknown. */
    @NotNull
    @Column("project_id")
    private UUID projectId;

    @NotNull
    @Column("is_helpful")
    private Boolean isHelpful;

    @Column("user_comment")
    private String userComment;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;
}
