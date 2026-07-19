package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.indexing.IndexingRequest;
import com.svedentsov.qa.orchestration.determinism.OrchestrationBackoffPolicy;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueMetrics;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueOperation;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueOutcome;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionConflictException;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionLifecycleService;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionOutboxEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Signal;

import java.net.InetAddress;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

@Service
@Slf4j
public class SourceIngestionWorker {

    private final SourceIngestionLifecycleService lifecycleService;
    private final SourceIngestionWorkRepository workRepository;
    private final SourceArtifactExtractionService extractionService;
    private final SourceIngestionStageFinalizer finalizer;
    private final IndexingPipelineService indexingPipelineService;
    private final ObjectMapper objectMapper;
    private final SourceIngestionWorkerProperties properties;
    private final OrchestrationBackoffPolicy backoffPolicy;
    private final DurableQueueMetrics metrics;
    private final String workerId;

    public SourceIngestionWorker(
            SourceIngestionLifecycleService lifecycleService,
            SourceIngestionWorkRepository workRepository,
            SourceArtifactExtractionService extractionService,
            SourceIngestionStageFinalizer finalizer,
            IndexingPipelineService indexingPipelineService,
            ObjectMapper objectMapper,
            SourceIngestionWorkerProperties properties,
            OrchestrationBackoffPolicy backoffPolicy,
            OrchestrationIdSource idSource
    ) {
        this(
                lifecycleService,
                workRepository,
                extractionService,
                finalizer,
                indexingPipelineService,
                objectMapper,
                properties,
                backoffPolicy,
                idSource,
                null);
    }

    @Autowired
    public SourceIngestionWorker(
            SourceIngestionLifecycleService lifecycleService,
            SourceIngestionWorkRepository workRepository,
            SourceArtifactExtractionService extractionService,
            SourceIngestionStageFinalizer finalizer,
            IndexingPipelineService indexingPipelineService,
            ObjectMapper objectMapper,
            SourceIngestionWorkerProperties properties,
            OrchestrationBackoffPolicy backoffPolicy,
            OrchestrationIdSource idSource,
            DurableQueueMetrics metrics
    ) {
        this.lifecycleService = lifecycleService;
        this.workRepository = workRepository;
        this.extractionService = extractionService;
        this.finalizer = finalizer;
        this.indexingPipelineService = indexingPipelineService;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.backoffPolicy = backoffPolicy;
        this.metrics = metrics;
        properties.validate();
        this.workerId = resolveWorkerId(properties.getWorkerId(), idSource);
    }

    public Mono<SourceIngestionWorkerOutcome> pollOnce() {
        long started = System.nanoTime();
        Mono<SourceIngestionOutboxEvent> claim = lifecycleService
                .claimNext(workerId, properties.getLeaseTtl())
                .doOnNext(ignored -> recordClaim(DurableQueueOutcome.SUCCEEDED, started))
                .doOnError(ignored -> recordClaim(DurableQueueOutcome.FAILED, started))
                .switchIfEmpty(Mono.defer(() -> {
                    recordClaim(DurableQueueOutcome.EMPTY, started);
                    return Mono.empty();
                }));
        return claim
                .flatMap(claimedEvent -> processClaim(claimedEvent)
                        .thenReturn(SourceIngestionWorkerOutcome.HANDLED))
                .defaultIfEmpty(SourceIngestionWorkerOutcome.IDLE);
    }

    String workerId() {
        return workerId;
    }

    private Mono<Void> processClaim(SourceIngestionOutboxEvent claim) {
        AtomicReference<SourceIngestionWorkItem> resolvedItem = new AtomicReference<>();
        Mono<Void> operation = lifecycleService.markClaimStarted(claim)
                .then(workRepository.findCanonicalWorkItem(claim))
                .doOnNext(resolvedItem::set)
                .flatMap(item -> {
                    SourceIngestionPayload payload = SourceIngestionPayload.parse(objectMapper, claim);
                    payload.requireExactLineage(claim, item);
                    return switch (claim.eventType()) {
                        case EXTRACTION_REQUESTED -> processExtraction(claim, item);
                        case INDEXING_REQUESTED -> processIndexing(claim, item);
                    };
                });

        return withLeaseHeartbeat(claim, operation)
                .onErrorResume(error -> handleFailure(claim, resolvedItem.get(), error));
    }

    private Mono<Void> processExtraction(
            SourceIngestionOutboxEvent claim,
            SourceIngestionWorkItem item
    ) {
        return extractionService.extract(item)
                .flatMap(draft -> finalizer.completeExtraction(claim, item, draft))
                .then();
    }

    private Mono<Void> processIndexing(
            SourceIngestionOutboxEvent claim,
            SourceIngestionWorkItem item
    ) {
        return workRepository.findExtraction(item)
                .switchIfEmpty(Mono.error(new SourceIngestionPermanentException(
                        "Indexing cannot start without an immutable extraction checkpoint"
                )))
                .flatMap(extraction -> indexingPipelineService.process(new IndexingRequest(
                                item.documentId(),
                                item.displayName(),
                                extraction.extractedContent(),
                                item.indexingMetadata()
                        ))
                        .then(Mono.zip(
                                workRepository.countIndexedChunks(item),
                                workRepository.countConflictingIndexedArtifacts(item)
                        ))
                        .flatMap(counts -> counts.getT1() != null
                                && counts.getT1() > 0
                                && counts.getT2() != null
                                && counts.getT2() == 0
                                ? finalizer.completeIndexing(
                                        claim,
                                        item,
                                        extraction,
                                        counts.getT1()
                                )
                                : Mono.error(new SourceIngestionPermanentException(
                                        "Indexing produced no exact chunks or left stale conflicting artifacts"
                                ))));
    }

    private Mono<Void> withLeaseHeartbeat(
            SourceIngestionOutboxEvent claim,
            Mono<Void> operation
    ) {
        Mono<Signal<Void>> terminal = operation.materialize().cache();
        Mono<Void> heartbeat = Flux.interval(properties.getHeartbeatInterval())
                .concatMap(ignored -> lifecycleService.renewClaim(claim, properties.getLeaseTtl()))
                .flatMap(renewed -> renewed
                        ? Mono.empty()
                        : Mono.error(new SourceIngestionLeaseLostException(
                                "Source ingestion lease was lost for event " + claim.eventId()
                        )))
                .takeUntilOther(terminal)
                .then();

        return Mono.when(terminal.then(), heartbeat)
                .then(terminal.flatMap(signal -> {
                    if (signal.isOnError()) {
                        return Mono.error(signal.getThrowable());
                    }
                    return Mono.empty();
                }));
    }

    private Mono<Void> handleFailure(
            SourceIngestionOutboxEvent claim,
            SourceIngestionWorkItem item,
            Throwable error
    ) {
        if (hasCause(error, SourceIngestionLeaseLostException.class)
                || hasCause(error, SourceIngestionConflictException.class)) {
            return Mono.error(error);
        }
        String safeMessage = safeFailureMessage(claim, error);
        if (hasCause(error, SourceIngestionPermanentException.class)) {
            log.warn("Permanently failing source ingestion event {} at stage {}: {}",
                    claim.eventId(), claim.stage(), safeMessage);
            return finalizer.failPermanently(claim, item, safeMessage);
        }
        Duration delay = retryDelay(claim.eventId(), claim.attemptCount());
        log.warn("Retrying source ingestion event {} at stage {} after {}: {}",
                claim.eventId(), claim.stage(), delay, safeMessage);
        return finalizer.failRetryable(claim, item, delay, safeMessage).then();
    }

    private Duration retryDelay(UUID eventId, int attemptCount) {
        return backoffPolicy.delay(properties.getBaseRetryDelay(), properties.getMaxRetryDelay(),
                attemptCount, eventId == null ? "missing-event" : eventId.toString());
    }

    private void recordClaim(DurableQueueOutcome outcome, long startedNanos) {
        if (metrics != null) {
            metrics.recordOperation(
                    DurableQueueName.SOURCE_INGESTION,
                    DurableQueueOperation.CLAIM,
                    outcome,
                    Duration.ofNanos(Math.max(0L, System.nanoTime() - startedNanos)));
        }
    }

    private static String safeFailureMessage(
            SourceIngestionOutboxEvent claim,
            Throwable error
    ) {
        Throwable root = rootCause(error);
        return claim.stage().name() + " failed: " + ImprovementContractValues.safeErrorSummary(root);
    }

    private static String resolveWorkerId(String configured, OrchestrationIdSource idSource) {
        if (configured != null && !configured.isBlank()) {
            return configured.trim();
        }
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception ignored) {
            host = "unknown-host";
        }
        String value = "source-ingestion-" + host + "-" + idSource.next("source-ingestion-worker");
        return value.length() <= 255 ? value : value.substring(0, 255);
    }

    private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        Throwable current = error;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static Throwable rootCause(Throwable error) {
        Throwable current = error == null ? new IllegalStateException("unknown failure") : error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    private static String limit(String value, int maxLength) {
        String normalized = value == null ? "" : value.replaceAll("[\\r\\n\\t]+", " ").trim();
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength);
    }
}
