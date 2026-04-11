package com.svedentsov.qa.agent.knowledgegraph.domain;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.async.ResultCursor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class GraphQueryService {

    private final Driver driver;

    public Flux<Map<String, Object>> executeQuery(String cypherQuery) {
        return executeQuery(cypherQuery, Map.of());
    }

    public Flux<Map<String, Object>> executeQuery(String cypherQuery, Map<String, Object> params) {
        String singleLineQuery = cypherQuery.replace("\n", " ").replaceAll("\\s+", " ");
        log.debug("Выполнение Cypher-запроса: {} | params: {}", singleLineQuery, params);
        return Flux.usingWhen(
                Mono.fromCallable(() -> driver.asyncSession()),
                session -> Mono.fromCompletionStage(session.runAsync(cypherQuery, params))
                        .flatMapMany((ResultCursor cursor) ->
                                Mono.fromCompletionStage(cursor.listAsync()) // CompletionStage<List<Record>>
                                        .flatMapMany(records -> Flux.fromIterable(records))
                                        .map(Record::asMap)
                        ),
                session -> Mono.fromCompletionStage(session.closeAsync())
        );
    }
}
