package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactSkill;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface ArtifactSkillRepository extends ReactiveCrudRepository<ArtifactSkill, UUID> {

    Mono<ArtifactSkill> findByKey(String key);

    @Query("""
            SELECT * FROM artifact_skills
            WHERE status IN ('STABLE', 'EXPERIMENTAL')
            ORDER BY name ASC
            """)
    Flux<ArtifactSkill> findActiveOrderByName();

    @Query("""
            SELECT skill.*
            FROM agent_template_skills template_skill
            JOIN artifact_skills skill ON skill.id = template_skill.skill_id
            WHERE template_skill.template_id = :templateId
              AND template_skill.enabled = TRUE
              AND skill.status IN ('STABLE', 'EXPERIMENTAL')
            ORDER BY template_skill.sort_order ASC, skill.name ASC
            """)
    Flux<ArtifactSkill> findEnabledByTemplateId(@Param("templateId") UUID templateId);
}
