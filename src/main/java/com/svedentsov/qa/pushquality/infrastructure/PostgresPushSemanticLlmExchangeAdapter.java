package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Append-only storage for the user-visible portion of a semantic LLM call.
 */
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
                    semantic_task_type, provider_name, model_name,
                    prompt_version,
                    request_text, response_text, unavailable_reason,
                    token_usage_confirmed, input_tokens, output_tokens,
                    input_processing_nanos, output_processing_nanos,
                    provider_total_duration_nanos,
                    provider_load_duration_nanos
                ) VALUES (
                    :attemptId, :projectId, :runId, :semanticBatchId,
                    :taskType, :providerName, :modelName, :promptVersion,
                    :requestText, :responseText, :unavailableReason,
                    :tokenUsageConfirmed, :inputTokens, :outputTokens,
                    :inputProcessingNanos, :outputProcessingNanos,
                    :providerTotalDurationNanos,
                    :providerLoadDurationNanos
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
            .bind("requestText", exchange.requestText())
            .bind(
                "tokenUsageConfirmed",
                exchange.tokenUsageConfirmed()
            );
        statement = exchange.inputTokens() == null
            ? statement.bindNull("inputTokens", Integer.class)
            : statement.bind("inputTokens", exchange.inputTokens());
        statement = exchange.outputTokens() == null
            ? statement.bindNull("outputTokens", Integer.class)
            : statement.bind("outputTokens", exchange.outputTokens());
        statement = exchange.providerName() == null
            ? statement.bindNull("providerName", String.class)
            : statement.bind("providerName", exchange.providerName());
        statement = exchange.responseText() == null
            ? statement.bindNull("responseText", String.class)
            : statement.bind("responseText", exchange.responseText());
        statement = exchange.unavailableReason() == null
            ? statement.bindNull("unavailableReason", String.class)
            : statement.bind(
            "unavailableReason",
            exchange.unavailableReason()
        );
        statement = exchange.inputProcessingNanos() == null
            ? statement.bindNull("inputProcessingNanos", Long.class)
            : statement.bind(
            "inputProcessingNanos",
            exchange.inputProcessingNanos()
        );
        statement = exchange.outputProcessingNanos() == null
            ? statement.bindNull("outputProcessingNanos", Long.class)
            : statement.bind(
            "outputProcessingNanos",
            exchange.outputProcessingNanos()
        );
        statement = exchange.providerTotalDurationNanos() == null
            ? statement.bindNull("providerTotalDurationNanos", Long.class)
            : statement.bind(
            "providerTotalDurationNanos",
            exchange.providerTotalDurationNanos()
        );
        statement = exchange.providerLoadDurationNanos() == null
            ? statement.bindNull("providerLoadDurationNanos", Long.class)
            : statement.bind(
            "providerLoadDurationNanos",
            exchange.providerLoadDurationNanos()
        );
        return statement.fetch().rowsUpdated()
            .flatMap(ignored -> find(
                exchange.projectId(),
                exchange.runId(),
                exchange.semanticBatchId(),
                exchange.attemptId()
            )
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "semantic LLM exchange persistence failed"
                )))
                .flatMap(stored -> stored.equals(exchange)
                    ? Mono.<Void>empty()
                    : Mono.error(new IllegalStateException(
                        "semantic LLM exchange idempotency mismatch"
                    ))));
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
                       semantic_task_type, provider_name, model_name,
                       prompt_version,
                       request_text, response_text, unavailable_reason,
                       token_usage_confirmed, input_tokens, output_tokens,
                       input_processing_nanos, output_processing_nanos,
                       provider_total_duration_nanos,
                       provider_load_duration_nanos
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
                row.get("provider_name", String.class),
                row.get("model_name", String.class),
                row.get("prompt_version", String.class),
                row.get("request_text", String.class),
                row.get("response_text", String.class),
                row.get("unavailable_reason", String.class),
                Boolean.TRUE.equals(row.get(
                    "token_usage_confirmed",
                    Boolean.class
                )),
                row.get("input_tokens", Integer.class),
                row.get("output_tokens", Integer.class),
                row.get("input_processing_nanos", Long.class),
                row.get("output_processing_nanos", Long.class),
                row.get("provider_total_duration_nanos", Long.class),
                row.get("provider_load_duration_nanos", Long.class)
            ))
            .one();
    }
}
