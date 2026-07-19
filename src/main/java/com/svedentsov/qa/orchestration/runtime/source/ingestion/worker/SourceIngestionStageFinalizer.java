package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionLifecycleService;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionOutboxEvent;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceOutboxStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class SourceIngestionStageFinalizer {

    private final SourceIngestionWorkRepository workRepository;
    private final SourceIngestionLifecycleService lifecycleService;

    @Transactional
    public Mono<SourceIngestionOutboxEvent> completeExtraction(
            SourceIngestionOutboxEvent claim,
            SourceIngestionWorkItem item,
            SourceExtractionDraft draft
    ) {
        return workRepository.saveExtraction(claim, item, draft)
                .flatMap(extraction -> workRepository.markKnowledgePageIndexing(
                                item,
                                extraction.extractedContent()
                        )
                        .then(lifecycleService.completeExtraction(claim, claim.payloadJson())));
    }

    @Transactional
    public Mono<Void> completeIndexing(
            SourceIngestionOutboxEvent claim,
            SourceIngestionWorkItem item,
            SourceExtractionResult extraction,
            long indexedChunkCount
    ) {
        return workRepository.saveIndexingReceipt(
                        claim,
                        item,
                        extraction,
                        indexedChunkCount
                )
                .then(lifecycleService.completeIndexing(claim))
                .then(workRepository.markKnowledgePageReady(item));
    }

    @Transactional
    public Mono<Void> failPermanently(
            SourceIngestionOutboxEvent claim,
            SourceIngestionWorkItem item,
            String errorMessage
    ) {
        Mono<Void> markPage = item == null
                ? Mono.empty()
                : workRepository.markKnowledgePageFailed(item, errorMessage);
        return lifecycleService.failClaimPermanently(claim, errorMessage)
                .then(markPage);
    }

    @Transactional
    public Mono<SourceOutboxStatus> failRetryable(
            SourceIngestionOutboxEvent claim,
            SourceIngestionWorkItem item,
            Duration retryDelay,
            String errorMessage
    ) {
        Objects.requireNonNull(retryDelay, "retryDelay");
        return lifecycleService.failClaim(claim, retryDelay, errorMessage)
                .flatMap(updated -> updated.status() == SourceOutboxStatus.DEAD_LETTER && item != null
                        ? workRepository.markKnowledgePageFailed(item, errorMessage)
                                .thenReturn(updated.status())
                        : Mono.just(updated.status()));
    }
}
