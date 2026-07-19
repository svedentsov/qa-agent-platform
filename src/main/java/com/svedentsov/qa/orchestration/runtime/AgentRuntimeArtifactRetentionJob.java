package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Component
@RequiredArgsConstructor
public class AgentRuntimeArtifactRetentionJob {

    private final AgentRuntimeArtifactStore artifactStore;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final OrchestrationTimeSource timeSource;

    @Scheduled(cron = "${app.agent-workflow.artifact-store.cleanup-cron:0 23 4 * * *}")
    public void cleanup() {
        Mono<Void> work = Mono.fromCallable(() -> artifactStore.auditInventory("artifact-retention-job"))
                .then(Mono.fromCallable(() -> artifactStore.deleteExpired(timeSource.now(), "artifact-retention-job")))
                .subscribeOn(Schedulers.boundedElastic())
                .then();
        backgroundSupervisor.launch("runtime-artifact-retention", work);
    }
}
