package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentAsyncDelegationRegistry;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationHandle;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationStatus;
import com.svedentsov.qa.orchestration.runtime.delegation.DurableDelegationStore;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationDatabaseClock;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/** Replica-neutral observation and cancellation API for durable child delegations. */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime")
@Tag(name = "Agent runtime", description = "Durable delegated child executions")
public class AgentRuntimeAsyncDelegationController {

    private static final int MAX_LIST_SIZE = 200;

    private final AgentAsyncDelegationRegistry legacyRegistry;
    private final DurableDelegationStore durableStore;
    private final DelegationDatabaseClock databaseClock;
    private final OrchestrationResourceScopeAuthorizer scopeAuthorizer;

    @Autowired
    public AgentRuntimeAsyncDelegationController(
            AgentAsyncDelegationRegistry legacyRegistry,
            DurableDelegationStore durableStore,
            DelegationDatabaseClock databaseClock,
            OrchestrationResourceScopeAuthorizer scopeAuthorizer
    ) {
        this.legacyRegistry = Objects.requireNonNull(legacyRegistry, "legacyRegistry");
        this.durableStore = Objects.requireNonNull(durableStore, "durableStore");
        this.databaseClock = Objects.requireNonNull(databaseClock, "databaseClock");
        this.scopeAuthorizer = Objects.requireNonNull(scopeAuthorizer, "scopeAuthorizer");
    }

    @GetMapping("/async-delegations")
    @Operation(summary = "List durable delegated child executions")
    public Flux<AgentRuntimeAsyncDelegationApiDtos.Entry> listAsyncDelegations(
            @RequestParam(required = false) UUID parentExecutionId,
            @RequestParam(required = false) UUID sessionId
    ) {
        return requireListScope(sessionId).thenMany(Flux.defer(() ->
                durableHandles(parentExecutionId, sessionId)
                        .map(AgentRuntimeAsyncDelegationApiDtos.Entry::from)
                        .concatWith(legacyEntries(parentExecutionId, sessionId)
                                .map(AgentRuntimeAsyncDelegationApiDtos.Entry::from))));
    }

    @GetMapping("/processes")
    @Operation(summary = "Показать проекции делегированных процессов только для чтения")
    public Flux<AgentRuntimeAsyncDelegationApiDtos.ProcessEntry> listRuntimeProcesses(
            @RequestParam(required = false) UUID parentExecutionId,
            @RequestParam(required = false) UUID sessionId
    ) {
        return requireListScope(sessionId).thenMany(Flux.defer(() ->
                durableHandles(parentExecutionId, sessionId)
                        .map(AgentRuntimeAsyncDelegationApiDtos.ProcessEntry::from)
                        .concatWith(legacyEntries(parentExecutionId, sessionId)
                                .map(AgentRuntimeAsyncDelegationApiDtos.ProcessEntry::from))));
    }

    @GetMapping("/async-delegations/{handleId}")
    @Operation(summary = "Get a delegated child execution")
    public Mono<AgentRuntimeAsyncDelegationApiDtos.Entry> getAsyncDelegation(
            @PathVariable UUID handleId
    ) {
        Mono<AgentRuntimeAsyncDelegationApiDtos.Entry> durable = durableStore.find(handleId)
                .flatMap(handle -> requireAccess(handle).thenReturn(handle))
                .map(AgentRuntimeAsyncDelegationApiDtos.Entry::from);
        return durable.switchIfEmpty(legacyEntry(handleId)
                .map(AgentRuntimeAsyncDelegationApiDtos.Entry::from));
    }

    @PostMapping("/async-delegations/{handleId}/cancel")
    @Operation(summary = "Request cancellation of a delegated child execution")
    public Mono<AgentRuntimeAsyncDelegationApiDtos.CancellationResult> cancelAsyncDelegation(
            @PathVariable UUID handleId,
            @RequestBody(required = false) AgentRuntimeAsyncDelegationApiDtos.DecisionRequest request
    ) {
        return cancelDurableOrLegacy(
                handleId,
                AgentRuntimeApiDecisionInput.from(request),
                "Background child execution was cancelled through the runtime API.");
    }

    @PostMapping("/async-delegations/{handleId}/interrupt")
    @Operation(summary = "Interrupt a delegated child execution")
    public Mono<AgentRuntimeAsyncDelegationApiDtos.CancellationResult> interruptAsyncDelegation(
            @PathVariable UUID handleId,
            @RequestBody(required = false) AgentRuntimeAsyncDelegationApiDtos.DecisionRequest request
    ) {
        return cancelDurableOrLegacy(
                handleId,
                AgentRuntimeApiDecisionInput.from(request),
                "Background child execution was interrupted through the runtime API.");
    }

    @PostMapping("/async-delegations/interrupt-all")
    @Operation(summary = "Interrupt every matching active delegated child execution")
    public Flux<AgentRuntimeAsyncDelegationApiDtos.CancellationResult> interruptAllAsyncDelegations(
            @RequestParam(required = false) UUID parentExecutionId,
            @RequestParam(required = false) UUID sessionId,
            @RequestBody(required = false) AgentRuntimeAsyncDelegationApiDtos.DecisionRequest request
    ) {
        AgentRuntimeApiDecisionInput decision = AgentRuntimeApiDecisionInput.from(request);
        String reason = decision.asyncReasonOr(
                "Active background child executions were interrupted through the runtime API.");
        return requireListScope(sessionId).thenMany(Flux.defer(() ->
                durableHandles(parentExecutionId, sessionId)
                        .filter(handle -> cancellable(handle.status()))
                        .concatMap(handle -> Mono.deferContextual(context -> databaseNow()
                                .flatMap(databaseNow -> durableStore.requestCancellation(
                                        handle.handleId(),
                                        decision.authenticatedActor(context),
                                        reason,
                                        databaseNow))
                                .flatMap(result -> durableStore.find(handle.handleId())
                                        .map(current -> AgentRuntimeAsyncDelegationApiDtos.CancellationResult
                                                .durable(result.outcome(), current)))))
                        .concatWith(legacyEntries(parentExecutionId, sessionId)
                                .filter(entry -> entry.status()
                                        == AgentAsyncDelegationRegistry.Status.RUNNING)
                                .concatMap(entry -> legacyRegistry.cancelPersisted(
                                        entry.handleId(), reason))
                                .map(AgentRuntimeAsyncDelegationApiDtos.CancellationResult::legacy))));
    }

    private Mono<AgentRuntimeAsyncDelegationApiDtos.CancellationResult> cancelDurableOrLegacy(
            UUID handleId,
            AgentRuntimeApiDecisionInput decision,
            String defaultReason
    ) {
        String reason = decision.asyncReasonOr(defaultReason);
        Mono<AgentRuntimeAsyncDelegationApiDtos.CancellationResult> durable = durableStore.find(handleId)
                .flatMap(handle -> requireAccess(handle).thenReturn(handle))
                .flatMap(handle -> Mono.deferContextual(context -> databaseNow()
                        .flatMap(databaseNow -> durableStore.requestCancellation(
                                handle.handleId(),
                                decision.authenticatedActor(context),
                                reason,
                                databaseNow))
                        .flatMap(result -> durableStore.find(handle.handleId())
                                .map(current -> AgentRuntimeAsyncDelegationApiDtos.CancellationResult
                                        .durable(result.outcome(), current)))));
        return durable.switchIfEmpty(legacyEntry(handleId)
                .flatMap(entry -> legacyRegistry.cancelPersisted(entry.handleId(), reason))
                .map(AgentRuntimeAsyncDelegationApiDtos.CancellationResult::legacy));
    }

    private Flux<DelegationHandle> durableHandles(UUID parentExecutionId, UUID sessionId) {
        return durableStore.list(parentExecutionId, sessionId, MAX_LIST_SIZE)
                .concatMap(handle -> requireAccess(handle).thenReturn(handle));
    }

    /** Registry fallback is deliberately limited to handles absent from the durable-key store. */
    private Flux<AgentAsyncDelegationRegistry.Entry> legacyEntries(
            UUID parentExecutionId,
        UUID sessionId
    ) {
        return Flux.fromIterable(legacyRegistry.listByParent(parentExecutionId, sessionId))
                .concatMap(entry -> durableStore.find(entry.handleId()).hasElement()
                        .flatMap(exists -> exists
                                ? Mono.empty()
                                : requireAccess(entry).thenReturn(entry)));
    }

    private Mono<AgentAsyncDelegationRegistry.Entry> legacyEntry(UUID handleId) {
        return Mono.justOrEmpty(legacyRegistry.find(handleId))
                .flatMap(entry -> durableStore.find(entry.handleId()).hasElement()
                        .flatMap(exists -> exists
                                ? Mono.empty()
                                : requireAccess(entry).thenReturn(entry)));
    }

    private Mono<Void> requireListScope(UUID sessionId) {
        if (sessionId == null) {
            return Mono.error(new ResponseStatusException(
                    BAD_REQUEST,
                    "sessionId is required for scoped delegation listing or bulk cancellation."));
        }
        return scopeAuthorizer.verifyRequiredSession(sessionId);
    }

    private Mono<Void> requireAccess(DelegationHandle handle) {
        return scopeAuthorizer.verifyRequiredSession(handle.parent().sessionId());
    }

    private Mono<Void> requireAccess(AgentAsyncDelegationRegistry.Entry entry) {
        Object raw = entry == null || entry.metadata() == null
                ? null : entry.metadata().get("sessionId");
        UUID sessionId;
        try {
            sessionId = raw == null ? null : UUID.fromString(String.valueOf(raw));
        } catch (IllegalArgumentException invalid) {
            sessionId = null;
        }
        return scopeAuthorizer.verifyRequiredSession(sessionId);
    }

    private static boolean cancellable(DelegationStatus status) {
        return status == DelegationStatus.READY
                || status == DelegationStatus.WAITING_CHILDREN
                || status == DelegationStatus.RETRY_WAIT
                || status == DelegationStatus.RUNNING;
    }

    private Mono<Instant> databaseNow() {
        return databaseClock.now();
    }
}
