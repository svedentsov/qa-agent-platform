package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluationCommandPort.DeleteTarget;
import com.svedentsov.qa.pushquality.application.PushEvaluationControlPort.ControlCommand;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CancelRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.DeleteRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.ExpireDraft;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.RetryTechnicalFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.domain.PushOperationContracts.OperationIdentity;
import com.svedentsov.qa.pushquality.domain.PushOperationContracts.RunScope;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.AbandonedReason;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.EvaluationStage;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.OperationStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.RunMetricStatus;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.DiagnosticContext;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Operation;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Stage;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.svedentsov.qa.pushquality.domain.PushOperationContracts.OperationKind.RUN_TECHNICAL_RETRY;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts.framedFingerprint;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts.identity;

/**
 * Project-safe lifecycle/query boundary for an existing Push Quality run.
 */
@Service
public final class PushEvaluationLifecycleService {

    private static final String RUN_NOT_FOUND = "Evaluation run not found";
    private static final String RETENTION_ACTOR = "push-quality-retention";

    private final PushProjectScopeAuthorizer authorizer;
    private final PushRunRepositoryPort runs;
    private final PushEvaluationQueryPort queries;
    private final PushEvaluationCommandPort commands;
    private final PushEvaluationControlPort controls;
    private final Clock clock;
    private final PushQualityMetricsPort metrics;
    private final PushQualityTelemetryPort telemetry;

    @Autowired
    public PushEvaluationLifecycleService(
        PushProjectScopeAuthorizer authorizer,
        PushRunRepositoryPort runs,
        PushEvaluationQueryPort queries,
        PushEvaluationCommandPort commands,
        PushEvaluationControlPort controls,
        Clock clock,
        PushQualityMetricsPort metrics,
        PushQualityTelemetryPort telemetry
    ) {
        this.authorizer = authorizer;
        this.runs = runs;
        this.queries = queries;
        this.commands = commands;
        this.controls = controls;
        this.clock = clock;
        this.metrics = metrics;
        this.telemetry = telemetry;
    }

    public PushEvaluationLifecycleService(
        PushProjectScopeAuthorizer authorizer,
        PushRunRepositoryPort runs,
        PushEvaluationQueryPort queries,
        PushEvaluationCommandPort commands,
        PushEvaluationControlPort controls,
        Clock clock
    ) {
        this(
            authorizer,
            runs,
            queries,
            commands,
            controls,
            clock,
            PushQualityMetricsPort.noop(),
            PushQualityTelemetryPort.noop()
        );
    }

    public PushEvaluationLifecycleService(
        PushProjectScopeAuthorizer authorizer,
        PushRunRepositoryPort runs,
        PushEvaluationQueryPort queries,
        PushEvaluationCommandPort commands,
        Clock clock
    ) {
        this(
            authorizer,
            runs,
            queries,
            commands,
            PushEvaluationControlPort.noop(),
            clock,
            PushQualityMetricsPort.noop(),
            PushQualityTelemetryPort.noop()
        );
    }

    public Mono<StatusProjection> status(UUID runId) {
        return authorized(runId)
            .flatMap(scope -> telemetry.observe(
                Operation.QUERY,
                diagnostic(scope, Stage.QUERY),
                findStatus(scope)
                    .flatMap(status ->
                        expireDraftIfDue(scope, status))
            ))
            .onErrorMap(NotFoundException.class, ignored -> runNotFound());
    }

    public Mono<RowsPage> rows(UUID runId, int page, int size) {
        validatePage(page, size);
        return authorized(runId)
            .flatMap(scope -> telemetry.observe(
                Operation.QUERY,
                diagnostic(scope, Stage.QUERY),
                queries.findRows(
                        scope.run().projectId(),
                        scope.run().id(),
                        page,
                        size
                    )
                    .switchIfEmpty(Mono.error(runNotFound()))
            ))
            .onErrorMap(NotFoundException.class, ignored -> runNotFound());
    }

    public Mono<RunHistoryPage> history(
        UUID projectId,
        int page,
        int size
    ) {
        validateHistoryPage(page, size);
        return authorizer.requireProjectAccess(projectId)
            .then(queries.findHistory(projectId, page, size))
            .switchIfEmpty(Mono.error(runNotFound()));
    }

    public Mono<RunHistoryPage> history(
        UUID projectId,
        int page,
        int size,
        PushAuditTransportVersionService.ApiVersion apiVersion
    ) {
        validateHistoryPage(page, size);
        Objects.requireNonNull(apiVersion, "apiVersion");
        return authorizer.requireProjectAccess(projectId)
            .then(queries.findHistory(
                projectId,
                page,
                size,
                apiVersion.name()
            ))
            .switchIfEmpty(Mono.error(runNotFound()));
    }

    public Mono<StatusProjection> cancel(UUID runId) {
        Instant occurredAt = clock.instant();
        return authorized(runId)
            .flatMap(scope -> telemetry.observe(
                Operation.LIFECYCLE_COMMAND,
                diagnostic(scope, Stage.START),
                commands.cancel(new CancelRun(
                        scope.run().projectId(),
                        scope.run().id(),
                        scope.actorId(),
                        "USER_CANCELLED",
                        occurredAt
                    ))
                    .then(findStatus(scope))
            ).doOnNext(status ->
                recordCancellation(scope.run(), status)))
            .onErrorMap(NotFoundException.class, ignored -> runNotFound());
    }

    public Mono<StatusProjection> pause(UUID runId) {
        return control(runId, true);
    }

    public Mono<StatusProjection> resume(UUID runId) {
        return control(runId, false);
    }

    private Mono<StatusProjection> control(UUID runId, boolean pause) {
        Instant occurredAt = clock.instant();
        return authorized(runId)
            .flatMap(scope -> telemetry.observe(
                Operation.LIFECYCLE_COMMAND,
                diagnostic(scope, Stage.START),
                (pause
                    ? controls.requestPause(new ControlCommand(
                        scope.run().projectId(),
                        scope.run().id(),
                        scope.actorId(),
                        occurredAt
                    ))
                    : controls.resume(new ControlCommand(
                        scope.run().projectId(),
                        scope.run().id(),
                        scope.actorId(),
                        occurredAt
                    )))
                    .then(findStatus(scope))
            ))
            .onErrorMap(NotFoundException.class, ignored -> runNotFound());
    }

    public Mono<CommandResult> retry(
        UUID runId,
        String idempotencyKey
    ) {
        String normalizedKey = requireIdempotencyKey(idempotencyKey);
        Instant occurredAt = clock.instant();
        return authorized(runId)
            .flatMap(scope -> telemetry.observe(
                Operation.LIFECYCLE_COMMAND,
                diagnostic(scope, Stage.START),
                Mono.defer(() -> {
                    String keyHash = sha256(normalizedKey);
                    OperationIdentity operation = identity(
                        RUN_TECHNICAL_RETRY,
                        new RunScope(
                            scope.run().projectId(),
                            scope.run().id()
                        ),
                        normalizedKey,
                        keyHash,
                        framedFingerprint(
                            "push-run-technical-retry-v1",
                            scope.run().projectId().toString(),
                            scope.run().id().toString(),
                            "USER_TECHNICAL_RETRY"
                        )
                    );
                    return commands.retryTechnicalFailure(
                        new RetryTechnicalFailure(
                            scope.run().projectId(),
                            scope.run().id(),
                            scope.actorId(),
                            "USER_TECHNICAL_RETRY",
                            operation.idempotencyKeyHash(),
                            operation.generation(),
                            operation.requestFingerprint(),
                            occurredAt
                        )
                    );
                })
            ))
            .onErrorMap(NotFoundException.class, ignored -> runNotFound());
    }

    public Mono<Void> delete(UUID runId) {
        if (runId == null) {
            return Mono.error(runNotFound());
        }
        Instant occurredAt = clock.instant();
        return commands.findDeleteTarget(runId)
            .switchIfEmpty(Mono.error(runNotFound()))
            .flatMap(target -> authorizer.requireProjectAccess(
                    target.projectId()
                )
                .map(identity -> new AuthorizedDelete(
                    target,
                    actor(identity)
                )))
            .flatMap(scope -> telemetry.observe(
                Operation.LIFECYCLE_COMMAND,
                diagnostic(scope.target(), Stage.START),
                commands.delete(new DeleteRun(
                    scope.target().projectId(),
                    scope.target().runId(),
                    scope.actorId(),
                    occurredAt
                ))
            ))
            .then()
            .onErrorMap(NotFoundException.class, ignored -> runNotFound());
    }

    private Mono<StatusProjection> expireDraftIfDue(
        AuthorizedRun scope,
        StatusProjection status
    ) {
        Instant now = status.observedAt();
        if (status.status() != RunStatus.UPLOADED
            || status.retentionDeadline() == null
            || status.retentionDeadline().isAfter(now)) {
            return Mono.just(status);
        }
        AtomicBoolean expired = new AtomicBoolean();
        return commands.expireDraft(new ExpireDraft(
                scope.run().projectId(),
                scope.run().id(),
                RETENTION_ACTOR,
                now
            ))
            .doOnNext(ignored -> expired.set(true))
            .then(findStatus(scope))
            .doOnNext(current -> {
                if (expired.get()
                    && current.status() == RunStatus.CANCELLED) {
                    metrics.recordAbandonedUpload(
                        AbandonedReason.DRAFT_EXPIRED
                    );
                    metrics.recordRunStatus(
                        RunMetricStatus.CANCELLED
                    );
                }
            })
            .onErrorResume(
                error -> isLifecycleConflict(error),
                ignored -> findStatus(scope)
            );
    }

    private Mono<StatusProjection> findStatus(AuthorizedRun scope) {
        return queries.findStatus(
                scope.run().projectId(),
                scope.run().id()
            )
            .switchIfEmpty(Mono.error(runNotFound()));
    }

    private Mono<AuthorizedRun> authorized(UUID runId) {
        if (runId == null) {
            return Mono.error(runNotFound());
        }
        return runs.findById(runId)
            .switchIfEmpty(Mono.error(runNotFound()))
            .flatMap(run -> authorizer.requireProjectAccess(run.projectId())
                .map(identity -> new AuthorizedRun(
                    run,
                    actor(identity)
                )));
    }

    private static String actor(RequestIdentity identity) {
        String value = identity.userId();
        if (value == null || value.isBlank()) {
            value = identity.username();
        }
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                FailureKind.UNAUTHORIZED,
                "Trusted actor identity is required"
            );
        }
        return value.trim();
    }

    private static String requireIdempotencyKey(String value) {
        if (value == null || value.isBlank() || value.trim().length() > 200) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "Idempotency-Key must contain 1..200 characters"
            );
        }
        return value.trim();
    }

    private static void validatePage(int page, int size) {
        if (page < 0
            || size < 1
            || size > PushEvaluationPageLimits.ROWS_MAX_PAGE_SIZE) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "page must be zero-based and size must be between one and 200"
            );
        }
    }

    private static void validateHistoryPage(int page, int size) {
        if (page < 0
            || size < 1
            || size > PushEvaluationPageLimits.HISTORY_MAX_PAGE_SIZE) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "page must be zero-based and size must be between one and 200"
            );
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static boolean isLifecycleConflict(Throwable error) {
        return error instanceof PushQualityFailure response
            && response.kind() == FailureKind.CONFLICT;
    }

    private static NotFoundException runNotFound() {
        return new NotFoundException(RUN_NOT_FOUND);
    }

    private DiagnosticContext diagnostic(
        AuthorizedRun scope,
        Stage stage
    ) {
        Integer version = scope.run().profileVersion();
        return DiagnosticContext.run(
            UUID.randomUUID(),
            scope.run().id(),
            scope.run().projectId(),
            version == null ? 0 : version,
            stage
        );
    }

    private DiagnosticContext diagnostic(
        DeleteTarget target,
        Stage stage
    ) {
        Integer version = target.profileVersion();
        return DiagnosticContext.run(
            UUID.randomUUID(),
            target.runId(),
            target.projectId(),
            version == null ? 0 : version,
            stage
        );
    }

    private void recordCancellation(
        Run before,
        StatusProjection after
    ) {
        if (before.status() == RunStatus.CANCELLED
            || after.status() != RunStatus.CANCELLED) {
            return;
        }
        metrics.recordRunStatus(RunMetricStatus.CANCELLED);
        if (before.startedAt() == null) {
            metrics.recordAbandonedUpload(
                AbandonedReason.USER_CANCELLED
            );
            return;
        }
        Instant terminalAt = after.completedAt() == null
            ? after.observedAt()
            : after.completedAt();
        if (!terminalAt.isBefore(before.startedAt())) {
            metrics.recordEvaluationDuration(
                EvaluationStage.OVERALL,
                OperationStatus.CANCELLED,
                java.time.Duration.between(
                    before.startedAt(),
                    terminalAt
                )
            );
        }
    }

    private record AuthorizedRun(Run run, String actorId) {
    }

    private record AuthorizedDelete(
        DeleteTarget target,
        String actorId
    ) {
    }
}
