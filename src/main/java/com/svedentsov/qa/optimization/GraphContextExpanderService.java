package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.knowledgegraph.domain.GraphQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@Slf4j
@RequiredArgsConstructor
public class GraphContextExpanderService {

    private final GraphQueryService graphQueryService;
    private final ObjectMapper objectMapper;

    public Mono<List<Document>> expand(List<Document> initialDocs) {
        if (initialDocs.isEmpty()) {
            return Mono.just(List.of());
        }

        return Flux.fromIterable(initialDocs)
                .flatMap(this::findRelatedNodes)
                .collectList()
                .map(relatedDocs -> {
                    List<Document> combined = new ArrayList<>(initialDocs);
                    combined.addAll(relatedDocs);
                    Map<String, Document> distinctByIdentity = new LinkedHashMap<>();
                    combined.stream()
                            .filter(java.util.Objects::nonNull)
                            .forEach(document -> distinctByIdentity.putIfAbsent(documentIdentity(document), document));
                    List<Document> distinct = List.copyOf(distinctByIdentity.values());
                    log.info("Граф знаний расширил контекст с {} до {} документов.", initialDocs.size(), distinct.size());
                    return distinct;
                });
    }

    private String documentIdentity(Document document) {
        Map<String, Object> metadata = document.getMetadata();
        String chunkId = metadataValue(metadata, "chunkId", "chunk_id");
        if (chunkId != null) {
            return "chunk:" + chunkId;
        }
        if (document.getId() != null && !document.getId().isBlank()) {
            return "id:" + document.getId();
        }
        String documentId = metadataValue(metadata, "documentId", "document_id");
        if (documentId != null) {
            return "document:" + documentId;
        }
        String source = metadataValue(metadata, "source");
        return "content:" + (source == null ? "" : source) + "\u0000" + String.valueOf(document.getText());
    }

    private String metadataValue(Map<String, Object> metadata, String... keys) {
        if (metadata == null) {
            return null;
        }
        for (String key : keys) {
            Object value = metadata.get(key);
            if (value != null && !String.valueOf(value).isBlank()) {
                return String.valueOf(value);
            }
        }
        return null;
    }

    private Flux<Document> findRelatedNodes(Document doc) {
        String entityId = metadataValue(doc.getMetadata(), "documentId", "document_id");
        if (entityId == null) {
            return Flux.empty();
        }

        String cypher = "MATCH (n {entityId: $entityId})-[r]-(m) RETURN m.name as relatedNode, type(r) as relationType";
        return graphQueryService.executeQuery(cypher, Map.of("entityId", entityId))
                .mapNotNull(this::convertGraphResultToDocument);
    }

    private Document convertGraphResultToDocument(Map<String, Object> graphRow) {
        try {
            String content = "Связанная сущность из графа знаний: " + objectMapper.writeValueAsString(graphRow);
            Map<String, Object> metadata = Map.of(
                    "source", "KnowledgeGraph",
                    "doc_type", "graph_relation",
                    "chunkId", "graph-" + graphRow.hashCode()
            );
            return new Document(content, metadata);
        } catch (JsonProcessingException e) {
            log.warn("Не удалось преобразовать результат графа в JSON", e);
            return null;
        }
    }
}
