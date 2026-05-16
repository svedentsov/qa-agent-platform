package com.svedentsov.qa.agentops.infrastructure.scheduler;

import com.svedentsov.qa.agentops.application.service.AgentOpsAlertEscalationProcessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class AgentOpsAlertEscalationScheduler {

    private final AgentOpsAlertEscalationProcessor escalationProcessor;

    @Scheduled(fixedDelayString = "${agentops.alerting.escalation-delay-ms:60000}")
    public void processDueEscalations() {
        escalationProcessor.processDueEscalations(50)
                .doOnNext(count -> {
                    if (count > 0) {
                        log.info("Processed {} AgentOps alert escalation steps", count);
                    }
                })
                .doOnError(error -> log.warn("Failed to process AgentOps alert escalations: {}", error.getMessage()))
                .onErrorComplete()
                .subscribe();
    }
}
