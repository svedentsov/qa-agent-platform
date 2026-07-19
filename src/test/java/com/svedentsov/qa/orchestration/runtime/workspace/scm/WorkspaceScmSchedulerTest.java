package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceScmSchedulerTest {

    @Test
    void runsBlockingOperationOnDedicatedBoundedScheduler() {
        AgentTaskWorkspaceScmProperties properties = new AgentTaskWorkspaceScmProperties();
        properties.setSchedulerThreads(1);
        properties.setSchedulerQueueCapacity(16);

        try (WorkspaceScmScheduler scheduler = new WorkspaceScmScheduler(properties)) {
            StepVerifier.create(scheduler.submit(() -> Thread.currentThread().getName()))
                .assertNext(name -> assertThat(name).startsWith("workspace-scm-"))
                .verifyComplete();
        }
    }
}
