package com.svedentsov.qa.agentops.domain.evaluation.entity;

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

@Table("agentops_evaluation_models")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEvaluationModel {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("status")
    private String status;

    @Builder.Default
    @Column("applicability_scope")
    private String applicabilityScope = "all_projects";

    @Builder.Default
    @Column("response_language")
    private String responseLanguage = "any";

    @Builder.Default
    @Column("profile_kind")
    private String profileKind = "profile";

    @Builder.Default
    @Column("profile_code")
    private String profileCode = "universal-default";

    @Builder.Default
    @Column("domain_code")
    private String domainCode = "universal";

    @Column("inherits_from_model_id")
    private UUID inheritsFromModelId;

    @Builder.Default
    @Column("is_base_profile")
    private boolean baseProfile = false;

    @Builder.Default
    @Column("is_starred")
    private boolean starred = false;

    @Builder.Default
    @Column("override_count_cache")
    private int overrideCountCache = 0;

    @Builder.Default
    @Column("conflict_count_cache")
    private int conflictCountCache = 0;

    @Column("draft_version_id")
    private UUID draftVersionId;

    @Column("published_version_id")
    private UUID publishedVersionId;

    @Column("created_by")
    private String createdBy;

    @Column("last_changed_by")
    private String lastChangedBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    @Column("archived_at")
    private OffsetDateTime archivedAt;
}
