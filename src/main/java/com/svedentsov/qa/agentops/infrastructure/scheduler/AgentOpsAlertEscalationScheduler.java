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
                        log.info("Обработано шагов эскалации оповещений AgentOps: {}", count);
                    }
                })
                .doOnError(error -> log.warn("Не удалось обработать эскалации оповещений AgentOps: {}", error.getMessage()))
                .onErrorComplete()
                .subscribe();
    }

    @Scheduled(fixedDelayString = "${agentops.alerting.auto-close-delay-ms:300000}")
    public void processAutoCloseRules() {
        autoCloseProcessor.processStaleAlerts(alertingProperties.getAutoCloseBatchSize())
                .doOnNext(count -> {
                    if (count > 0) {
                        log.info("Автоматически закрыто устаревших оповещений AgentOps: {}", count);
                    }
                })
                .doOnError(error -> log.warn("Не удалось обработать правила авто-закрытия оповещений AgentOps: {}", error.getMessage()))
                .onErrorComplete()
                .subscribe();
    }
}
