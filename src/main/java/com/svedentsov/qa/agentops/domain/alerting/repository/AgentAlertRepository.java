package com.svedentsov.qa.agentops.domain.alerting.repository;

import com.svedentsov.qa.agentops.domain.alerting.entity.AgentAlert;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

public interface AgentAlertRepository extends ReactiveCrudRepository<AgentAlert, UUID> {

    @Query("""
            SELECT *
            FROM agent_alerts
            WHERE (:agentName IS NULL OR agent_name = :agentName)
              AND (:severity IS NULL OR LOWER(severity) = :severity)
              AND (:status IS NULL OR LOWER(status) = :status)
              AND (:projectId IS NULL OR project_id IS NULL OR project_id = :projectId)
            ORDER BY triggered_at DESC
            LIMIT :limit
            """)
    Flux<AgentAlert> findRecent(String agentName, String severity, String status, UUID projectId, int limit);

    @Query("""
            SELECT *
            FROM agent_alerts
            WHERE dedupe_key = :dedupeKey
              AND status IN ('ACTIVE', 'ACKNOWLEDGED')
            ORDER BY triggered_at DESC
            LIMIT 1
            """)
    Mono<AgentAlert> findOpenByDedupeKey(String dedupeKey);

    @Query("""
            SELECT *
            FROM agent_alerts
            WHERE status = 'ACTIVE'
              AND escalation_completed = FALSE
              AND next_escalation_at IS NOT NULL
              AND next_escalation_at <= :now
              AND (snoozed_until IS NULL OR snoozed_until <= :now)
            ORDER BY next_escalation_at ASC
            LIMIT :limit
            """)
    Flux<AgentAlert> findDueEscalations(OffsetDateTime now, int limit);

    @Query("""
            SELECT *
            FROM agent_alerts
            WHERE scorecard_id = :scorecardId
            ORDER BY triggered_at DESC
            """)
    Flux<AgentAlert> findByScorecardId(UUID scorecardId);
}
