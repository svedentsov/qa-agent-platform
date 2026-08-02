package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushExportFailure;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .DiagnosticContext;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .ErrorType;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .Operation;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .Stage;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .TelemetryStatus;
import com.svedentsov.qa.pushquality.application.PushRetentionFailure;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageFailure;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

import java.util.Objects;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Redacted lifecycle observations. Only typed diagnostic coordinates enter
 * logs and traces; exception messages and user-controlled payloads never do.
 */
@Component
public final class PushQualitySafeTelemetry
        implements PushQualityTelemetryPort {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(PushQualitySafeTelemetry.class);

    private final ObservationRegistry registry;

    @Autowired
    public PushQualitySafeTelemetry(ObservationRegistry registry) {
        this.registry = registry;
    }

    private PushQualitySafeTelemetry() {
        this.registry = null;
    }

    public static PushQualitySafeTelemetry noop() {
        return new PushQualitySafeTelemetry();
    }

    public <T> Mono<T> observe(
            Operation operation,
            DiagnosticContext diagnostic,
            Mono<T> work
    ) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(diagnostic, "diagnostic");
        Mono<T> effective = work == null ? Mono.empty() : work;
        if (registry == null) {
            return effective;
        }
        return Mono.deferContextual(contextView -> {
            Observation parent = contextView.getOrDefault(
                    ObservationThreadLocalAccessor.KEY,
                    null
            );
            Lifecycle lifecycle = start(operation, diagnostic, parent);
            return effective
                    .doOnError(lifecycle::error)
                    .contextWrite(context -> context.put(
                            ObservationThreadLocalAccessor.KEY,
                            lifecycle.observation
                    ))
                    .doFinally(lifecycle::finish);
        });
    }

    private Lifecycle start(
            Operation operation,
            DiagnosticContext diagnostic,
            Observation parent
    ) {
        Observation observation = Observation.createNotStarted(
                        "pushquality.lifecycle",
                        registry
                )
                .contextualName("pushquality " + operation.tag())
                .lowCardinalityKeyValue("operation", operation.tag())
                .lowCardinalityKeyValue(
                        "stage",
                        diagnostic.stage().tag()
                );
        if (parent != null) {
            observation.parentObservation(parent);
        }
        observation.highCardinalityKeyValue(
                "correlation.id",
                diagnostic.correlationId().toString()
        );
        if (diagnostic.runId() != null) {
            observation.highCardinalityKeyValue(
                    "run.id",
                    diagnostic.runId().toString()
            );
        }
        if (diagnostic.projectId() != null) {
            observation.highCardinalityKeyValue(
                    "project.id",
                    diagnostic.projectId().toString()
            );
        }
        observation.highCardinalityKeyValue(
                "profile.version",
                Integer.toString(diagnostic.profileVersion())
        );
        return new Lifecycle(
                operation,
                diagnostic,
                observation.start()
        );
    }

    private final class Lifecycle {

        private final Operation operation;
        private final DiagnosticContext diagnostic;
        private final Observation observation;
        private final AtomicReference<ErrorType> error =
                new AtomicReference<>(ErrorType.NONE);
        private final AtomicBoolean finished = new AtomicBoolean();

        private Lifecycle(
                Operation operation,
                DiagnosticContext diagnostic,
                Observation observation
        ) {
            this.operation = operation;
            this.diagnostic = diagnostic;
            this.observation = observation;
        }

        private void error(Throwable failure) {
            ErrorType safeType = classify(failure);
            error.set(safeType);
            observation.error(new SafeObservationFailure(safeType));
        }

        private void finish(SignalType signalType) {
            if (!finished.compareAndSet(false, true)) {
                return;
            }
            TelemetryStatus status = signalType == SignalType.CANCEL
                    ? TelemetryStatus.CANCELLED
                    : error.get() == ErrorType.NONE
                    ? TelemetryStatus.SUCCESS
                    : TelemetryStatus.FAILURE;
            observation.lowCardinalityKeyValue(
                    "status",
                    status.name()
            );
            observation.lowCardinalityKeyValue(
                    "error.type",
                    error.get().name()
            );
            observation.stop();
            safeLog(operation, diagnostic, status, error.get());
        }
    }

    private static void safeLog(
            Operation operation,
            DiagnosticContext context,
            TelemetryStatus status,
            ErrorType errorType
    ) {
        String runId = context.runId() == null
                ? "NONE"
                : context.runId().toString();
        String projectId = context.projectId() == null
                ? "NONE"
                : context.projectId().toString();
        if (status == TelemetryStatus.FAILURE) {
            LOGGER.warn(
                    "Push Quality operation failed "
                            + "correlation_id={} run_id={} project_id={} "
                            + "profile_version={} stage={} operation={} "
                            + "error_type={}",
                    context.correlationId(),
                    runId,
                    projectId,
                    context.profileVersion(),
                    context.stage().tag(),
                    operation.tag(),
                    errorType
            );
            return;
        }
        LOGGER.debug(
                "Push Quality operation finished "
                        + "correlation_id={} run_id={} project_id={} "
                        + "profile_version={} stage={} operation={} "
                        + "status={} error_type={}",
                context.correlationId(),
                runId,
                projectId,
                context.profileVersion(),
                context.stage().tag(),
                operation.tag(),
                status,
                errorType
        );
    }

    private static ErrorType classify(Throwable error) {
        if (error instanceof PushCsvContractException) {
            return ErrorType.CONTRACT;
        }
        if (error instanceof PushQualityFailure failure) {
            return switch (failure.kind()) {
                case UNAUTHORIZED -> ErrorType.AUTHORIZATION;
                case NOT_FOUND, GONE -> ErrorType.NOT_FOUND;
                case CONFLICT,
                     PRECONDITION_REQUIRED,
                     PRECONDITION_FAILED -> ErrorType.CONFLICT;
                default -> ErrorType.CONTRACT;
            };
        }
        if (error instanceof ResponseStatusException response) {
            int status = response.getStatusCode().value();
            if (status == 401 || status == 403) {
                return ErrorType.AUTHORIZATION;
            }
            if (status == 404 || status == 410) {
                return ErrorType.NOT_FOUND;
            }
            if (status == 409 || status == 412) {
                return ErrorType.CONFLICT;
            }
            return ErrorType.CONTRACT;
        }
        if (error instanceof TimeoutException) {
            return ErrorType.TIMEOUT;
        }
        if (error instanceof DataAccessException) {
            return ErrorType.DATABASE;
        }
        if (error instanceof StageFailure stage
                && stage.failureCode().contains("LEASE")) {
            return ErrorType.LEASE;
        }
        if (error instanceof PushRetentionFailure retention
                && retention.failureCode().contains("LEASE")) {
            return ErrorType.LEASE;
        }
        if (error instanceof PushExportFailure export
                && export.failureCode().contains("LEASE")) {
            return ErrorType.LEASE;
        }
        if (error instanceof java.io.IOException) {
            return ErrorType.STORAGE;
        }
        return ErrorType.INTERNAL;
    }

    private static final class SafeObservationFailure
            extends RuntimeException {

        private SafeObservationFailure(ErrorType errorType) {
            super("PUSH_QUALITY_" + errorType.name(), null, false, false);
        }
    }
}
