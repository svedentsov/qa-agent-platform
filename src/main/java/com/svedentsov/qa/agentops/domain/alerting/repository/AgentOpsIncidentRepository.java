package com.svedentsov.qa.agentops.domain.alerting.repository;

import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsIncident;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsIncidentRepository extends ReactiveCrudRepository<AgentOpsIncident, UUID> {

    Mono<AgentOpsIncident> findByAlertId(UUID alertId);

    @Query("""
            SELECT COALESCE(MAX(CAST(SUBSTRING(incident_key FROM '([0-9]+)$') AS INTEGER)), 0)
            FROM agentops_incidents
            WHERE incident_key LIKE :prefix || '%'
            """)
    Mono<Integer> maxSequenceForPrefix(String prefix);
}
