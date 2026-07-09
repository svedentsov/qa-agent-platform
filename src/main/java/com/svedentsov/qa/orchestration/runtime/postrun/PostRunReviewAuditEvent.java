package com.svedentsov.qa.orchestration.runtime.postrun;

import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Описывает вложенный компонент Post Run Review Audit Event, используемый в контуре post-run анализа agent runtime.
 */
@Getter
@Setter
@Table("agent_post_run_review_audit_events")
public class PostRunReviewAuditEvent {

    @Id
    private UUID id;
    private UUID reviewId;
    private String eventType;
    private String actor;
    private String reason;
    private String detailsJson;
    private Instant createdAt;
}
