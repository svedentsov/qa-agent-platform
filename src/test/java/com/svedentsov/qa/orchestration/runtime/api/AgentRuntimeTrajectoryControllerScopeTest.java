package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeTrajectoryControllerScopeTest {

    @Test
    void anotherSessionCannotReadOrReplayTrajectory() {
        AgentRuntimeTrajectoryService service = mock(AgentRuntimeTrajectoryService.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        AgentRuntimeTrajectoryController controller = new AgentRuntimeTrajectoryController(service, authorizer);
        UUID trajectoryId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(trajectoryId);
        trajectory.setSessionId(sessionId);
        when(service.get(trajectoryId)).thenReturn(Mono.just(trajectory));
        when(service.getByAssistantMessageId(messageId)).thenReturn(Mono.just(trajectory));
        when(authorizer.verify(null, null, sessionId))
                .thenReturn(Mono.error(new AccessDeniedException("another session")));

        StepVerifier.create(controller.getRuntimeTrajectoryByMessage(messageId))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(controller.replayEvalRuntimeTrajectory(trajectoryId))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(service, never()).replayEval(any());
    }
}
