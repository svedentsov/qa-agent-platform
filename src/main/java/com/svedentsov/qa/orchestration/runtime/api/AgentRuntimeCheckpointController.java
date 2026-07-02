package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.checkpoint.AgentRuntimeCheckpointResumeResponse;
import com.svedentsov.qa.orchestration.runtime.checkpoint.AgentRuntimeCheckpointResumeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * HTTP-интерфейс восстанавливаемых контрольных точек агентского режима.
 */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime")
@RequiredArgsConstructor
@Tag(name = "Агентский режим", description = "Возобновление контрольных точек агентского режима")
public class AgentRuntimeCheckpointController {

    private final AgentRuntimeCheckpointResumeService checkpointResumeService;

    @PostMapping("/checkpoints/{taskId}/resume")
    @Operation(summary = "Возобновить неудачный ход агентского режима из сохраненной восстанавливаемой контрольной точки")
    public Mono<AgentRuntimeCheckpointResumeResponse> resumeRuntimeCheckpoint(
            @PathVariable UUID taskId,
            @RequestBody(required = false) AgentRuntimeCheckpointApiDtos.ResumeRequest request
    ) {
        AgentRuntimeApiDecisionInput decision = AgentRuntimeApiDecisionInput.from(request);
        return Mono.deferContextual(contextView -> checkpointResumeService.resume(taskId, decision.actor(contextView)));
    }
}
