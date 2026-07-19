package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillOperations;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(
        prefix = "app.agent-workflow.legacy-source-backfill",
        name = "startup-enabled",
        havingValue = "true",
        matchIfMissing = false
)
public class LegacySourceBackfillStartupRunner {

    private final LegacySourceBackfillOperations operationsService;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        backgroundSupervisor.launch(
                "legacy-source-backfill-startup",
                operationsService.triggerStartup().then()
        );
    }
}
