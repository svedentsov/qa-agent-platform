package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;

/** Атомарно закрепляет право выполнить одну повторяемую команду J3. */
public interface DefectJourneyCommandReservationPort {

    Mono<ReservationDecision> reserve(ReservationRequest request);

    Mono<Void> complete(ReservationRequest request, JourneySnapshot snapshot);

    enum ReservationStatus {
        ACQUIRED,
        IN_PROGRESS,
        COMPLETED
    }

    record ReservationRequest(
        UUID reservationId,
        UUID ownerToken,
        UUID journeyId,
        DataScope scope,
        long expectedSequence,
        String expectedPreviousSnapshotHash,
        String idempotencyKey,
        String commandHash,
        Instant requestedAt
    ) {
        public ReservationRequest {
            reservationId = uuid(reservationId, "reservationId");
            ownerToken = uuid(ownerToken, "ownerToken");
            journeyId = uuid(journeyId, "journeyId");
            scope = Objects.requireNonNull(scope, "scope");
            if (expectedSequence < 1) {
                throw new IllegalArgumentException("expectedSequence должен быть положительным");
            }
            expectedPreviousSnapshotHash = hash(
                expectedPreviousSnapshotHash, "expectedPreviousSnapshotHash"
            );
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
            commandHash = hash(commandHash, "commandHash");
            requestedAt = instant(requestedAt, "requestedAt");
        }
    }

    record ReservationDecision(
        ReservationStatus status,
        UUID reservationId,
        Optional<String> snapshotHash
    ) {
        public ReservationDecision {
            status = Objects.requireNonNull(status, "status");
            reservationId = uuid(reservationId, "reservationId");
            snapshotHash = Objects.requireNonNull(snapshotHash, "snapshotHash")
                .map(value -> hash(value, "snapshotHash"));
            if ((status == ReservationStatus.COMPLETED) != snapshotHash.isPresent()) {
                throw new IllegalArgumentException("Только завершённая бронь содержит snapshotHash");
            }
        }
    }
}
