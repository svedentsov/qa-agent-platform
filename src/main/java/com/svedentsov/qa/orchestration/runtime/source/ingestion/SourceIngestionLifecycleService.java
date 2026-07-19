package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Transaction boundary for Source Registry state changes and their durable outbox events.
 * Polling and stage execution live in the default-off worker package; this service remains the
 * transactional state-machine boundary shared by producers, workers, and recovery paths.
 */
@Service
public class SourceIngestionLifecycleService {

    static final int DEFAULT_MAX_ATTEMPTS = 5;
    static final Duration DEFAULT_LEASE_TTL = Duration.ofMinutes(5);

    private final SourceIngestionRepository repository;
    private final OrchestrationTimeSource timeSource;

    public SourceIngestionLifecycleService(SourceIngestionRepository repository) {
        this(repository, new SystemOrchestrationTimeSource());
    }

    @Autowired
    public SourceIngestionLifecycleService(
            SourceIngestionRepository repository,
            OrchestrationTimeSource timeSource
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    @Transactional
    public Mono<SourceIngestionOutboxEvent> scheduleExtraction(
            UUID sourceId,
            UUID versionId,
            String payloadJson
    ) {
        return repository.enqueue(
                Objects.requireNonNull(sourceId, "sourceId"),
                Objects.requireNonNull(versionId, "versionId"),
                SourceIngestionStage.EXTRACTION,
                normalizePayload(payloadJson),
                timeSource.now(),
                DEFAULT_MAX_ATTEMPTS
        );
    }

    @Transactional
    public Mono<SourceIngestionOutboxEvent> claimNext(String workerId, Duration leaseTtl) {
        Duration effectiveTtl = leaseTtl == null ? DEFAULT_LEASE_TTL : leaseTtl;
        return repository.claimNext(requireNonBlank(workerId, "workerId"), timeSource.now(), effectiveTtl);
    }

    @Transactional
    public Mono<Boolean> renewClaim(SourceIngestionOutboxEvent claim, Duration leaseTtl) {
        SourceIngestionOutboxEvent event = requireClaim(claim);
        Duration effectiveTtl = leaseTtl == null ? DEFAULT_LEASE_TTL : leaseTtl;
        if (effectiveTtl.isNegative() || effectiveTtl.isZero()) {
            throw new IllegalArgumentException("leaseTtl must be positive");
        }
        Instant now = timeSource.now();
        return repository.renewClaimLease(
                event.eventId(),
                event.claimToken(),
                event.optimisticVersion(),
                now,
                now.plus(effectiveTtl)
        );
    }

    @Transactional
    public Mono<Void> markClaimStarted(SourceIngestionOutboxEvent claim) {
        SourceIngestionOutboxEvent event = requireClaim(claim);
        Instant now = timeSource.now();
        if (event.stage() == SourceIngestionStage.EXTRACTION) {
            return repository.transitionVersion(
                            event.sourceId(),
                            event.versionId(),
                            SourceLifecycleStatus.UPLOADED,
                            SourceLifecycleStatus.EXTRACTING,
                            null,
                            null,
                            now
                    )
                    .flatMap(changed -> changed
                            ? Mono.empty()
                            : requireCurrentStatus(event, SourceLifecycleStatus.EXTRACTING));
        }
        return requireCurrentStatus(event, SourceLifecycleStatus.INDEXING);
    }

    @Transactional
    public Mono<SourceIngestionOutboxEvent> completeExtraction(
            SourceIngestionOutboxEvent claim,
            String indexingPayloadJson
    ) {
        SourceIngestionOutboxEvent event = requireClaimForStage(claim, SourceIngestionStage.EXTRACTION);
        Instant now = timeSource.now();
        return requireTransition(
                        event,
                        SourceLifecycleStatus.EXTRACTING,
                        SourceLifecycleStatus.INDEXING,
                        null,
                        null,
                        now
                )
                .then(repository.enqueue(
                        event.sourceId(),
                        event.versionId(),
                        SourceIngestionStage.INDEXING,
                        normalizePayload(indexingPayloadJson),
                        now,
                        DEFAULT_MAX_ATTEMPTS
                ))
                .flatMap(indexingEvent -> completeClaim(event, now).thenReturn(indexingEvent));
    }

    @Transactional
    public Mono<Void> completeIndexing(SourceIngestionOutboxEvent claim) {
        SourceIngestionOutboxEvent event = requireClaimForStage(claim, SourceIngestionStage.INDEXING);
        Instant now = timeSource.now();
        return requireTransition(
                        event,
                        SourceLifecycleStatus.INDEXING,
                        SourceLifecycleStatus.READY,
                        null,
                        null,
                        now
                )
                .then(completeClaim(event, now))
                .then();
    }

    @Transactional
    public Mono<SourceIngestionOutboxEvent> failClaim(
            SourceIngestionOutboxEvent claim,
            Duration retryDelay,
            String errorMessage
    ) {
        SourceIngestionOutboxEvent event = requireClaim(claim);
        Duration delay = retryDelay == null ? Duration.ZERO : retryDelay;
        if (delay.isNegative()) {
            throw new IllegalArgumentException("retryDelay must not be negative");
        }
        SourceFailureCode failureCode = failureCode(event.stage());
        Instant now = timeSource.now();
        return repository.retryOrDeadLetter(
                        event.eventId(),
                        event.claimToken(),
                        event.optimisticVersion(),
                        now.plus(delay),
                        failureCode.name(),
                        trimToNull(errorMessage),
                        now
                )
                .switchIfEmpty(claimConflict(event))
                .flatMap(updated -> updated.status() == SourceOutboxStatus.DEAD_LETTER
                        ? transitionToTerminal(event, SourceLifecycleStatus.FAILED, failureCode, errorMessage, now)
                                .thenReturn(updated)
                        : Mono.just(updated));
    }

    @Transactional
    public Mono<Void> failClaimPermanently(
            SourceIngestionOutboxEvent claim,
            String errorMessage
    ) {
        SourceIngestionOutboxEvent event = requireClaim(claim);
        SourceFailureCode failureCode = failureCode(event.stage());
        Instant now = timeSource.now();
        return repository.deadLetterClaim(
                        event.eventId(),
                        event.claimToken(),
                        event.optimisticVersion(),
                        failureCode.name(),
                        trimToNull(errorMessage),
                        now
                )
                .switchIfEmpty(claimConflict(event))
                .then(transitionToTerminal(
                        event,
                        SourceLifecycleStatus.FAILED,
                        failureCode,
                        errorMessage,
                        now
                ));
    }

    @Transactional
    public Mono<Void> quarantineClaim(
            SourceIngestionOutboxEvent claim,
            SourceFailureCode failureCode,
            String errorMessage
    ) {
        SourceIngestionOutboxEvent event = requireClaim(claim);
        SourceFailureCode code = Objects.requireNonNull(failureCode, "failureCode");
        Instant now = timeSource.now();
        return repository.deadLetterClaim(
                        event.eventId(),
                        event.claimToken(),
                        event.optimisticVersion(),
                        code.name(),
                        trimToNull(errorMessage),
                        now
                )
                .switchIfEmpty(claimConflict(event))
                .then(transitionToTerminal(
                        event,
                        SourceLifecycleStatus.QUARANTINED,
                        code,
                        errorMessage,
                        now
                ));
    }

    private Mono<Void> completeClaim(SourceIngestionOutboxEvent event, Instant now) {
        return repository.completeClaim(
                        event.eventId(),
                        event.claimToken(),
                        event.optimisticVersion(),
                        now
                )
                .switchIfEmpty(claimConflict(event))
                .then();
    }

    private Mono<Void> transitionToTerminal(
            SourceIngestionOutboxEvent event,
            SourceLifecycleStatus terminalStatus,
            SourceFailureCode failureCode,
            String failureMessage,
            Instant now
    ) {
        SourceLifecycleStatus activeStatus = activeStatus(event.stage());
        return repository.transitionVersion(
                        event.sourceId(),
                        event.versionId(),
                        activeStatus,
                        terminalStatus,
                        failureCode,
                        trimToNull(failureMessage),
                        now
                )
                .flatMap(changed -> {
                    if (changed) {
                        return Mono.empty();
                    }
                    if (event.stage() != SourceIngestionStage.EXTRACTION) {
                        return transitionConflict(event, activeStatus, terminalStatus);
                    }
                    return repository.transitionVersion(
                                    event.sourceId(),
                                    event.versionId(),
                                    SourceLifecycleStatus.UPLOADED,
                                    terminalStatus,
                                    failureCode,
                                    trimToNull(failureMessage),
                                    now
                            )
                            .flatMap(fromUploaded -> fromUploaded
                                    ? Mono.empty()
                                    : transitionConflict(event, activeStatus, terminalStatus));
                });
    }

    private Mono<Void> requireTransition(
            SourceIngestionOutboxEvent event,
            SourceLifecycleStatus expected,
            SourceLifecycleStatus next,
            SourceFailureCode failureCode,
            String failureMessage,
            Instant now
    ) {
        return repository.transitionVersion(
                        event.sourceId(),
                        event.versionId(),
                        expected,
                        next,
                        failureCode,
                        failureMessage,
                        now
                )
                .flatMap(changed -> changed ? Mono.empty() : transitionConflict(event, expected, next));
    }

    private Mono<Void> requireCurrentStatus(
            SourceIngestionOutboxEvent event,
            SourceLifecycleStatus expectedStatus
    ) {
        return repository.findVersionStatus(event.sourceId(), event.versionId())
                .filter(expectedStatus::equals)
                .switchIfEmpty(Mono.error(new SourceIngestionConflictException(
                        "Source version " + event.versionId() + " is not in " + expectedStatus + " status"
                )))
                .then();
    }

    private static SourceIngestionOutboxEvent requireClaim(SourceIngestionOutboxEvent event) {
        SourceIngestionOutboxEvent claim = Objects.requireNonNull(event, "claim");
        if (!claim.claimed()) {
            throw new IllegalArgumentException("outbox event must be CLAIMED");
        }
        return claim;
    }

    private static SourceIngestionOutboxEvent requireClaimForStage(
            SourceIngestionOutboxEvent event,
            SourceIngestionStage stage
    ) {
        SourceIngestionOutboxEvent claim = requireClaim(event);
        if (claim.stage() != stage) {
            throw new IllegalArgumentException("outbox claim must be for " + stage);
        }
        return claim;
    }

    private static SourceLifecycleStatus activeStatus(SourceIngestionStage stage) {
        return stage == SourceIngestionStage.EXTRACTION
                ? SourceLifecycleStatus.EXTRACTING
                : SourceLifecycleStatus.INDEXING;
    }

    private static SourceFailureCode failureCode(SourceIngestionStage stage) {
        return stage == SourceIngestionStage.EXTRACTION
                ? SourceFailureCode.EXTRACTION_FAILED
                : SourceFailureCode.INDEXING_FAILED;
    }

    private static <T> Mono<T> claimConflict(SourceIngestionOutboxEvent event) {
        return Mono.error(new SourceIngestionConflictException(
                "Outbox claim is stale or owned by another worker: " + event.eventId()
        ));
    }

    private static Mono<Void> transitionConflict(
            SourceIngestionOutboxEvent event,
            SourceLifecycleStatus expected,
            SourceLifecycleStatus next
    ) {
        return Mono.error(new SourceIngestionConflictException(
                "Source version " + event.versionId() + " cannot transition from " + expected + " to " + next
        ));
    }

    private static String normalizePayload(String payloadJson) {
        return payloadJson == null || payloadJson.isBlank() ? "{}" : payloadJson.trim();
    }

    private static String requireNonBlank(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
