package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Application boundary for redacted lifecycle telemetry. */
public interface PushQualityTelemetryPort {

    default <T> Mono<T> observe(
            Operation operation,
            DiagnosticContext diagnostic,
            Mono<T> work
    ) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(diagnostic, "diagnostic");
        return work == null ? Mono.empty() : work;
    }

    static PushQualityTelemetryPort noop() {
        return new PushQualityTelemetryPort() { };
    }

    enum Operation {
        UPLOAD_PREFLIGHT("upload_preflight"),
        EXPLICIT_START("explicit_start"),
        LIFECYCLE_COMMAND("lifecycle_command"),
        EVALUATION_STAGE("evaluation_stage"),
        RETENTION_CLEANUP("retention_cleanup"),
        EXPORT("export"),
        QUERY("query");

        private final String tag;

        Operation(String tag) {
            this.tag = tag;
        }

        public String tag() {
            return tag;
        }
    }

    enum Stage {
        UPLOAD("UPLOAD"),
        PREFLIGHT("PREFLIGHT"),
        START("START"),
        VALIDATING("VALIDATING"),
        EVALUATING("EVALUATING"),
        AGGREGATING("AGGREGATING"),
        RETENTION("RETENTION"),
        EXPORT("EXPORT"),
        QUERY("QUERY"),
        UNKNOWN("UNKNOWN");

        private final String tag;

        Stage(String tag) {
            this.tag = tag;
        }

        public String tag() {
            return tag;
        }
    }

    enum TelemetryStatus {
        SUCCESS, FAILURE, CANCELLED
    }

    enum ErrorType {
        NONE,
        CONTRACT,
        AUTHORIZATION,
        NOT_FOUND,
        CONFLICT,
        TIMEOUT,
        LEASE,
        STORAGE,
        DATABASE,
        INTERNAL
    }

    record DiagnosticContext(
            UUID correlationId,
            UUID runId,
            UUID projectId,
            int profileVersion,
            Stage stage
    ) {

        public DiagnosticContext {
            Objects.requireNonNull(correlationId, "correlationId");
            if (profileVersion < 0) {
                throw new IllegalArgumentException(
                        "profileVersion cannot be negative"
                );
            }
            stage = stage == null ? Stage.UNKNOWN : stage;
        }

        public static DiagnosticContext upload(
                UUID correlationId,
                UUID runId,
                UUID projectId
        ) {
            return new DiagnosticContext(
                    correlationId,
                    runId,
                    projectId,
                    0,
                    Stage.PREFLIGHT
            );
        }

        public static DiagnosticContext run(
                UUID correlationId,
                UUID runId,
                UUID projectId,
                int profileVersion,
                Stage stage
        ) {
            return new DiagnosticContext(
                    correlationId,
                    runId,
                    projectId,
                    profileVersion,
                    stage
            );
        }
    }
}
