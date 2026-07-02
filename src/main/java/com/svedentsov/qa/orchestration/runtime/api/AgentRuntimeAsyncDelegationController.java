package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentAsyncDelegationRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * HTTP-интерфейс фоновых дочерних запусков агентского режима.
 */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime")
@RequiredArgsConstructor
@Tag(name = "Агентский режим", description = "Управление фоновыми дочерними запусками агентского режима")
public class AgentRuntimeAsyncDelegationController {

    private final AgentAsyncDelegationRegistry asyncDelegationRegistry;

    @GetMapping("/async-delegations")
    @Operation(summary = "Получить список фоновых дочерних запусков агентского режима")
    public Flux<AgentRuntimeAsyncDelegationApiDtos.Entry> listAsyncDelegations(
            @RequestParam(required = false) UUID parentExecutionId,
            @RequestParam(required = false) UUID sessionId
    ) {
        return Flux.fromIterable(asyncDelegationRegistry.listByParent(parentExecutionId, sessionId))
                .map(AgentRuntimeAsyncDelegationApiDtos.Entry::from);
    }

    @GetMapping("/processes")
    @Operation(summary = "Получить наблюдаемость живых процессов агентского режима только для чтения")
    public Flux<AgentRuntimeAsyncDelegationApiDtos.ProcessEntry> listRuntimeProcesses(
            @RequestParam(required = false) UUID parentExecutionId,
            @RequestParam(required = false) UUID sessionId
    ) {
        return Flux.fromIterable(asyncDelegationRegistry.listByParent(parentExecutionId, sessionId))
                .map(AgentRuntimeAsyncDelegationApiDtos.ProcessEntry::from);
    }

    @GetMapping("/async-delegations/{handleId}")
    @Operation(summary = "Получить состояние фонового дочернего запуска агентского режима")
    public Mono<AgentRuntimeAsyncDelegationApiDtos.Entry> getAsyncDelegation(@PathVariable UUID handleId) {
        return Mono.justOrEmpty(asyncDelegationRegistry.find(handleId))
                .map(AgentRuntimeAsyncDelegationApiDtos.Entry::from);
    }

    @PostMapping("/async-delegations/{handleId}/cancel")
    @Operation(summary = "Отменить активный фоновый дочерний запуск агентского режима")
    public Mono<AgentRuntimeAsyncDelegationApiDtos.Entry> cancelAsyncDelegation(
            @PathVariable UUID handleId,
            @RequestBody(required = false) AgentRuntimeAsyncDelegationApiDtos.DecisionRequest request
    ) {
        AgentRuntimeApiDecisionInput decision = AgentRuntimeApiDecisionInput.from(request);
        return Mono.justOrEmpty(asyncDelegationRegistry.cancel(
                        handleId,
                        decision.asyncReasonOr("Фоновый дочерний запуск отменен через интерфейс агентского режима.")
                ))
                .map(AgentRuntimeAsyncDelegationApiDtos.Entry::from);
    }

    @PostMapping("/async-delegations/{handleId}/interrupt")
    @Operation(summary = "Прервать активный фоновый дочерний запуск агентского режима")
    public Mono<AgentRuntimeAsyncDelegationApiDtos.Entry> interruptAsyncDelegation(
            @PathVariable UUID handleId,
            @RequestBody(required = false) AgentRuntimeAsyncDelegationApiDtos.DecisionRequest request
    ) {
        AgentRuntimeApiDecisionInput decision = AgentRuntimeApiDecisionInput.from(request);
        return Mono.justOrEmpty(asyncDelegationRegistry.cancel(
                        handleId,
                        decision.asyncReasonOr("Фоновый дочерний запуск прерван через интерфейс агентского режима.")
                ))
                .map(AgentRuntimeAsyncDelegationApiDtos.Entry::from);
    }

    @PostMapping("/async-delegations/interrupt-all")
    @Operation(summary = "Прервать все активные фоновые дочерние запуски агентского режима")
    public Flux<AgentRuntimeAsyncDelegationApiDtos.Entry> interruptAllAsyncDelegations(
            @RequestParam(required = false) UUID parentExecutionId,
            @RequestParam(required = false) UUID sessionId,
            @RequestBody(required = false) AgentRuntimeAsyncDelegationApiDtos.DecisionRequest request
    ) {
        AgentRuntimeApiDecisionInput decision = AgentRuntimeApiDecisionInput.from(request);
        return Flux.fromIterable(asyncDelegationRegistry.interruptAll(
                        parentExecutionId,
                        sessionId,
                        decision.asyncReasonOr("Активные фоновые дочерние запуски прерваны через интерфейс агентского режима.")
                ))
                .map(AgentRuntimeAsyncDelegationApiDtos.Entry::from);
    }
}
