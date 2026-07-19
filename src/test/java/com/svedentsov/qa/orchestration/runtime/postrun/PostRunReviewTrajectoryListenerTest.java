package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectorySavedEvent;
import com.svedentsov.qa.orchestration.runtime.trajectory.PostRunReviewTrajectoryListener;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostRunReviewTrajectoryListenerTest {

    private PostRunReviewProperties properties;
    private PostRunReviewTrajectoryRequestFactory requestFactory;
    private PostRunReviewService reviewService;
    private OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private CompletedRunEvidenceQueryPort completedRunQuery;
    private PostRunReviewTrajectoryListener listener;

    @BeforeEach
    void setUp() {
        properties = new PostRunReviewProperties();
        requestFactory = mock(PostRunReviewTrajectoryRequestFactory.class);
        reviewService = mock(PostRunReviewService.class);
        backgroundSupervisor = mock(OrchestrationBackgroundProcessSupervisor.class);
        completedRunQuery = mock(CompletedRunEvidenceQueryPort.class);
        when(backgroundSupervisor.launch(any(), any())).thenAnswer(invocation -> {
            Mono<Void> work = invocation.getArgument(1);
            work.block();
            return UUID.randomUUID();
        });
        listener = new PostRunReviewTrajectoryListener(
                properties,
                requestFactory,
                reviewService,
                backgroundSupervisor,
                completedRunQuery
        );
    }

    @Test
    void skipsWhenFeatureDisabled() {
        properties.setEnabled(false);
        listener.onTrajectorySaved(new AgentRuntimeTrajectorySavedEvent(agentTrajectory()));

        verifyNoInteractions(requestFactory, reviewService, backgroundSupervisor, completedRunQuery);
    }

    @Test
    void skipsNonAgentTrajectory() {
        properties.setEnabled(true);
        AgentRuntimeTrajectory trajectory = agentTrajectory();
        trajectory.setInteractionMode("CHAT");

        listener.onTrajectorySaved(new AgentRuntimeTrajectorySavedEvent(trajectory));

        verifyNoInteractions(requestFactory, reviewService, backgroundSupervisor, completedRunQuery);
    }

    @Test
    void dispatchesAgentTrajectory() {
        properties.setEnabled(true);
        AgentRuntimeTrajectory trajectory = agentTrajectory();
        CompletedRunEvidence completedRun = completedRun(trajectory);
        PostRunReviewRequest request = request(trajectory.getId());
        PostRunReviewRecord record = new PostRunReviewRecord();
        record.setId(UUID.randomUUID());
        record.setStatus(PostRunReviewStatus.COMPLETED.name());
        when(completedRunQuery.findById(trajectory.getId())).thenReturn(Mono.just(completedRun));
        when(requestFactory.isNoAgentScheduledTrace(completedRun)).thenReturn(false);
        when(requestFactory.fromTrajectory(completedRun)).thenReturn(request);
        when(reviewService.queue(request)).thenReturn(Mono.just(record));

        listener.onTrajectorySaved(new AgentRuntimeTrajectorySavedEvent(trajectory));

        verify(requestFactory).fromTrajectory(completedRun);
        verify(reviewService).queue(request);
        verify(backgroundSupervisor).launch(org.mockito.ArgumentMatchers.contains(trajectory.getId().toString()), any());
    }

    @Test
    void skipsNoAgentScheduledTrace() {
        properties.setEnabled(true);
        AgentRuntimeTrajectory trajectory = agentTrajectory();
        CompletedRunEvidence completedRun = completedRun(trajectory);
        when(completedRunQuery.findById(trajectory.getId())).thenReturn(Mono.just(completedRun));
        when(requestFactory.isNoAgentScheduledTrace(completedRun)).thenReturn(true);

        listener.onTrajectorySaved(new AgentRuntimeTrajectorySavedEvent(trajectory));

        verify(requestFactory).isNoAgentScheduledTrace(completedRun);
        verify(backgroundSupervisor).launch(org.mockito.ArgumentMatchers.contains(trajectory.getId().toString()), any());
        verifyNoInteractions(reviewService);
    }

    @Test
    void skipsWhenAsyncWorkerIsDisabled() {
        properties.setEnabled(true);
        properties.setAsyncEnabled(false);

        listener.onTrajectorySaved(new AgentRuntimeTrajectorySavedEvent(agentTrajectory()));

        verifyNoInteractions(requestFactory, reviewService, backgroundSupervisor, completedRunQuery);
    }

    private AgentRuntimeTrajectory agentTrajectory() {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(UUID.randomUUID());
        trajectory.setInteractionMode("AGENT");
        trajectory.setSessionId(UUID.randomUUID());
        return trajectory;
    }

    private CompletedRunEvidence completedRun(AgentRuntimeTrajectory trajectory) {
        return new CompletedRunEvidence(
                trajectory.getId(),
                null,
                trajectory.getSessionId(),
                trajectory.getInteractionMode(),
                "COMPLETED",
                1,
                "agent_runtime_completed",
                false,
                "user_hash",
                "assistant_hash",
                Instant.parse("2026-01-01T00:00:00Z"),
                List.of(),
                "REAL",
                "VERIFIED",
                "integrity_hash",
                false,
                true,
                null,
                null,
                Map.of()
        );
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
