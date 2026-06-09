package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.AgentTemplate;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface AgentTemplateRepository extends ReactiveCrudRepository<AgentTemplate, UUID> {

    @Query("""
            SELECT * FROM agent_templates
            WHERE enabled = TRUE
            ORDER BY name ASC
            """)
    Flux<AgentTemplate> findEnabledOrderByName();

    @Query("""
            SELECT * FROM agent_templates
            WHERE key = :key
              AND scope_type = 'GLOBAL'
            LIMIT 1
            """)
    Mono<AgentTemplate> findGlobalByKey(@Param("key") String key);

    @Query("""
            SELECT * FROM agent_templates
            WHERE enabled = TRUE
              AND key = ANY(:keys)
            ORDER BY name ASC
            """)
    Flux<AgentTemplate> findEnabledByKeys(@Param("keys") String[] keys);
}
