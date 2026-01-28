package com.example.ragollama.agent.knowledgegraph.domain;

import com.example.ragollama.agent.knowledgegraph.model.GraphNode;
import com.example.ragollama.shared.aop.ResilientDatabaseOperation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.neo4j.core.ReactiveNeo4jClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.regex.Pattern;

/**
 * Сервис для взаимодействия с хранилищем графа знаний (Neo4j).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GraphStorageService {

    private final ReactiveNeo4jClient neo4jClient;

    // Разрешаем только безопасные символы в метках (буквы, цифры, подчеркивание)
    private static final Pattern SAFE_IDENTIFIER_PATTERN = Pattern.compile("^[a-zA-Z0-9_]+$");

    /**
     * Идемпотентно создает или обновляет узел в графе.
     *
     * @param node Узел для создания/обновления.
     * @return {@link Mono<Void>}
     */
    @ResilientDatabaseOperation
    public Mono<Void> createNode(GraphNode node) {
        String primaryKey = "entityId";
        if (node.properties() == null || !node.properties().containsKey(primaryKey)) {
            log.warn("Попытка создать узел типа '{}' без первичного ключа 'entityId'. Операция пропущена.", node.type());
            return Mono.empty();
        }

        if (!isValidIdentifier(node.type())) {
            log.error("Security Alert: Попытка использовать недопустимый тип узла: '{}'. Возможная инъекция.", node.type());
            return Mono.empty();
        }

        String labels = buildLabels(node.type());
        // Используем форматирование строки только для меток, которые мы провалидировали.
        // Параметры передаем через bind.
        String cypher = String.format("MERGE (n%s {%s: $primaryKeyValue}) SET n += $props", labels, primaryKey);

        return neo4jClient.query(cypher)
                .bind(node.properties().get(primaryKey)).to("primaryKeyValue")
                .bind(node.properties()).to("props")
                .run()
                .then();
    }

    /**
     * Идемпотентно создает связь между двумя узлами.
     *
     * @param source           Исходный узел.
     * @param target           Целевой узел.
     * @param relationshipType Тип отношения.
     * @return {@link Mono<Void>}
     */
    @ResilientDatabaseOperation
    public Mono<Void> createRelationship(GraphNode source, GraphNode target, String relationshipType) {
        if (!isValidIdentifier(source.type()) || !isValidIdentifier(target.type()) || !isValidIdentifier(relationshipType)) {
            log.error("Security Alert: Недопустимые идентификаторы в запросе на создание связи. Src: {}, Tgt: {}, Rel: {}",
                    source.type(), target.type(), relationshipType);
            return Mono.empty();
        }

        String sourceKey = "entityId";
        String targetKey = "entityId";
        String sourceId = (String) source.properties().get(sourceKey);
        String targetId = (String) target.properties().get(targetKey);

        if (sourceId == null || sourceId.isBlank() || targetId == null || targetId.isBlank()) {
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
                relationshipType.toUpperCase() // Безопасно, т.к. уже провалидировано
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
        if (!isValidIdentifier(primaryType)) {
            return ":Entity";
        }
        if ("Concept".equalsIgnoreCase(primaryType)) {
            return ":" + primaryType;
        }
        return ":Entity:" + primaryType;
    }

    private boolean isValidIdentifier(String identifier) {
        return identifier != null && SAFE_IDENTIFIER_PATTERN.matcher(identifier).matches();
    }
}
