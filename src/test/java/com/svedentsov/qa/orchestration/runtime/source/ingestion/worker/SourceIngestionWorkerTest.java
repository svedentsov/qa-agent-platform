package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.indexing.IndexingRequest;
import com.svedentsov.qa.orchestration.runtime.source.SourceAccessScope;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionEventType;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionLifecycleService;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionOutboxEvent;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionStage;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceOutboxStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SourceIngestionWorkerTest {

    @Mock
    private SourceIngestionLifecycleService lifecycleService;
    @Mock
    private SourceIngestionWorkRepository workRepository;
    @Mock
    private SourceArtifactExtractionService extractionService;
    @Mock
    private SourceIngestionStageFinalizer finalizer;
    @Mock
    private IndexingPipelineService indexingPipelineService;

    private SourceIngestionWorker worker;

    @BeforeEach
    void setUp() {
        SourceIngestionWorkerProperties properties = new SourceIngestionWorkerProperties();
        properties.setWorkerId("worker-test");
        properties.setLeaseTtl(Duration.ofHours(1));
        properties.setHeartbeatInterval(Duration.ofMinutes(1));
        worker = new SourceIngestionWorker(
                lifecycleService,
                workRepository,
                extractionService,
                finalizer,
                indexingPipelineService,
                new ObjectMapper(),
                properties,
                (base, maximum, attempt, key) -> {
                    Duration value = base.multipliedBy(1L << Math.max(0, attempt - 1));
                    return value.compareTo(maximum) > 0 ? maximum : value;
                },
                namespace -> UUID.randomUUID()
        );
    }

    @Test
    void extractionUsesCanonicalPayloadAndAtomicallyHandsOffToIndexing() {
        SourceIngestionWorkItem item = item();
        SourceIngestionOutboxEvent claim = claim(SourceIngestionStage.EXTRACTION, item, 1, 5);
        SourceExtractionDraft draft = new SourceExtractionDraft(
                "immutable extracted body", "b".repeat(64), 24, 24,
                SourceArtifactExtractionService.PARSER_ID
        );
        SourceIngestionOutboxEvent indexing = pending(SourceIngestionStage.INDEXING, item);
        when(lifecycleService.claimNext("worker-test", Duration.ofHours(1))).thenReturn(Mono.just(claim));
        when(lifecycleService.markClaimStarted(claim)).thenReturn(Mono.empty());
        when(workRepository.findCanonicalWorkItem(claim)).thenReturn(Mono.just(item));
        when(extractionService.extract(item)).thenReturn(Mono.just(draft));
        when(finalizer.completeExtraction(claim, item, draft)).thenReturn(Mono.just(indexing));

        StepVerifier.create(worker.pollOnce())
                .expectNext(SourceIngestionWorkerOutcome.HANDLED)
                .verifyComplete();

        verify(finalizer).completeExtraction(claim, item, draft);
        verify(indexingPipelineService, never()).process(any());
    }

    @Test
    void indexingRequiresExactChunksThenFinalizesReady() {
        SourceIngestionWorkItem item = item();
        SourceIngestionOutboxEvent claim = claim(SourceIngestionStage.INDEXING, item, 1, 5);
        SourceExtractionResult extraction = extraction(claim, item);
        when(lifecycleService.claimNext("worker-test", Duration.ofHours(1))).thenReturn(Mono.just(claim));
        when(lifecycleService.markClaimStarted(claim)).thenReturn(Mono.empty());
        when(workRepository.findCanonicalWorkItem(claim)).thenReturn(Mono.just(item));
        when(workRepository.findExtraction(item)).thenReturn(Mono.just(extraction));
        when(indexingPipelineService.process(any(IndexingRequest.class))).thenReturn(Mono.empty());
        when(workRepository.countIndexedChunks(item)).thenReturn(Mono.just(3L));
        when(workRepository.countConflictingIndexedArtifacts(item)).thenReturn(Mono.just(0L));
        when(finalizer.completeIndexing(claim, item, extraction, 3L)).thenReturn(Mono.empty());

        StepVerifier.create(worker.pollOnce())
                .expectNext(SourceIngestionWorkerOutcome.HANDLED)
                .verifyComplete();

        ArgumentCaptor<IndexingRequest> request = ArgumentCaptor.forClass(IndexingRequest.class);
        verify(indexingPipelineService).process(request.capture());
        assertThat(request.getValue().documentId()).isEqualTo("kb::" + item.knowledgePageId());
        assertThat(request.getValue().metadata())
                .containsEntry("source_id", item.sourceId().toString())
                .containsEntry("version_id", item.versionId().toString())
                .containsEntry("content_hash", item.contentHash());
        verify(finalizer).completeIndexing(claim, item, extraction, 3L);
    }

    @Test
    void zeroIndexedChunksIsPermanentIndexingFailureAndNeverCompletesReady() {
        SourceIngestionWorkItem item = item();
        SourceIngestionOutboxEvent claim = claim(SourceIngestionStage.INDEXING, item, 2, 5);
        SourceExtractionResult extraction = extraction(claim, item);
        when(lifecycleService.claimNext("worker-test", Duration.ofHours(1))).thenReturn(Mono.just(claim));
        when(lifecycleService.markClaimStarted(claim)).thenReturn(Mono.empty());
        when(workRepository.findCanonicalWorkItem(claim)).thenReturn(Mono.just(item));
        when(workRepository.findExtraction(item)).thenReturn(Mono.just(extraction));
        when(indexingPipelineService.process(any(IndexingRequest.class))).thenReturn(Mono.empty());
        when(workRepository.countIndexedChunks(item)).thenReturn(Mono.just(0L));
        when(workRepository.countConflictingIndexedArtifacts(item)).thenReturn(Mono.just(0L));
        when(finalizer.failPermanently(eq(claim), eq(item), any(String.class))).thenReturn(Mono.empty());

        StepVerifier.create(worker.pollOnce())
                .expectNext(SourceIngestionWorkerOutcome.HANDLED)
                .verifyComplete();

        verify(finalizer).failPermanently(eq(claim), eq(item), any(String.class));
        verify(finalizer, never()).completeIndexing(any(), any(), any(), eq(0L));
    }

    @Test
    void transientIndexingErrorUsesExponentialRetryInsteadOfFalseCompletion() {
        SourceIngestionWorkItem item = item();
        SourceIngestionOutboxEvent claim = claim(SourceIngestionStage.INDEXING, item, 3, 5);
        SourceExtractionResult extraction = extraction(claim, item);
        when(lifecycleService.claimNext("worker-test", Duration.ofHours(1))).thenReturn(Mono.just(claim));
        when(lifecycleService.markClaimStarted(claim)).thenReturn(Mono.empty());
        when(workRepository.findCanonicalWorkItem(claim)).thenReturn(Mono.just(item));
        when(workRepository.findExtraction(item)).thenReturn(Mono.just(extraction));
        when(indexingPipelineService.process(any(IndexingRequest.class)))
                .thenReturn(Mono.error(new IllegalStateException("vector backend unavailable")));
        when(finalizer.failRetryable(
                eq(claim), eq(item), eq(Duration.ofSeconds(8)), any(String.class)
        )).thenReturn(Mono.just(SourceOutboxStatus.RETRY_WAIT));

        StepVerifier.create(worker.pollOnce())
                .expectNext(SourceIngestionWorkerOutcome.HANDLED)
                .verifyComplete();

        verify(finalizer).failRetryable(
                eq(claim), eq(item), eq(Duration.ofSeconds(8)), any(String.class)
        );
        verify(finalizer, never()).completeIndexing(any(), any(), any(), anyLong());
    }

    @Test
    void payloadMismatchFailsClosedBeforeArtifactRead() {
        SourceIngestionWorkItem item = item();
        SourceIngestionOutboxEvent valid = claim(SourceIngestionStage.EXTRACTION, item, 1, 5);
        SourceIngestionOutboxEvent tampered = copyWithPayload(
                valid,
                valid.payloadJson().replace(item.contentHash(), "f".repeat(64))
        );
        when(lifecycleService.claimNext("worker-test", Duration.ofHours(1))).thenReturn(Mono.just(tampered));
        when(lifecycleService.markClaimStarted(tampered)).thenReturn(Mono.empty());
        when(workRepository.findCanonicalWorkItem(tampered)).thenReturn(Mono.just(item));
        when(finalizer.failPermanently(eq(tampered), eq(item), any(String.class))).thenReturn(Mono.empty());

        StepVerifier.create(worker.pollOnce())
                .expectNext(SourceIngestionWorkerOutcome.HANDLED)
                .verifyComplete();

        verify(extractionService, never()).extract(any());
        verify(finalizer).failPermanently(eq(tampered), eq(item), any(String.class));
    }

    private SourceIngestionWorkItem item() {
        return new SourceIngestionWorkItem(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "guide.txt", "owner-a", null, null, null, SourceAccessScope.OWNER,
                "a".repeat(64), "file:///uploads/guide.txt", "text/plain", 42
        );
    }

    private SourceExtractionResult extraction(
            SourceIngestionOutboxEvent claim,
            SourceIngestionWorkItem item
    ) {
        Instant now = Instant.now();
        return new SourceExtractionResult(
                UUID.randomUUID(), item.sourceId(), item.versionId(), claim.eventId(), claim.claimToken(),
                item.fileId(), item.knowledgePageId(), item.contentHash(), "b".repeat(64),
                "immutable extracted body", 24, 24,
                SourceArtifactExtractionService.PARSER_ID, now
        );
    }

    private SourceIngestionOutboxEvent claim(
            SourceIngestionStage stage,
            SourceIngestionWorkItem item,
            int attempt,
            int maxAttempts
    ) {
        Instant now = Instant.now();
        String payload = """
                {"schemaVersion":1,"sourceId":"%s","versionId":"%s","contentHash":"%s",\
                "fileId":"%s","knowledgePageId":"%s","mimeType":"%s",\
                "contentSizeBytes":%d,"storageUri":"%s"}
                """.formatted(
                item.sourceId(), item.versionId(), item.contentHash(), item.fileId(),
                item.knowledgePageId(), item.mimeType(), item.contentSizeBytes(), item.storageUri()
        );
        return new SourceIngestionOutboxEvent(
                UUID.randomUUID(), item.sourceId(), item.versionId(), stage,
                SourceIngestionEventType.forStage(stage),
                SourceIngestionOutboxEvent.CURRENT_EVENT_SCHEMA_VERSION, SourceOutboxStatus.CLAIMED,
                "source-version/" + item.versionId() + "/" + stage.name().toLowerCase(), payload,
                now.minusSeconds(1), "worker-test", UUID.randomUUID(), now,
                now.plus(Duration.ofHours(1)), attempt, maxAttempts, null, null,
                now.minusSeconds(2), now, null, null, 1
        );
    }

    private SourceIngestionOutboxEvent pending(
            SourceIngestionStage stage,
            SourceIngestionWorkItem item
    ) {
        Instant now = Instant.now();
        return new SourceIngestionOutboxEvent(
                UUID.randomUUID(), item.sourceId(), item.versionId(), stage,
                SourceIngestionEventType.forStage(stage),
                SourceIngestionOutboxEvent.CURRENT_EVENT_SCHEMA_VERSION, SourceOutboxStatus.PENDING,
                "source-version/" + item.versionId() + "/" + stage.name().toLowerCase(), "{}",
                now, null, null, null, null, 0, 5, null, null,
                now, now, null, null, 0
        );
    }

    private SourceIngestionOutboxEvent copyWithPayload(
            SourceIngestionOutboxEvent source,
            String payload
    ) {
        return new SourceIngestionOutboxEvent(
                source.eventId(), source.sourceId(), source.versionId(), source.stage(),
                source.eventType(), source.eventSchemaVersion(), source.status(),
                source.idempotencyKey(), payload, source.availableAt(), source.claimedBy(),
                source.claimToken(), source.claimedAt(), source.leaseExpiresAt(), source.attemptCount(),
                source.maxAttempts(), source.lastErrorCode(), source.lastErrorMessage(),
                source.createdAt(), source.updatedAt(), source.completedAt(), source.deadLetteredAt(),
                source.optimisticVersion()
        );
    }
}
