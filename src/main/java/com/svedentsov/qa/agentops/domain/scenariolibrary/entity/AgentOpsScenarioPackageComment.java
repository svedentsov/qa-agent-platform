package com.svedentsov.qa.agentops.domain.scenariolibrary.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_scenario_package_comments")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScenarioPackageComment {

    @Id
    private UUID id;

    @Column("package_id")
    private UUID packageId;

    @Column("author_id")
    private String authorId;

    @Column("author_name")
    private String authorName;

    @Column("author_role")
    private String authorRole;

    @Column("comment_type")
    private String commentType;

    @Column("parent_comment_id")
    private UUID parentCommentId;

    @Column("body")
    private String body;

    @Column("resolved")
    private boolean resolved;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
