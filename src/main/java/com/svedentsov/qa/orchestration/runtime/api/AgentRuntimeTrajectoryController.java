package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * HTTP-интерфейс сохраняемых траекторий агентского режима.
 */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime")
@RequiredArgsConstructor
@Tag(name = "Агентский режим", description = "Просмотр, повтор и оценка траекторий агентского режима")
public class AgentRuntimeTrajectoryController {

    private final AgentRuntimeTrajectoryService trajectoryService;
    private final OrchestrationResourceScopeAuthorizer scopeAuthorizer;

    @GetMapping("/trajectories")
    @Operation(summary = "Получить список обезличенных сохраняемых траекторий агентского режима для повтора и оценки")
    public Flux<AgentRuntimeTrajectoryApiDtos.Trajectory> listRuntimeTrajectories(
            @RequestParam UUID sessionId,
            @RequestParam(defaultValue = "50") int limit
    ) {
        return trajectoryService.list(sessionId, limit)
                .concatMap(trajectory -> requireAccess(trajectory).thenReturn(trajectory))
                .map(trajectory -> AgentRuntimeTrajectoryApiDtos.Trajectory.from(
                        trajectory,
                        trajectoryService.parseTrace(trajectory),
                        trajectoryService.parseReplayFixture(trajectory),
                        trajectoryService.parseEvalSummary(trajectory)
                ));
    }

    @GetMapping("/trajectories/by-message/{assistantMessageId}")
    @Operation(summary = "Получить обезличенную сохраняемую траекторию агентского режима по сообщению ассистента")
    public Mono<AgentRuntimeTrajectoryApiDtos.Trajectory> getRuntimeTrajectoryByMessage(
            @PathVariable UUID assistantMessageId
    ) {
        return trajectoryService.getByAssistantMessageId(assistantMessageId)
                .flatMap(trajectory -> requireAccess(trajectory).thenReturn(trajectory))
                .map(trajectory -> AgentRuntimeTrajectoryApiDtos.Trajectory.from(
                        trajectory,
                        trajectoryService.parseTrace(trajectory),
                        trajectoryService.parseReplayFixture(trajectory),
                        trajectoryService.parseEvalSummary(trajectory)
                ));
    }

    @PostMapping("/trajectories/{trajectoryId}/replay-eval")
    @Operation(summary = "Запустить локальную проверку повтора и оценки для обезличенной траектории агентского режима")
    public Mono<AgentRuntimeTrajectoryApiDtos.ReplayEvaluation> replayEvalRuntimeTrajectory(
            @PathVariable UUID trajectoryId
    ) {
        return trajectoryService.get(trajectoryId)
                .flatMap(trajectory -> requireAccess(trajectory)
                        .then(Mono.defer(() -> trajectoryService.replayEval(trajectoryId))))
                .map(AgentRuntimeTrajectoryApiDtos.ReplayEvaluation::from);
    }

    private Mono<Void> requireAccess(AgentRuntimeTrajectory trajectory) {
        return scopeAuthorizer.verify(null, null, trajectory.getSessionId());
    }
}
