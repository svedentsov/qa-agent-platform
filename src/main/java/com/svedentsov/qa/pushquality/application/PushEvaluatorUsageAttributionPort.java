package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Server-owned bridge between one configurable semantic call and the exact
 * immutable evaluator version that caused it.
 */
public interface PushEvaluatorUsageAttributionPort {

    Mono<WriteResult> recordExactCall(Command command);

    /**
     * Reserves the complete immutable member set before a shared provider
     * call. Implementations must derive evaluator version identities and
     * fractions from the run publication; callers own only the evaluator
     * codes they ask the server to bind.
     */
    default Mono<Void> reserveSharedCall(SharedCommand command) {
        Objects.requireNonNull(command, "command");
        return Mono.error(new IllegalStateException(
            "shared evaluator usage attribution is unavailable"
        ));
    }

    /**
     * Records the one durable exchange against every already reserved member
     * and returns its authoritative token counts once for the whole call.
     */
    default Mono<WriteResult> recordSharedCall(SharedCommand command) {
        Objects.requireNonNull(command, "command");
        return Mono.error(new IllegalStateException(
            "shared evaluator usage attribution is unavailable"
        ));
    }

    /**
     * Distinguishes the production authority from backward-compatible
     * source-only/test construction that intentionally supplies no producer.
     */
    default boolean authoritativeProducer() {
        return false;
    }

    record Command(
        UUID projectId,
        UUID runId,
        UUID semanticBatchId,
        UUID attemptId,
        String evaluatorCode,
        String evaluatorVersionBinding
    ) {

        private static final String VERSION_PREFIX = "evaluator-version:";

        public Command {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(semanticBatchId, "semanticBatchId");
            Objects.requireNonNull(attemptId, "attemptId");
            evaluatorCode = required(evaluatorCode, "evaluatorCode", 160);
            evaluatorVersionBinding = required(
                evaluatorVersionBinding,
                "evaluatorVersionBinding",
                200
            );
        }

        /**
         * Decodes only the server-authored selector binding. Expected
         * references and caller-provided aggregate metadata are deliberately
         * not accepted as identity authorities.
         */
        public UUID exactEvaluatorVersionId() {
            int versionSeparator = versionSeparator();
            try {
                UUID versionId = UUID.fromString(
                    evaluatorVersionBinding.substring(
                        VERSION_PREFIX.length(),
                        versionSeparator
                    )
                );
                if (!evaluatorVersionBinding.substring(
                    VERSION_PREFIX.length(),
                    versionSeparator
                ).equals(versionId.toString())) {
                    throw new IllegalArgumentException(
                        "configurable evaluator version binding is invalid"
                    );
                }
                return versionId;
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException(
                    "configurable evaluator version binding is invalid",
                    invalid
                );
            }
        }

        public int exactEvaluatorVersionNumber() {
            int versionSeparator = versionSeparator();
            try {
                return Integer.parseInt(
                    evaluatorVersionBinding.substring(versionSeparator + 1)
                );
            } catch (NumberFormatException invalid) {
                throw new IllegalArgumentException(
                    "configurable evaluator version binding is invalid",
                    invalid
                );
            }
        }

        private int versionSeparator() {
            if (!evaluatorVersionBinding.startsWith(VERSION_PREFIX)) {
                throw new IllegalArgumentException(
                    "configurable evaluator version binding is invalid"
                );
            }
            int separator = evaluatorVersionBinding.indexOf(
                ':',
                VERSION_PREFIX.length()
            );
            if (separator < 0
                || separator == evaluatorVersionBinding.length() - 1
                || !evaluatorVersionBinding.substring(separator + 1)
                .matches("[1-9][0-9]*")) {
                throw new IllegalArgumentException(
                    "configurable evaluator version binding is invalid"
                );
            }
            return separator;
        }

        private static String required(
            String value,
            String field,
            int maximum
        ) {
            Objects.requireNonNull(value, field);
            if (value.isBlank() || value.length() > maximum) {
                throw new IllegalArgumentException(field + " is invalid");
            }
            return value;
        }
    }

    record SharedCommand(
        UUID projectId,
        UUID runId,
        UUID semanticBatchId,
        UUID attemptId,
        List<String> evaluatorCodes
    ) {

        public SharedCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(semanticBatchId, "semanticBatchId");
            Objects.requireNonNull(attemptId, "attemptId");
            Objects.requireNonNull(evaluatorCodes, "evaluatorCodes");

            List<String> canonical = new ArrayList<>(
                evaluatorCodes.size()
            );
            for (String value : evaluatorCodes) {
                Objects.requireNonNull(value, "evaluatorCode");
                String code = value.trim();
                if (!code.matches("[A-Z][A-Z0-9_]{2,159}")) {
                    throw new IllegalArgumentException(
                        "evaluatorCode is invalid"
                    );
                }
                canonical.add(code);
            }
            if (canonical.size() < 2
                || new HashSet<>(canonical).size() != canonical.size()) {
                throw new IllegalArgumentException(
                    "shared evaluator codes must contain at least two unique values"
                );
            }
            canonical.sort(String::compareTo);
            evaluatorCodes = List.copyOf(canonical);
        }
    }

    enum WriteDisposition {
        STORED,
        REPLAYED,
        UNAVAILABLE
    }

    record WriteResult(
        WriteDisposition disposition,
        boolean tokenUsageConfirmed,
        int inputTokens,
        int outputTokens
    ) {

        public WriteResult {
            Objects.requireNonNull(disposition, "disposition");
            if (inputTokens < 0
                || outputTokens < 0
                || !tokenUsageConfirmed
                && (inputTokens != 0 || outputTokens != 0)) {
                throw new IllegalArgumentException(
                    "attribution usage result is invalid"
                );
            }
        }

        public static WriteResult unavailable() {
            return new WriteResult(
                WriteDisposition.UNAVAILABLE,
                false,
                0,
                0
            );
        }
    }

    static PushEvaluatorUsageAttributionPort noOp() {
        return command -> Mono.just(WriteResult.unavailable());
    }
}
