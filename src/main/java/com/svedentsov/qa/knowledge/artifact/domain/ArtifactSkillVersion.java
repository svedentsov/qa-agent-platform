package com.svedentsov.qa.knowledge.artifact.domain;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("artifact_skill_versions")
public class ArtifactSkillVersion {

    @Id
    private UUID id;
    private UUID skillId;
    private String version;
    private String instruction;
    @Builder.Default
    private Json examplesJson = Json.of("[]");
    @Builder.Default
    private Json testsJson = Json.of("[]");
    private String changelog;
    @Builder.Default
    private String status = ArtifactContract.STATUS_STABLE;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
