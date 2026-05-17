package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.application.config.AgentOpsAlertingProperties;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentAlert;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertEventAction;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentAlertRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsAlertEventActionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AgentOpsAlertAutoCloseProcessor {

    private final AgentAlertRepository alertRepository;
    private final AgentOpsAlertEventActionRepository actionRepository;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsAlertingProperties alertingProperties;

    public Mono<Integer> processStaleAlerts(int limit) {
        if (!alertingProperties.isStaleAutoCloseEnabled()) {
            return Mono.just(0);
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime inactiveBefore = now.minus(alertingProperties.getStaleInactivityWindow());
        return alertRepository.findStaleAutoCloseCandidates(now, inactiveBefore, Math.max(limit, 1))
                .concatMap(alert -> closeStaleAlert(alert, now, inactiveBefore))
                .reduce(0, Integer::sum);
    }

    private Mono<Integer> closeStaleAlert(AgentAlert alert, OffsetDateTime now, OffsetDateTime inactiveBefore) {
        alert.setStatus("RESOLVED");
        alert.setResolvedAt(now);
        alert.setResolvedBy(alertingProperties.getAutoCloseActor());
        alert.setEscalationCompleted(true);
        alert.setNextEscalationAt(null);
        alert.setSnoozedUntil(null);
        alert.setUpdatedAt(now);
        Map<String, Object> details = Map.of(
                "autoCloseRule", "stale_without_activity_24h",
                "inactiveBefore", inactiveBefore.toString(),
                "dedupeKey", String.valueOf(alert.getDedupeKey())
        );
        return alertRepository.save(alert)
                .flatMap(saved -> recordAction(saved, details))
                .thenReturn(1);
    }

    private Mono<AgentOpsAlertEventAction> recordAction(AgentAlert alert, Map<String, Object> details) {
        return actionRepository.save(AgentOpsAlertEventAction.builder()
                .alertId(alert.getId())
                .actionType("auto_closed")
                .actionStatus("completed")
                .actor(alertingProperties.getAutoCloseActor())
                .comment("Оповещение закрыто по правилу отсутствия активности 24 часа")
                .details(jsonService.toJson(details))
                .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build());
    }
}
