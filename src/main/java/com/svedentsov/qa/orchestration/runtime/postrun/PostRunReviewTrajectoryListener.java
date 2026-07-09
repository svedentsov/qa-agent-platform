package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectorySavedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Описывает вложенный компонент Post Run Review Trajectory Listener, используемый в контуре post-run анализа agent runtime.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PostRunReviewTrajectoryListener {

    private static final String AGENT_INTERACTION_MODE = "AGENT";

    private final PostRunReviewProperties properties;
    private final PostRunReviewTrajectoryRequestFactory requestFactory;
    private final PostRunReviewOrchestrator orchestrator;

    @EventListener
    public void onTrajectorySaved(AgentRuntimeTrajectorySavedEvent event) {
        AgentRuntimeTrajectory trajectory = event == null ? null : event.trajectory();
        if (!shouldDispatch(trajectory)) {
            return;
        }
        PostRunReviewRequest request = requestFactory.fromTrajectory(trajectory);
        orchestrator.dispatchAndRun(request)
                .doOnError(error -> log.warn(
                        "Post-run review dispatch failed. trajectoryId={}, error={}",
                        trajectory.getId(),
                        AgentRuntimeLogSanitizer.errorSummary(error)
                ))
                .onErrorResume(error -> reactor.core.publisher.Mono.empty())
                .subscribe();
    }

    boolean shouldDispatch(AgentRuntimeTrajectory trajectory) {
        if (properties == null || !properties.isEnabled() || trajectory == null || trajectory.getId() == null) {
            return false;
        }
        if (!AGENT_INTERACTION_MODE.equals(normalized(trajectory.getInteractionMode()))) {
            return false;
        }
        return !requestFactory.isNoAgentScheduledTrace(trajectory);
    }

    private String normalized(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
