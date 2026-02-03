package com.example.ragollama.agent.knowledgegraph.domain;

import com.example.ragollama.agent.knowledgegraph.model.GraphNode;
import com.example.ragollama.shared.aop.ResilientDatabaseOperation;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.neo4j.core.ReactiveNeo4jClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class GraphStorageService {

    private final ReactiveNeo4jClient neo4jClient;
    private final ObjectMapper objectMapper;
    private static final Pattern SAFE_IDENTIFIER_PATTERN = Pattern.compile("^[a-zA-Z0-9_]+$");

    @ResilientDatabaseOperation
    public Mono<Void> createNode(GraphNode node) {
        String primaryKey = "entityId";
        if (node.properties() == null || !node.properties().containsKey(primaryKey) || !isValidIdentifier(node.type())) {
            return Mono.empty();
        }

        Map<String, Object> safeProperties = new HashMap<>();
        node.properties().forEach((key, value) -> {
            if (value instanceof Map || value instanceof java.util.Collection) {
                try {
                    safeProperties.put(key, objectMapper.writeValueAsString(value));
                } catch (JsonProcessingException e) {
                    log.warn("Failed to serialize property '{}' for node '{}'. Skipping.", key, node.entityId(), e);
                }
            } else {
                safeProperties.put(key, value);
            }
        });

        String labels = buildLabels(node.type());
        String cypher = String.format("MERGE (n%s {%s: $primaryKeyValue}) SET n += $props", labels, primaryKey);

        return neo4jClient.query(cypher)
                .bind(safeProperties.get(primaryKey)).to("primaryKeyValue")
                .bind(safeProperties).to("props")
                .run()
                .then();
    }

    @ResilientDatabaseOperation
    public Mono<Void> createRelationship(GraphNode source, GraphNode target, String relationshipType) {
        if (!isValidIdentifier(source.type()) || !isValidIdentifier(target.type()) || !isValidIdentifier(relationshipType)) {
            return Mono.empty();
        }

        String sourceId = (String) source.properties().get("entityId");
        String targetId = (String) target.properties().get("entityId");

        if (sourceId == null || targetId == null) return Mono.empty();

        String sourceLabels = buildLabels(source.type());
        String targetLabels = buildLabels(target.type());

        String cypher = String.format(
                "MATCH (a%s {entityId: $sourceId}) " +
                        "MATCH (b%s {entityId: $targetId}) " +
                        "MERGE (a)-[r:%s]->(b) " +
                        "SET r.updatedAt = datetime()",
                sourceLabels, targetLabels, relationshipType.toUpperCase()
        );

        return neo4jClient.query(cypher)
                .bind(sourceId).to("sourceId")
                .bind(targetId).to("targetId")
                .run()
                .then();
    }

    private String buildLabels(String primaryType) {
        return (primaryType == null || "Unknown".equalsIgnoreCase(primaryType)) ? ":Entity" : ":Entity:" + primaryType;
    }

    private boolean isValidIdentifier(String identifier) {
        return identifier != null && SAFE_IDENTIFIER_PATTERN.matcher(identifier).matches();
    }
}
