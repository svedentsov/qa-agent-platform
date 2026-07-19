package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionOutboxEvent;
import reactor.core.publisher.Mono;

public interface SourceIngestionWorkRepository {

    Mono<SourceIngestionWorkItem> findCanonicalWorkItem(SourceIngestionOutboxEvent event);

    Mono<SourceExtractionResult> findExtraction(SourceIngestionWorkItem item);

    Mono<SourceExtractionResult> saveExtraction(
            SourceIngestionOutboxEvent event,
            SourceIngestionWorkItem item,
            SourceExtractionDraft draft
    );

    Mono<Void> markKnowledgePageIndexing(SourceIngestionWorkItem item, String extractedContent);

    Mono<Long> countIndexedChunks(SourceIngestionWorkItem item);

    Mono<Long> countConflictingIndexedArtifacts(SourceIngestionWorkItem item);

    Mono<SourceIndexingReceipt> saveIndexingReceipt(
            SourceIngestionOutboxEvent event,
            SourceIngestionWorkItem item,
            SourceExtractionResult extraction,
            long indexedChunkCount
    );

    Mono<Void> markKnowledgePageReady(SourceIngestionWorkItem item);

    Mono<Void> markKnowledgePageFailed(SourceIngestionWorkItem item, String errorMessage);
}
