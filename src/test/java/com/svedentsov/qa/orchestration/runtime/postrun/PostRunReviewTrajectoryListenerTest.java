package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectorySavedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostRunReviewTrajectoryListenerTest {

    private PostRunReviewProperties properties;
    private PostRunReviewTrajectoryRequestFactory requestFactory;
    private PostRunReviewOrchestrator orchestrator;
    private PostRunReviewTrajectoryListener listener;

    @BeforeEach
    void setUp() {
        properties = new PostRunReviewProperties();
        requestFactory = mock(PostRunReviewTrajectoryRequestFactory.class);
        orchestrator = mock(PostRunReviewOrchestrator.class);
        listener = new PostRunReviewTrajectoryListener(properties, requestFactory, orchestrator);
    }

    @Test
    void skipsWhenFeatureDisabled() {
        properties.setEnabled(false);
        listener.onTrajectorySaved(new AgentRuntimeTrajectorySavedEvent(agentTrajectory()));

        verifyNoInteractions(requestFactory, orchestrator);
    }

    @Test
    void skipsNonAgentTrajectory() {
        properties.setEnabled(true);
        AgentRuntimeTrajectory trajectory = agentTrajectory();
        trajectory.setInteractionMode("CHAT");

        listener.onTrajectorySaved(new AgentRuntimeTrajectorySavedEvent(trajectory));

        verifyNoInteractions(requestFactory, orchestrator);
    }

    @Test
    void dispatchesAgentTrajectory() {
        properties.setEnabled(true);
        AgentRuntimeTrajectory trajectory = agentTrajectory();
        PostRunReviewRequest request = request(trajectory.getId());
        PostRunReviewRecord record = new PostRunReviewRecord();
        record.setId(UUID.randomUUID());
        record.setStatus(PostRunReviewStatus.COMPLETED.name());
        when(requestFactory.isNoAgentScheduledTrace(trajectory)).thenReturn(false);
        when(requestFactory.fromTrajectory(trajectory)).thenReturn(request);
        when(orchestrator.dispatchAndRun(request)).thenReturn(Mono.just(record));

        listener.onTrajectorySaved(new AgentRuntimeTrajectorySavedEvent(trajectory));

        verify(requestFactory).fromTrajectory(trajectory);
        verify(orchestrator).dispatchAndRun(request);
    }

    @Test
    void skipsNoAgentScheduledTrace() {
        properties.setEnabled(true);
        AgentRuntimeTrajectory trajectory = agentTrajectory();
        when(requestFactory.isNoAgentScheduledTrace(trajectory)).thenReturn(true);

        listener.onTrajectorySaved(new AgentRuntimeTrajectorySavedEvent(trajectory));

        verify(requestFactory).isNoAgentScheduledTrace(trajectory);
        verifyNoInteractions(orchestrator);
    }

    private AgentRuntimeTrajectory agentTrajectory() {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(UUID.randomUUID());
        trajectory.setInteractionMode("AGENT");
        trajectory.setSessionId(UUID.randomUUID());
        return trajectory;
    }

    private PostRunReviewRequest request(UUID trajectoryId) {
        return new PostRunReviewRequest(
                trajectoryId,
                null,
                "tenant-a",
                "project-a",
                "workspace-a",
                UUID.randomUUID().toString(),
                "TMS_WORKER",
                "mode_fp",
                "agent_runtime",
                false
        );
    }
}
