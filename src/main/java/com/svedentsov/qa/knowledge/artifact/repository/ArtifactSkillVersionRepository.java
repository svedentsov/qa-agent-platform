package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactSkillVersion;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface ArtifactSkillVersionRepository extends ReactiveCrudRepository<ArtifactSkillVersion, UUID> {

    Mono<ArtifactSkillVersion> findBySkillIdAndVersion(UUID skillId, String version);

    Flux<ArtifactSkillVersion> findBySkillIdOrderByCreatedAtDesc(UUID skillId);

    @Query("""
            SELECT version.*
            FROM agent_template_skills template_skill
            JOIN artifact_skill_versions version ON version.id = COALESCE(
                template_skill.skill_version_id,
                (
                    SELECT latest.id
                    FROM artifact_skill_versions latest
                    WHERE latest.skill_id = template_skill.skill_id
                      AND latest.status IN ('STABLE', 'EXPERIMENTAL')
                    ORDER BY latest.version DESC
                    LIMIT 1
                )
            )
            WHERE template_skill.template_id = :templateId
              AND template_skill.skill_id = :skillId
              AND template_skill.enabled = TRUE
              AND version.status IN ('STABLE', 'EXPERIMENTAL')
            LIMIT 1
            """)
    Mono<ArtifactSkillVersion> findEnabledVersionByTemplateAndSkill(
            @Param("templateId") UUID templateId,
            @Param("skillId") UUID skillId);

    @Query("""
            SELECT version.*
            FROM agent_template_skills template_skill
            JOIN artifact_skill_versions version ON version.id = template_skill.skill_version_id
            WHERE template_skill.template_id = :templateId
              AND template_skill.enabled = TRUE
              AND version.status IN ('STABLE', 'EXPERIMENTAL')
            ORDER BY template_skill.sort_order ASC, version.version ASC
            """)
    Flux<ArtifactSkillVersion> findEnabledByTemplateId(@Param("templateId") UUID templateId);

    @Query("""
            SELECT * FROM artifact_skill_versions
            WHERE skill_id = :skillId
              AND status IN ('STABLE', 'EXPERIMENTAL')
            ORDER BY version DESC
            LIMIT 1
            """)
    Mono<ArtifactSkillVersion> findLatestActiveBySkillId(@Param("skillId") UUID skillId);
}
