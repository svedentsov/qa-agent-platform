package com.svedentsov.qa.agentops.domain.alerting.repository;

import com.svedentsov.qa.agentops.domain.alerting.entity.AlertNotification;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AlertNotificationRepository extends ReactiveCrudRepository<AlertNotification, UUID> {

    Flux<AlertNotification> findByAlertIdOrderBySentAtDesc(UUID alertId);

    @Query("""
            SELECT *
            FROM alert_notifications
            WHERE alert_id = ANY(:alertIds)
            ORDER BY sent_at DESC
            """)
    Flux<AlertNotification> findByAlertIds(UUID[] alertIds);
}
