package com.svedentsov.qa.orchestration.stream;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import lombok.RequiredArgsConstructor;
import com.svedentsov.qa.orchestration.config.AssistantEventStreamProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@RequiredArgsConstructor
public class AssistantEventStreamReconciler {

    private final AssistantEventStreamService service;
    private final OrchestrationBackgroundProcessSupervisor supervisor;
    private final AssistantEventStreamProperties properties;

    @Scheduled(fixedDelayString = "${app.assistant-event-stream.reconcile-delay-ms:60000}")
    public void reconcile() {
        supervisor.launch("assistant-event-stream-reconcile",
                service.reconcileStale(Duration.ofSeconds(properties.staleAfterSeconds())));
    }
}
