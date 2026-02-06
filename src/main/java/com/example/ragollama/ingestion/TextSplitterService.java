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

    public record SplitResult(List<Document> parentChunks, List<Document> childChunks) {}

    public SplitResult splitHierarchical(Document document) {
        String originalDocumentId = (String) document.getMetadata().get("documentId");

        SplitterConfig parentConfig = new SplitterConfig(
                ingestionProperties.chunking().defaultChunkSize() * 4,
                0,
                PARENT_DELIMITERS
        );

        List<Document> parents = getStrategyFor(document).split(document, parentConfig);
        List<Document> children = new ArrayList<>();

        AtomicInteger pIdx = new AtomicInteger(0);
        for (Document parent : parents) {
            String pId = String.format("%s:p%d", originalDocumentId, pIdx.getAndIncrement());
            parent.getMetadata().put("chunkId", pId);
            parent.getMetadata().put("documentId", originalDocumentId);

            SplitterConfig childConfig = new SplitterConfig(
                    ingestionProperties.chunking().defaultChunkSize(),
                    ingestionProperties.chunking().chunkOverlap(),
                    CHILD_DELIMITERS
            );

            List<Document> subChunks = getStrategyFor(parent).split(parent, childConfig);
            AtomicInteger cIdx = new AtomicInteger(0);
            for (Document child : subChunks) {
                Map<String, Object> meta = new HashMap<>(child.getMetadata());
                meta.put("chunkId", String.format("%s:c%d", pId, cIdx.getAndIncrement()));
                meta.put("parentChunkId", pId);
                meta.put("parentChunkText", parent.getText());
                meta.put("documentId", originalDocumentId);
                children.add(new Document(UUID.randomUUID().toString(), child.getText(), meta));
            }
        }

        return new SplitResult(parents, children);
    }

    private DocumentSplitterStrategy getStrategyFor(Document document) {
        return strategies.stream()
                .filter(s -> s.supports(document))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No strategy for document"));
    }
}
