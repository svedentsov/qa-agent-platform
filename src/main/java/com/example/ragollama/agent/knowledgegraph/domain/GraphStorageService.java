package com.example.ragollama.agent.knowledgegraph.domain;

import com.example.ragollama.agent.knowledgegraph.model.GraphNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.Value;
import org.neo4j.driver.Values;
import org.springframework.data.neo4j.core.ReactiveNeo4jClient;
import org.springframework.stereotype.Service;

/**
 * Сервис для взаимодействия с хранилищем графа знаний (Neo4j).
 * <p>
 * Эта версия автоматически добавляет базовую метку `:Entity` ко всем
 * узлам, не являющимся концептами, для улучшения индексации.
 * Использует MERGE для идемпотентного создания узлов и связей.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GraphStorageService {

    private final ReactiveNeo4jClient neo4jClient;

    /**
     * Создает или обновляет узел в графе, используя MERGE.
     *
     * @param node Узел для создания/обновления.
     */
    public void createNode(GraphNode node) {
        String labels = buildLabels(node.type());
        String primaryKey = "Concept".equals(node.type()) ? "name" : "entityId";
        String primaryKeyValue = (String) node.properties().get(primaryKey);

        if (primaryKeyValue == null || primaryKeyValue.isBlank()) {
            log.warn("Попытка создать узел типа '{}' без первичного ключа. Операция пропущена.", node.type());
            return;
        }

        // MERGE ищет узел по ID, если находит - обновляет свойства, если нет - создает.
        String cypher = String.format("MERGE (n%s {%s: $primaryKeyValue}) SET n += $props", labels, primaryKey);

        neo4jClient.query(cypher)
                .bind(primaryKeyValue).to("primaryKeyValue")
                .bind(node.properties()).to("props")
                .run()
                .subscribe();
    }

    /**
     * Создает или обновляет отношение между двумя узлами.
     *
     * @param source           Исходный узел.
     * @param target           Целевой узел.
     * @param relationshipType Тип отношения.
     */
    public void createRelationship(GraphNode source, GraphNode target, String relationshipType) {
        String sourceLabels = buildLabels(source.type());
        String targetLabels = buildLabels(target.type());
        String sourceKey = "Concept".equals(source.type()) ? "name" : "entityId";
        String targetKey = "Concept".equals(target.type()) ? "name" : "entityId";
        String sourceId = (String) source.properties().get(sourceKey);
        String targetId = (String) target.properties().get(targetKey);

        if (sourceId == null || sourceId.isBlank() || targetId == null || targetId.isBlank()) {
            log.warn("Попытка создать связь '{}' с узлом без ID. SourceID: '{}', TargetID: '{}'. Операция пропущена.",
                    relationshipType, sourceId, targetId);
            return;
        }

        String cypher = String.format(
                "MATCH (a%s {%s: $sourceId}), (b%s {%s: $targetId}) " +
                        "MERGE (a)-[r:%s]->(b) " +
                        "SET r.updatedAt = datetime()",
                sourceLabels, sourceKey, targetLabels, targetKey, relationshipType.toUpperCase().replace('-', '_')
        );

        neo4jClient.query(cypher)
                .bind(sourceId).to("sourceId")
                .bind(targetId).to("targetId")
                .run()
                .subscribe();
    }

    private String buildLabels(String primaryType) {
        if ("Concept".equalsIgnoreCase(primaryType)) {
            return ":" + primaryType;
        }
        return ":Entity:" + primaryType;
    }

    private Value toCypherValue(Object value) {
        return Values.value(value);
    }
}
