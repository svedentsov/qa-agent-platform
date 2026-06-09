package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidator;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface ArtifactValidatorRepository extends ReactiveCrudRepository<ArtifactValidator, UUID> {

    Mono<ArtifactValidator> findByKey(String key);

    @Query("""
            SELECT * FROM artifact_validators
            WHERE status IN ('STABLE', 'EXPERIMENTAL')
            ORDER BY name ASC
            """)
    Flux<ArtifactValidator> findActiveOrderByName();

    @Query("""
            SELECT validator.*
            FROM agent_template_validators template_validator
            JOIN artifact_validators validator ON validator.id = template_validator.validator_id
            WHERE template_validator.template_id = :templateId
              AND template_validator.enabled = TRUE
              AND validator.status IN ('STABLE', 'EXPERIMENTAL')
            ORDER BY template_validator.sort_order ASC, validator.name ASC
            """)
    Flux<ArtifactValidator> findEnabledByTemplateId(@Param("templateId") UUID templateId);
}
