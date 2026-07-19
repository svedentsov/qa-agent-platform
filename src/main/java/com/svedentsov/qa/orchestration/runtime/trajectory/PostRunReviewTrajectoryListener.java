package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewProperties;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewService;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewTrajectoryRequestFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Locale;

/** Adapts a saved runtime trajectory event to the neutral post-run review boundary. */
@Component
public class PostRunReviewTrajectoryListener {

    private static final String AGENT_INTERACTION_MODE = "AGENT";

    private final PostRunReviewProperties properties;
    private final PostRunReviewTrajectoryRequestFactory requestFactory;
    private final PostRunReviewService reviewService;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final CompletedRunEvidenceQueryPort completedRunQuery;

    public PostRunReviewTrajectoryListener(
            PostRunReviewProperties properties,
            PostRunReviewTrajectoryRequestFactory requestFactory,
            PostRunReviewService reviewService,
            OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
            CompletedRunEvidenceQueryPort completedRunQuery
    ) {
        this.properties = properties;
        this.requestFactory = requestFactory;
        this.reviewService = reviewService;
        this.backgroundSupervisor = backgroundSupervisor;
        this.completedRunQuery = completedRunQuery;
    }

    @EventListener
    public void onTrajectorySaved(AgentRuntimeTrajectorySavedEvent event) {
        AgentRuntimeTrajectory trajectory = event == null ? null : event.trajectory();
        if (trajectory == null
                || trajectory.getId() == null
                || properties == null
                || !properties.isEnabled()
                || !properties.isAsyncEnabled()
                || !AGENT_INTERACTION_MODE.equals(normalized(trajectory.getInteractionMode()))) {
            return;
        }
        backgroundSupervisor.launch(
                "post-run-review:" + trajectory.getId(),
                completedRunQuery.findById(trajectory.getId())
                        .filter(this::shouldDispatch)
                        .flatMap(run -> reviewService.queue(requestFactory.fromTrajectory(run)))
                        .then()
        );
    }

    public boolean shouldDispatch(CompletedRunEvidence run) {
        if (properties == null
                || !properties.isEnabled()
                || !properties.isAsyncEnabled()
                || run == null
                || run.trajectoryId() == null) {
            return false;
        }
        if (!AGENT_INTERACTION_MODE.equals(normalized(run.interactionMode()))) {
            return false;
        }
        return !requestFactory.isNoAgentScheduledTrace(run);
    }

    private String normalized(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
