package com.svedentsov.qa.agentops.infrastructure.scheduler;

import com.svedentsov.qa.agentops.application.config.AgentOpsAlertingProperties;
import com.svedentsov.qa.agentops.application.service.AgentOpsAlertEscalationProcessor;
import com.svedentsov.qa.agentops.application.service.AgentOpsAlertAutoCloseProcessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class AgentOpsAlertEscalationScheduler {

    private final AgentOpsAlertEscalationProcessor escalationProcessor;
    private final AgentOpsAlertAutoCloseProcessor autoCloseProcessor;
    private final AgentOpsAlertingProperties alertingProperties;

    @Scheduled(fixedDelayString = "${agentops.alerting.escalation-delay-ms:60000}")
    public void processDueEscalations() {
        escalationProcessor.processDueEscalations(alertingProperties.getEscalationBatchSize())
                .doOnNext(count -> {
                    if (count > 0) {
                        log.info("Processed {} AgentOps alert escalation steps", count);
                    }
                })
                .doOnError(error -> log.warn("Failed to process AgentOps alert escalations: {}", error.getMessage()))
                .onErrorComplete()
                .subscribe();
    }

    @Scheduled(fixedDelayString = "${agentops.alerting.auto-close-delay-ms:300000}")
    public void processAutoCloseRules() {
        autoCloseProcessor.processStaleAlerts(alertingProperties.getAutoCloseBatchSize())
                .doOnNext(count -> {
                    if (count > 0) {
                        log.info("Auto-closed {} stale AgentOps alerts", count);
                    }
                })
                .doOnError(error -> log.warn("Failed to process AgentOps alert auto-close rules: {}", error.getMessage()))
                .onErrorComplete()
                .subscribe();
    }
}
