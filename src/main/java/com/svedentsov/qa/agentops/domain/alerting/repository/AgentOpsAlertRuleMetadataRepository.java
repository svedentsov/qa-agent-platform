package com.svedentsov.qa.agentops.domain.alerting.repository;

import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertRuleMetadata;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsAlertRuleMetadataRepository extends ReactiveCrudRepository<AgentOpsAlertRuleMetadata, UUID> {

    @Query("""
            SELECT *
            FROM agentops_alert_rule_metadata
            WHERE (:projectId IS NULL OR project_id IS NULL OR project_id = :projectId)
            ORDER BY updated_at DESC, display_name ASC
            """)
    Flux<AgentOpsAlertRuleMetadata> findForWorkspace(UUID projectId);

    Mono<AgentOpsAlertRuleMetadata> findBySourceTypeAndSourceRuleId(String sourceType, UUID sourceRuleId);

    Mono<AgentOpsAlertRuleMetadata> findBySourceTypeAndSourceCode(String sourceType, String sourceCode);
}
