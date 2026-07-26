package com.svedentsov.qa.orchestration.stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantError;
import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.assistant.contract.AssistantEventPayload;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantStreamEventPayloads;
import com.svedentsov.qa.assistant.contract.AssistantTurnPort;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.assistant.contract.AssistantTurnOutcome;
import com.svedentsov.qa.orchestration.journal.TurnJournalIdentity;
import com.svedentsov.qa.orchestration.journal.TurnJournalQueryService;
import com.svedentsov.qa.orchestration.OrchestrationErrorFactory;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.approval.AssistantTurnAuthorizationLeaseRegistry;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.AuthorizationDeniedCanonicalAuditProducer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import lombok.extern.slf4j.Slf4j;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

@Service
@Slf4j
public class AssistantEventStreamService {

    private static final String USER_CANCELLED_MESSAGE = "Generation stopped by the user.";
    private static final Duration STREAM_PROJECTION_POLL_INTERVAL = Duration.ofMillis(150);
    private static final Duration INITIAL_CONTENT_DELIVERY_INTERVAL = Duration.ofMillis(35);
    private static final Duration EXECUTION_TERMINAL_POLL_INTERVAL = Duration.ofMillis(150);
    private static final Duration CANCELLATION_REGISTRATION_RETRY_INTERVAL = Duration.ofMillis(50);
    private static final int CANCELLATION_REGISTRATION_MAX_RETRIES = 20;

    private final AssistantTurnPort assistantTurnPort;
    private final AssistantEventJournalRepository repository;
    private final TurnJournalQueryService turnJournalQueryService;
    private final OrchestrationBackgroundProcessSupervisor supervisor;
    private final ObjectMapper objectMapper;
    private final OrchestrationIdSource idSource;
    private final OrchestrationTelemetry telemetry;
    private final BackgroundAuthorizationService backgroundAuthorizationService;
    private final AuthorizationDeniedCanonicalAuditProducer authorizationDeniedAudit;
    private final AssistantTurnAuthorizationLeaseRegistry authorizationLeaseRegistry;
    private final TaskLifecycleService taskLifecycleService;
    private final OrchestrationTimeSource timeSource;

    @Autowired
    public AssistantEventStreamService(
            AssistantTurnPort assistantTurnPort,
            AssistantEventJournalRepository repository,
            TurnJournalQueryService turnJournalQueryService,
            OrchestrationBackgroundProcessSupervisor supervisor,
            ObjectMapper objectMapper,
            OrchestrationIdSource idSource,
            OrchestrationTelemetry telemetry,
            BackgroundAuthorizationService backgroundAuthorizationService,
            AuthorizationDeniedCanonicalAuditProducer authorizationDeniedAudit,
            AssistantTurnAuthorizationLeaseRegistry authorizationLeaseRegistry,
            TaskLifecycleService taskLifecycleService,
            OrchestrationTimeSource timeSource
    ) {
        this.assistantTurnPort = assistantTurnPort;
        this.repository = repository;
        this.turnJournalQueryService = turnJournalQueryService;
        this.supervisor = supervisor;
        this.objectMapper = objectMapper;
        this.idSource = idSource;
        this.telemetry = telemetry;
        this.backgroundAuthorizationService = backgroundAuthorizationService;
        this.authorizationDeniedAudit = authorizationDeniedAudit;
        this.authorizationLeaseRegistry = authorizationLeaseRegistry;
        this.taskLifecycleService = taskLifecycleService;
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    /** Convenience constructor for focused unit tests and non-Spring embedding. */
    public AssistantEventStreamService(
            AssistantTurnPort assistantTurnPort,
            AssistantEventJournalRepository repository,
            TurnJournalQueryService turnJournalQueryService,
            OrchestrationBackgroundProcessSupervisor supervisor,
            ObjectMapper objectMapper,
            OrchestrationIdSource idSource,
            OrchestrationTelemetry telemetry,
            BackgroundAuthorizationService backgroundAuthorizationService,
            AuthorizationDeniedCanonicalAuditProducer authorizationDeniedAudit,
            AssistantTurnAuthorizationLeaseRegistry authorizationLeaseRegistry,
            TaskLifecycleService taskLifecycleService
    ) {
        this(
                assistantTurnPort,
                repository,
                turnJournalQueryService,
                supervisor,
                objectMapper,
                idSource,
                telemetry,
                backgroundAuthorizationService,
                authorizationDeniedAudit,
                authorizationLeaseRegistry,
                taskLifecycleService,
                new SystemOrchestrationTimeSource()
        );
    }

    public Mono<AssistantStreamCursor> start(AssistantTurnRequest request, RequestIdentity identity) {
        Mono<AssistantStreamCursor> operation = Mono.deferContextual(contextView -> {
            requireTrusted(identity);
            UUID commandId = requireClientTurnId(request);
            UUID streamId = commandId;
            AssistantTurnRequest effectiveRequest = request;
            return requireOwnedSession(effectiveRequest.sessionId(), commandId, identity)
                    .then(Mono.defer(() -> backgroundAuthorizationService.captureLease(
                            IamPermissionCatalog.PLATFORM_USE,
                            assistantScope(effectiveRequest)
                    )))
                    .flatMap(lease -> repository.createOrLoad(
                                    streamId,
                                    commandId,
                                    effectiveRequest.sessionId(),
                                    identity.userId(),
                                    fingerprint(effectiveRequest)
                            )
                            .switchIfEmpty(Mono.error(new ResponseStatusException(
                                    HttpStatus.CONFLICT,
                                    "clientTurnId is already bound to a different assistant request"
                            )))
                            .doOnNext(registration -> {
                                if (registration.created()) {
                                    supervisor.launch(
                                            "assistant-event-stream-" + registration.cursor().streamId(),
                                            execute(registration.cursor(), effectiveRequest, lease),
                                            contextView
                                    );
                                }
                            })
                            .map(AssistantStreamRegistration::cursor));
        });
        return telemetry.observeMono(OrchestrationTelemetry.Operation.INBOUND_TURN, correlation(request), operation);
    }

    private Mono<Void> requireOwnedSession(UUID sessionId, UUID decisionId, RequestIdentity identity) {
        String username = identity == null ? null : identity.username();
        return repository.isSessionOwnedBy(sessionId, username)
                .flatMap(owned -> Boolean.TRUE.equals(owned)
                        ? Mono.empty()
                        : authorizationDeniedAudit.authorizationDenied(
                                decisionId,
                                timeSource.now(),
                                IamPermissionCatalog.ORCHESTRATION_EXECUTE
                        ).then(Mono.error(new AccessDeniedException(
                                "Assistant session is unavailable."
                        ))));
    }

    public Mono<AssistantStreamCursor> resume(UUID lastEventId, UUID sessionId, RequestIdentity identity) {
        return resume(lastEventId, sessionId, null, identity);
    }

    public Mono<AssistantStreamCursor> resume(
            UUID lastEventId,
            UUID sessionId,
            UUID expectedCommandId,
            RequestIdentity identity
    ) {
        requireTrusted(identity);
        if (lastEventId == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Last-Event-ID is invalid"));
        }
        return repository.cursor(lastEventId, identity.userId(), sessionId)
                .switchIfEmpty(Mono.defer(() -> missingCursor(
                        expectedCommandId,
                        sessionId,
                        identity.userId()
                )));
    }

    public Mono<Void> cancel(UUID commandId, UUID sessionId, RequestIdentity identity) {
        requireTrusted(identity);
        if (commandId == null || sessionId == null) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "clientTurnId and sessionId are required"
            ));
        }
        AssistantEventPayload.Completed payload = new AssistantEventPayload.Completed(
                USER_CANCELLED_MESSAGE,
                AssistantTurnOutcome.CANCELLED
        );
        return repository.findOwnedByCommand(commandId, identity.userId(), sessionId)
                // Stop may race the detached stream registration. Wait briefly for the exact
                // owner/session/client-turn tuple instead of losing cancellation to a transient 404.
                .repeatWhenEmpty(attempts -> attempts
                        .delayElements(CANCELLATION_REGISTRATION_RETRY_INTERVAL)
                        .take(CANCELLATION_REGISTRATION_MAX_RETRIES))
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Assistant stream not found"
                )))
                .flatMap(cursor -> {
                    if (cursor.terminal()) {
                        return Mono.empty();
                    }
                    Mono<Void> transportCancellation = repository.append(
                                            cursor,
                                            sessionId,
                                            "CONTROL",
                                            "completed",
                                            payload,
                                            true,
                                            AssistantTurnOutcome.CANCELLED
                                    )
                                    .then()
                                    .onErrorResume(AssistantStreamNotWritableException.class, ignored ->
                                            repository.isTerminal(cursor.streamId())
                                                    .flatMap(closed -> closed
                                                            ? Mono.empty()
                                                            : Mono.error(ignored)));
                    return Mono.when(
                                    transportCancellation,
                                    cancelActiveTask(sessionId)
                            )
                            .then();
                });
    }

    private Mono<Void> cancelActiveTask(UUID sessionId) {
        return taskLifecycleService.getActiveTaskForSession(sessionId)
                // Stream registration is committed before the detached runtime creates its
                // lifecycle task. Stop must cover that short race or a provider failure can
                // overwrite the optimistic CANCELLED UI state after history is reloaded.
                .repeatWhenEmpty(attempts -> attempts
                        .delayElements(CANCELLATION_REGISTRATION_RETRY_INTERVAL)
                        .take(CANCELLATION_REGISTRATION_MAX_RETRIES))
                .flatMap(task -> taskLifecycleService.cancel(task.getId()))
                .then();
    }

    private Mono<AssistantStreamCursor> missingCursor(
            UUID expectedCommandId,
            UUID sessionId,
            String ownerUserId
    ) {
        if (expectedCommandId == null) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Assistant stream cursor not found"
            ));
        }
        UUID canonicalJournalId = TurnJournalIdentity.canonicalIdForClientTurn(expectedCommandId);
        return turnJournalQueryService.replay(canonicalJournalId, ownerUserId, -1, 1)
                .flatMap(replay -> {
                    if (!Objects.equals(replay.commandId(), canonicalJournalId)
                            || !Objects.equals(replay.sessionId(), sessionId)) {
                        return Mono.<AssistantStreamCursor>error(new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Assistant stream cursor not found"
                        ));
                    }
                    if (replay.state() == TurnJournalQueryService.ReplayState.GONE) {
                        return Mono.<AssistantStreamCursor>error(new ResponseStatusException(
                                HttpStatus.GONE,
                                "CURSOR_EXPIRED"
                        ));
                    }
                    return Mono.<AssistantStreamCursor>error(new ResponseStatusException(
                            HttpStatus.NOT_FOUND,
                            "Assistant transport cursor is missing for an active command"
                    ));
                })
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Assistant stream cursor not found"
                )));
    }

    public Flux<AssistantJournalEvent> events(AssistantStreamCursor cursor) {
        if (cursor.terminal()) {
            return Flux.empty();
        }
        AtomicLong sequence = new AtomicLong(cursor.sequence());
        Flux<AssistantJournalEvent> projection = Flux.defer(() ->
                        repository.after(cursor.streamId(), sequence.get())
                                .doOnNext(event -> sequence.set(event.sequence())))
                .repeatWhen(completions -> completions.delayElements(STREAM_PROJECTION_POLL_INTERVAL))
                .takeUntil(AssistantJournalEvent::terminal);
        if (cursor.sequence() < 0) {
            projection = projection.concatMap(event -> "content".equals(event.eventType())
                    ? Mono.just(event).delaySubscription(INITIAL_CONTENT_DELIVERY_INTERVAL)
                    : Mono.just(event));
        }
        OrchestrationTelemetry.Operation operation = cursor.sequence() < 0
                ? OrchestrationTelemetry.Operation.STREAM_PROJECTION
                : OrchestrationTelemetry.Operation.STREAM_REPLAY;
        return telemetry.observeFlux(operation, cursor.streamId().toString(), projection);
    }

    public Mono<Void> reconcileStale(Duration age) {
        return repository.stale(age)
                .concatMap(cursor -> {
                    AssistantEventPayload.Failed payload = new AssistantEventPayload.Failed(
                            new AssistantError(AssistantErrorCode.DEPENDENCY_UNAVAILABLE,
                                    "Assistant execution owner was lost; start a new turn.", diagnosticReference()),
                            AssistantTurnOutcome.PARTIAL
                    );
                    return repository.append(cursor, null, "RECOVERY", "failed", payload, true, payload.outcome())
                            .onErrorResume(AssistantStreamNotWritableException.class, ignored -> Mono.empty());
                })
                .then();
    }

    private Mono<Void> execute(
            AssistantStreamCursor cursor,
            AssistantTurnRequest request,
            BackgroundAuthorizationLease lease
    ) {
        return authorizationLeaseRegistry.withLease(
                        cursor.commandId(),
                        lease,
                        () -> executeAuthorized(cursor, request)
                )
                .then();
    }

    private Mono<Void> executeAuthorized(AssistantStreamCursor cursor, AssistantTurnRequest request) {
        AtomicBoolean terminal = new AtomicBoolean();
        AtomicBoolean completionBoundary = new AtomicBoolean();
        AtomicReference<AssistantEventPayload.Failed> pendingFailure = new AtomicReference<>();
        Flux<Boolean> durableCancellationSignal = Flux.defer(
                        () -> repository.isCancelled(cursor.streamId()).flux()
                )
                .repeatWhen(completions -> completions.delayElements(EXECUTION_TERMINAL_POLL_INTERVAL))
                .filter(Boolean.TRUE::equals)
                .take(1);
        Mono<Void> execution = JdkFlowAdapter.flowPublisherToFlux(assistantTurnPort.stream(request))
                .takeUntilOther(durableCancellationSignal)
                .concatMap(event -> {
                    if (terminal.get() || completionBoundary.get()) {
                        return Mono.empty();
                    }
                    return repository.hasEventType(cursor.streamId(), "completed")
                            .flatMap(alreadyProjected -> {
                                if (alreadyProjected) {
                                    completionBoundary.set(true);
                                    return repository.isTerminal(cursor.streamId())
                                            .doOnNext(terminal::set)
                                            .then();
                                }
                                AssistantEventPayload payload = AssistantStreamEventPayloads.from(event);
                                boolean isLegacyErrorSignal = event instanceof AssistantStreamEvent.Error;
                                if (isLegacyErrorSignal && payload instanceof AssistantEventPayload.Failed failed) {
                                    pendingFailure.set(failed);
                                    payload = new AssistantEventPayload.Progress(
                                            "error",
                                            failed.error() == null ? "Assistant execution failed." : failed.error().safeMessage()
                                    );
                                }
                                boolean isCompletion = payload instanceof AssistantEventPayload.Completed;
                                boolean isTerminal = !isLegacyErrorSignal && terminalOutcome(payload);
                                AssistantTurnOutcome outcome = outcome(payload);
                                return repository.append(
                                                cursor,
                                                request.sessionId(),
                                                "REAL",
                                                eventType(payload),
                                                payload,
                                                isTerminal,
                                                outcome
                                        )
                                        .doOnNext(ignored -> {
                                            completionBoundary.compareAndSet(false, isCompletion);
                                            terminal.compareAndSet(false, isTerminal);
                                        })
                                        .onErrorResume(
                                                AssistantStreamNotWritableException.class,
                                                ignored -> repository.isTerminal(cursor.streamId())
                                                        .flatMap(closed -> {
                                                            if (!closed) {
                                                                return Mono.error(ignored);
                                                            }
                                                            terminal.set(true);
                                                            completionBoundary.set(true);
                                                            return Mono.empty();
                                                        })
                                        );
                            });
                })
                .then(Mono.defer(() -> {
                    if (terminal.get() || completionBoundary.get()) {
                        return Mono.empty();
                    }
                    return repository.isTerminal(cursor.streamId())
                            .flatMap(closed -> {
                                if (closed) {
                                    terminal.set(true);
                                    return Mono.empty();
                                }
                                AssistantEventPayload.Failed failure = pendingFailure.get();
                                return failure == null
                                        ? appendIncomplete(cursor, request)
                                        : appendCapturedFailure(cursor, request, failure);
                            });
                }))
                .onErrorResume(error -> repository.isTerminal(cursor.streamId())
                        .flatMap(closed -> {
                            if (closed) {
                                terminal.set(true);
                                return Mono.empty();
                            }
                            return appendFailure(cursor, request, error);
                        }));
        return telemetry.observeMono(
                OrchestrationTelemetry.Operation.STREAM_EXECUTION,
                cursor.streamId().toString(),
                execution
        );
    }

    private Mono<Void> appendCapturedFailure(
            AssistantStreamCursor cursor,
            AssistantTurnRequest request,
            AssistantEventPayload.Failed failure
    ) {
        return repository.append(
                cursor,
                request.sessionId(),
                "REAL",
                "failed",
                failure,
                true,
                failure.outcome(),
                AssistantFailureDiagnosticCapture.unavailable(
                        failure.error(), request.mode(), "SOURCE_DID_NOT_EXPOSE_THROWABLE"
                )
        ).then();
    }

    private Mono<Void> appendIncomplete(AssistantStreamCursor cursor, AssistantTurnRequest request) {
        AssistantEventPayload.Failed payload = new AssistantEventPayload.Failed(
                new AssistantError(AssistantErrorCode.INTEGRITY_FAILURE,
                        "Assistant stream ended without a terminal outcome.", diagnosticReference()),
                AssistantTurnOutcome.PARTIAL
        );
        return repository.append(
                cursor, request.sessionId(), "REAL", "failed", payload, true, payload.outcome(),
                AssistantFailureDiagnosticCapture.unavailable(
                        payload.error(), request.mode(), "STREAM_ENDED_WITHOUT_TERMINAL"
                )
        ).then();
    }

    private Mono<Void> appendFailure(
            AssistantStreamCursor cursor,
            AssistantTurnRequest request,
            Throwable failure
    ) {
        String diagnosticReference = diagnosticReference();
        AssistantStreamEvent.Error classified = OrchestrationErrorFactory.assistantFrom(failure);
        AssistantEventPayload.Failed payload = new AssistantEventPayload.Failed(
                new AssistantError(classified.code(), classified.message(), diagnosticReference),
                AssistantTurnOutcome.FAILED
        );
        var diagnostics = AssistantFailureDiagnosticCapture.captured(failure, request, classified);
        return repository.append(
                cursor, request.sessionId(), "REAL", "failed", payload, true, payload.outcome(), diagnostics
        ).then()
                .doOnSuccess(ignored -> log.error(
                        "Assistant execution failed: diagnosticReference={}, failureType={}, failureOrigin={}",
                        diagnosticReference,
                        diagnostics.get("failureType"),
                        diagnostics.get("failureOrigin")
                ))
                .onErrorResume(AssistantStreamNotWritableException.class, ignored ->
                        repository.isTerminal(cursor.streamId())
                                .flatMap(closed -> closed
                                        ? Mono.empty()
                                        : Mono.error(ignored)));
    }

    private AssistantTurnOutcome outcome(AssistantEventPayload payload) {
        if (payload instanceof AssistantEventPayload.Completed completed) return completed.outcome();
        if (payload instanceof AssistantEventPayload.Failed failed) return failed.outcome();
        return AssistantTurnOutcome.PARTIAL;
    }

    private boolean terminalOutcome(AssistantEventPayload payload) {
        if (payload instanceof AssistantEventPayload.Completed completed) {
            return completed.outcome() != null && completed.outcome().terminal();
        }
        if (payload instanceof AssistantEventPayload.Failed failed) {
            return failed.outcome() != null && failed.outcome().terminal();
        }
        return false;
    }

    private String eventType(AssistantEventPayload payload) {
        return switch (payload) {
            case AssistantEventPayload.RunStarted ignored -> "run_started";
            case AssistantEventPayload.Progress ignored -> "progress";
            case AssistantEventPayload.Content ignored -> "content";
            case AssistantEventPayload.Sources ignored -> "sources";
            case AssistantEventPayload.Code ignored -> "code";
            case AssistantEventPayload.Statistics ignored -> "statistics";
            case AssistantEventPayload.Trace ignored -> "trace";
            case AssistantEventPayload.Artifact ignored -> "artifact";
            case AssistantEventPayload.Completed ignored -> "completed";
            case AssistantEventPayload.Failed ignored -> "failed";
            case AssistantEventPayload.LegacyData value -> "legacy_" + value.kind();
        };
    }

    private String fingerprint(AssistantTurnRequest request) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(objectMapper.writeValueAsString(request).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("cannot fingerprint assistant request", error);
        }
    }

    private void requireTrusted(RequestIdentity identity) {
        if (identity == null || !identity.trustedForWorkflow() || identity.userId() == null || identity.userId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Trusted identity is required");
        }
    }

    private String diagnosticReference() {
        return "assistant-stream-" + idSource.next("assistant-diagnostic");
    }

    private String correlation(AssistantTurnRequest request) {
        return request == null || request.sessionId() == null ? null : request.sessionId().toString();
    }

    private AuthorizationResourceScope assistantScope(AssistantTurnRequest request) {
        String coordinate = correlation(request);
        return AuthorizationResourceScope.instance(
                coordinate == null ? "assistant-turn" : "assistant-turn:" + coordinate
        );
    }

    private UUID requireClientTurnId(AssistantTurnRequest request) {
        if (request == null || request.clientTurnId() == null
                || (request.clientTurnId().getMostSignificantBits() == 0L
                && request.clientTurnId().getLeastSignificantBits() == 0L)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "clientTurnId is required and must not be the nil UUID"
            );
        }
        return request.clientTurnId();
    }
}
