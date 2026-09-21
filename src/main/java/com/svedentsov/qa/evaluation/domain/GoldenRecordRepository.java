package com.svedentsov.qa.evaluation.domain;

import com.svedentsov.qa.evaluation.model.GoldenRecord;
import io.r2dbc.spi.Row;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class GoldenRecordRepository {

    private static final String SELECT_BY_PROJECT = """
            SELECT project_id, query_id, query_text, expected_document_ids
              FROM rag_evaluation_golden_records
             WHERE project_id = :projectId
             ORDER BY query_id
            """;

    private final DatabaseClient databaseClient;

    public Flux<GoldenRecord> findAll(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId must not be null");
        return databaseClient.sql(SELECT_BY_PROJECT)
                .bind("projectId", projectId)
                .map((row, metadata) -> map(row))
                .all();
    }

    public Mono<Void> save(GoldenRecord newRecord) {
        Objects.requireNonNull(newRecord, "newRecord must not be null");
        Objects.requireNonNull(newRecord.projectId(), "newRecord.projectId must not be null");
        Objects.requireNonNull(newRecord.queryId(), "newRecord.queryId must not be null");
        Objects.requireNonNull(newRecord.queryText(), "newRecord.queryText must not be null");
        Set<String> expectedDocumentIds = Objects.requireNonNull(
                newRecord.expectedDocumentIds(), "newRecord.expectedDocumentIds must not be null");

        return databaseClient.sql("""
                INSERT INTO rag_evaluation_golden_records(
                    project_id, query_id, query_text, expected_document_ids
                ) VALUES (
                    :projectId, :queryId, :queryText, CAST(:expectedDocumentIds AS text[])
                )
                """)
                .bind("projectId", newRecord.projectId())
                .bind("queryId", newRecord.queryId())
                .bind("queryText", newRecord.queryText())
                .bind("expectedDocumentIds", expectedDocumentIds.toArray(String[]::new))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private GoldenRecord map(Row row) {
        String[] expectedDocumentIds = Objects.requireNonNull(
                row.get("expected_document_ids", String[].class),
                "Database returned NULL expected_document_ids");
        return new GoldenRecord(
                Objects.requireNonNull(row.get("project_id", UUID.class), "Database returned NULL project_id"),
                Objects.requireNonNull(row.get("query_id", String.class), "Database returned NULL query_id"),
                Objects.requireNonNull(row.get("query_text", String.class), "Database returned NULL query_text"),
                Set.copyOf(Arrays.asList(expectedDocumentIds))
        );
    }
}
