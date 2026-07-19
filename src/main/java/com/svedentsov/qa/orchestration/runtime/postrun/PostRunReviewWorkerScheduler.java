package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "app.agent-runtime.post-run-review",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = false
)
class PostRunReviewWorkerScheduler {

    private final PostRunReviewWorker worker;
    private final PostRunReviewProperties properties;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final AtomicBoolean polling = new AtomicBoolean();

    @Scheduled(fixedDelayString = "${app.agent-runtime.post-run-review.poll-delay-ms:1000}")
    public void poll() {
        if (!properties.isAsyncEnabled() || !polling.compareAndSet(false, true)) {
            return;
        }
        try {
            backgroundSupervisor.launch(
                    "post-run-review-worker-poll",
                    worker.pollOnce().doFinally(ignored -> polling.set(false)).then()
            );
        } catch (RuntimeException error) {
            polling.set(false);
            throw error;
        }
    }
}
