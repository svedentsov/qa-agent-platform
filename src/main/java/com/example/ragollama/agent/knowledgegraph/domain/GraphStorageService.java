package com.example.ragollama.agent.knowledgegraph.domain;

import com.example.ragollama.agent.knowledgegraph.model.GraphNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.neo4j.core.ReactiveNeo4jClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Сервис для взаимодействия с хранилищем графа знаний (Neo4j).
 * В этой версии методы оптимизированы для идемпотентности и производительности.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GraphStorageService {

    private final ReactiveNeo4jClient neo4jClient;

    /**
     * Идемпотентно создает или обновляет узел в графе.
     *
     * @param node Узел для создания/обновления.
     * @return {@link Mono<Void>}
     */
    public Mono<Void> createNode(GraphNode node) {
        String primaryKey = "entityId"; // Используем entityId как единый ключ
        if (node.properties() == null || !node.properties().containsKey(primaryKey)) {
            log.warn("Попытка создать узел типа '{}' без первичного ключа 'entityId'. Операция пропущена.", node.type());
            return Mono.empty();
        }

        String labels = buildLabels(node.type());
        String cypher = String.format("MERGE (n%s {%s: $primaryKeyValue}) SET n += $props", labels, primaryKey);

        return neo4jClient.query(cypher)
                .bind(node.properties().get(primaryKey)).to("primaryKeyValue")
                .bind(node.properties()).to("props")
                .run()
                .then();
    }

    /**
     * Идемпотентно создает связь между двумя узлами, при необходимости создавая сами узлы.
     *
     * @param source           Исходный узел.
     * @param target           Целевой узел.
     * @param relationshipType Тип отношения.
     * @return {@link Mono<Void>}
     */
    public Mono<Void> createRelationship(GraphNode source, GraphNode target, String relationshipType) {
        String sourceKey = "entityId";
        String targetKey = "entityId";
        String sourceId = (String) source.properties().get(sourceKey);
        String targetId = (String) target.properties().get(targetKey);

        if (sourceId == null || sourceId.isBlank() || targetId == null || targetId.isBlank()) {
            log.warn("Попытка создать связь '{}' с узлом без ID. SourceID: '{}', TargetID: '{}'. Операция пропущена.",
                    relationshipType, sourceId, targetId);
            return Mono.empty();
        }

        String sourceLabels = buildLabels(source.type());
        String targetLabels = buildLabels(target.type());

        String cypher = String.format(
                "MERGE (a%s {%s: $sourceId}) " +
                        "MERGE (b%s {%s: $targetId}) " +
                        "MERGE (a)-[r:%s]->(b) " +
                        "SET r.updatedAt = datetime()",
                sourceLabels, sourceKey,
                targetLabels, targetKey,
                relationshipType.toUpperCase().replace('-', '_')
        );

        return neo4jClient.query(cypher)
                .bind(sourceId).to("sourceId")
                .bind(targetId).to("targetId")
                .run()
                .then();
    }

    private String buildLabels(String primaryType) {
        if (primaryType == null || "Unknown".equalsIgnoreCase(primaryType)) {
            return ":Entity";
        }
        if ("Concept".equalsIgnoreCase(primaryType)) {
            return ":" + primaryType;
        }
        return ":Entity:" + primaryType;
    }
}
