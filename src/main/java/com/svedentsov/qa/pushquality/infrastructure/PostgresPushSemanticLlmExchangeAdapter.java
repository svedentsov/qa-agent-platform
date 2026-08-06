package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Append-only storage for the user-visible portion of a semantic LLM call. */
@Repository
public class PostgresPushSemanticLlmExchangeAdapter
        implements PushSemanticLlmExchangePort {

    private final DatabaseClient database;

    public PostgresPushSemanticLlmExchangeAdapter(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<Void> record(Exchange exchange) {
        Objects.requireNonNull(exchange, "exchange");
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                INSERT INTO push_semantic_llm_exchanges (
                    attempt_id, project_id, run_id, semantic_batch_id,
                    semantic_task_type, model_name, prompt_version,
                    request_text, response_text, unavailable_reason
                ) VALUES (
                    :attemptId, :projectId, :runId, :semanticBatchId,
                    :taskType, :modelName, :promptVersion,
                    :requestText, :responseText, :unavailableReason
                )
                ON CONFLICT (attempt_id) DO NOTHING
                """)
                .bind("attemptId", exchange.attemptId())
                .bind("projectId", exchange.projectId())
                .bind("runId", exchange.runId())
                .bind("semanticBatchId", exchange.semanticBatchId())
                .bind("taskType", exchange.taskType())
                .bind("modelName", exchange.modelName())
                .bind("promptVersion", exchange.promptVersion())
                .bind("requestText", exchange.requestText());
        statement = exchange.responseText() == null
                ? statement.bindNull("responseText", String.class)
                : statement.bind("responseText", exchange.responseText());
        statement = exchange.unavailableReason() == null
                ? statement.bindNull("unavailableReason", String.class)
                : statement.bind(
                        "unavailableReason",
                        exchange.unavailableReason()
                );
        return statement.fetch().rowsUpdated().then();
    }

    @Override
    public Mono<Exchange> find(
            UUID projectId,
            UUID runId,
            UUID semanticBatchId,
            UUID attemptId
    ) {
        return database.sql("""
                SELECT attempt_id, project_id, run_id, semantic_batch_id,
                       semantic_task_type, model_name, prompt_version,
                       request_text, response_text, unavailable_reason
                  FROM push_semantic_llm_exchanges
                 WHERE project_id = :projectId
                   AND run_id = :runId
                   AND semantic_batch_id = :semanticBatchId
                   AND attempt_id = :attemptId
                """)
                .bind("projectId", Objects.requireNonNull(
                        projectId, "projectId"))
                .bind("runId", Objects.requireNonNull(runId, "runId"))
                .bind("semanticBatchId", Objects.requireNonNull(
                        semanticBatchId, "semanticBatchId"))
                .bind("attemptId", Objects.requireNonNull(
                        attemptId, "attemptId"))
                .map((row, ignored) -> new Exchange(
                        row.get("attempt_id", UUID.class),
                        row.get("project_id", UUID.class),
                        row.get("run_id", UUID.class),
                        row.get("semantic_batch_id", UUID.class),
                        row.get("semantic_task_type", String.class),
                        row.get("model_name", String.class),
                        row.get("prompt_version", String.class),
                        row.get("request_text", String.class),
                        row.get("response_text", String.class),
                        row.get("unavailable_reason", String.class)
                ))
                .one();
    }
}
