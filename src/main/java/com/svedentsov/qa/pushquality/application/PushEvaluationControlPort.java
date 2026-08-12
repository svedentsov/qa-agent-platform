package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Durable pause/resume boundary for a running Push Quality evaluation.
 *
 * <p>Pausing is cooperative: a claimed worker finishes the current row,
 * persists its checkpoint, and only then releases the job as paused.</p>
 */
public interface PushEvaluationControlPort {

    Mono<Void> requestPause(ControlCommand command);

    Mono<Void> resume(ControlCommand command);

    Mono<Boolean> pauseRequested(ClaimedJob job);

    static PushEvaluationControlPort noop() {
        return new PushEvaluationControlPort() {
            @Override
            public Mono<Void> requestPause(ControlCommand command) {
                return Mono.error(new UnsupportedOperationException(
                    "Push evaluation pause control is unavailable"
                ));
            }

            @Override
            public Mono<Void> resume(ControlCommand command) {
                return Mono.error(new UnsupportedOperationException(
                    "Push evaluation resume control is unavailable"
                ));
            }

            @Override
            public Mono<Boolean> pauseRequested(ClaimedJob job) {
                return Mono.just(false);
            }
        };
    }

    record ControlCommand(
        UUID projectId,
        UUID runId,
        String actorId,
        Instant occurredAt
    ) {

        public ControlCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            actorId = requiredActor(actorId);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }

        private static String requiredActor(String value) {
            String normalized = value == null ? null : value.trim();
            if (normalized == null
                || normalized.isEmpty()
                || normalized.length() > 200
                || normalized.codePoints().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException(
                    "actorId is required, bounded and printable"
                );
            }
            return normalized;
        }
    }
}
