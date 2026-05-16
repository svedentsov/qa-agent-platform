package com.svedentsov.qa.agentops.domain.alerting.repository;

import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertEventAction;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsAlertEventActionRepository extends ReactiveCrudRepository<AgentOpsAlertEventAction, UUID> {

    Flux<AgentOpsAlertEventAction> findByAlertIdOrderByCreatedAtDesc(UUID alertId);

    @Query("""
            SELECT *
            FROM agentops_alert_event_actions
            WHERE alert_id = ANY(:alertIds)
            ORDER BY created_at DESC
            """)
    Flux<AgentOpsAlertEventAction> findByAlertIds(UUID[] alertIds);
}
