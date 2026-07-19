package com.svedentsov.qa.orchestration.conversation.projection;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(
        prefix = "app.agent-workflow.conversation-projection",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = false
)
class ConversationProjectionScheduler {

    private final ConversationProjectionDispatcher dispatcher;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final AtomicBoolean polling = new AtomicBoolean();

    public ConversationProjectionScheduler(
            ConversationProjectionDispatcher dispatcher,
            OrchestrationBackgroundProcessSupervisor backgroundSupervisor
    ) {
        this.dispatcher = dispatcher;
        this.backgroundSupervisor = backgroundSupervisor;
    }

    /** Imperative scheduling is the single explicit subscription boundary for projection work. */
    @Scheduled(fixedDelayString = "${app.agent-workflow.conversation-projection.poll-delay-ms:500}")
    public void poll() {
        if (!polling.compareAndSet(false, true)) {
            return;
        }
        backgroundSupervisor.launch(
                "conversation-projection-poll",
                dispatcher.dispatchBatch(25)
                        .then()
                        .doFinally(ignored -> polling.set(false)));
    }
}
