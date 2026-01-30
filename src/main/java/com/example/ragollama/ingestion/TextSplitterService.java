package com.example.ragollama.ingestion;

import com.example.ragollama.ingestion.splitter.DocumentSplitterStrategy;
import com.example.ragollama.ingestion.splitter.SplitterConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

@Service
@Slf4j
@RequiredArgsConstructor
public class TextSplitterService {

    private final IngestionProperties ingestionProperties;
    private final List<DocumentSplitterStrategy> strategies;

    private static final List<String> PARENT_DELIMITERS = List.of("\n\n", "\n");
    private static final List<String> CHILD_DELIMITERS = List.of("(?<=[.!?])\\s+");

    public List<Document> split(Document document) {
        SplitterConfig parentConfig = new SplitterConfig(
                ingestionProperties.chunking().defaultChunkSize() * 4,
                ingestionProperties.chunking().chunkOverlap() * 2,
                PARENT_DELIMITERS
        );
        List<Document> parentChunks = getStrategyFor(document).split(document, parentConfig);
        List<Document> finalChildChunks = new ArrayList<>();
        String originalDocumentId = (String) document.getMetadata().get("documentId");
        AtomicInteger parentChunkCounter = new AtomicInteger(0);
        AtomicInteger childChunkCounter = new AtomicInteger(0);

        for (Document parentChunk : parentChunks) {
            String parentChunkId = String.format("%s:p%d", originalDocumentId, parentChunkCounter.getAndIncrement());
            SplitterConfig childConfig = new SplitterConfig(
                    ingestionProperties.chunking().defaultChunkSize(),
                    ingestionProperties.chunking().chunkOverlap(),
                    CHILD_DELIMITERS
            );
            List<Document> childChunks = getStrategyFor(parentChunk).split(parentChunk, childConfig);
            for (Document childChunk : childChunks) {
                Map<String, Object> newMetadata = new HashMap<>(childChunk.getMetadata());
                String childChunkId = String.format("%s:c%d", parentChunkId, childChunkCounter.getAndIncrement());
                newMetadata.put("chunkId", childChunkId);
                newMetadata.put("documentId", originalDocumentId);
                newMetadata.put("parentChunkId", parentChunkId);
                newMetadata.put("parentChunkText", parentChunk.getText());
                finalChildChunks.add(new Document(UUID.randomUUID().toString(), childChunk.getText(), newMetadata));
            }
        }
        return finalChildChunks;
    }

    private DocumentSplitterStrategy getStrategyFor(Document document) {
        return strategies.stream()
                .filter(s -> s.supports(document))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No strategy found for document"));
    }
}
