package com.svedentsov.qa.agentops.infrastructure.persistence;

import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Repository
public class AgentOpsRunReadModelRepositoryImpl implements AgentOpsRunReadModelRepository {

    private final DatabaseClient databaseClient;

    public AgentOpsRunReadModelRepositoryImpl(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Flux<AgentRunReadModel> findRuns(Instant start, Instant end, UUID projectId, int limit) {
        String sql = """
                SELECT
                    aeh.id,
                    aeh.project_id,
                    aeh.agent_name,
                    aeh.input_payload,
                    aeh.output_result,
                    COALESCE(
                        NULLIF(aeh.input_payload->>'agentLevel', ''),
                        NULLIF(aeh.input_payload->>'agent_level', ''),
                        NULLIF(aeh.input_payload->>'agentGroup', ''),
                        NULLIF(aeh.input_payload->>'agent_group', ''),
                        NULLIF(aeh.input_payload->>'level', ''),
                        NULLIF(aeh.output_result->>'agentLevel', ''),
                        NULLIF(aeh.output_result->>'agent_level', ''),
                        NULLIF(aeh.output_result#>>'{data,agentLevel}', ''),
                        NULLIF(aeh.output_result#>>'{data,agent_level}', ''),
                        NULLIF(aeh.output_result#>>'{metrics,agentLevel}', ''),
                        NULLIF(aeh.output_result#>>'{metrics,agent_level}', '')
                    ) AS agent_level,
                    aeh.status,
                    aeh.duration_ms,
                    aeh.started_at,
                    COALESCE(
                        NULLIF(aeh.input_payload->>'model', ''),
                        NULLIF(aeh.input_payload->>'modelName', ''),
                        NULLIF(aeh.input_payload->>'model_name', ''),
                        NULLIF(aeh.input_payload#>>'{llm,model}', ''),
                        NULLIF(aeh.input_payload#>>'{model,name}', ''),
                        NULLIF(aeh.output_result->>'model', ''),
                        NULLIF(aeh.output_result->>'modelName', ''),
                        NULLIF(aeh.output_result->>'model_name', ''),
                        NULLIF(aeh.output_result#>>'{data,model}', ''),
                        NULLIF(aeh.output_result#>>'{data,modelName}', ''),
                        NULLIF(aeh.output_result#>>'{data,model_name}', ''),
                        NULLIF(aeh.output_result#>>'{metrics,model}', ''),
                        NULLIF(aeh.output_result#>>'{metrics,modelName}', ''),
                        NULLIF(aeh.output_result#>>'{metrics,model_name}', ''),
                        NULLIF(aeh.output_result#>>'{usage,model}', ''),
                        NULLIF(aeh.output_result#>>'{usage,modelName}', ''),
                        NULLIF(aeh.output_result#>>'{usage,model_name}', ''),
                        NULLIF(atu_usage.atu_model_name, '')
                    ) AS model_name,
                    COALESCE(
                        NULLIF(aeh.output_result->>'costUsd', '')::double precision,
                        NULLIF(aeh.output_result->>'cost_usd', '')::double precision,
                        NULLIF(aeh.output_result->>'totalCostUsd', '')::double precision,
                        NULLIF(aeh.output_result->>'total_cost_usd', '')::double precision,
                        NULLIF(aeh.output_result->>'cost', '')::double precision,
                        NULLIF(aeh.output_result#>>'{data,costUsd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{data,cost_usd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{data,totalCostUsd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{data,total_cost_usd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{metrics,costUsd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{metrics,cost_usd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{metrics,totalCostUsd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{metrics,total_cost_usd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{usage,totalCostUsd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{usage,total_cost_usd}', '')::double precision,
                        atu_usage.atu_total_cost_usd
                    ) AS cost_usd,
                    COALESCE(
                        NULLIF(aeh.output_result->>'totalTokens', '')::integer,
                        NULLIF(aeh.output_result->>'total_tokens', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,totalTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,total_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{metrics,totalTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{metrics,total_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,totalTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,total_tokens}', '')::integer,
                        CASE
                            WHEN NULLIF(aeh.output_result->>'inputTokens', '') IS NOT NULL OR NULLIF(aeh.output_result->>'outputTokens', '') IS NOT NULL
                                THEN COALESCE(NULLIF(aeh.output_result->>'inputTokens', '')::integer, 0)
                                     + COALESCE(NULLIF(aeh.output_result->>'outputTokens', '')::integer, 0)
                            WHEN NULLIF(aeh.output_result#>>'{data,inputTokens}', '') IS NOT NULL OR NULLIF(aeh.output_result#>>'{data,outputTokens}', '') IS NOT NULL
                                THEN COALESCE(NULLIF(aeh.output_result#>>'{data,inputTokens}', '')::integer, 0)
                                     + COALESCE(NULLIF(aeh.output_result#>>'{data,outputTokens}', '')::integer, 0)
                            WHEN NULLIF(aeh.output_result#>>'{metrics,inputTokens}', '') IS NOT NULL OR NULLIF(aeh.output_result#>>'{metrics,outputTokens}', '') IS NOT NULL
                                THEN COALESCE(NULLIF(aeh.output_result#>>'{metrics,inputTokens}', '')::integer, 0)
                                     + COALESCE(NULLIF(aeh.output_result#>>'{metrics,outputTokens}', '')::integer, 0)
                            WHEN NULLIF(aeh.output_result->>'promptTokens', '') IS NOT NULL OR NULLIF(aeh.output_result->>'completionTokens', '') IS NOT NULL
                                THEN COALESCE(NULLIF(aeh.output_result->>'promptTokens', '')::integer, 0)
                                     + COALESCE(NULLIF(aeh.output_result->>'completionTokens', '')::integer, 0)
                            WHEN NULLIF(aeh.output_result#>>'{usage,inputTokens}', '') IS NOT NULL OR NULLIF(aeh.output_result#>>'{usage,outputTokens}', '') IS NOT NULL
                                THEN COALESCE(NULLIF(aeh.output_result#>>'{usage,inputTokens}', '')::integer, 0)
                                     + COALESCE(NULLIF(aeh.output_result#>>'{usage,outputTokens}', '')::integer, 0)
                            WHEN NULLIF(aeh.output_result#>>'{usage,prompt_tokens}', '') IS NOT NULL OR NULLIF(aeh.output_result#>>'{usage,completion_tokens}', '') IS NOT NULL
                                THEN COALESCE(NULLIF(aeh.output_result#>>'{usage,prompt_tokens}', '')::integer, 0)
                                     + COALESCE(NULLIF(aeh.output_result#>>'{usage,completion_tokens}', '')::integer, 0)
                        END,
                        atu_usage.atu_total_tokens,
                        tc_tokens.tc_total_tokens,
                        CASE
                            WHEN tc_tokens.tc_input_tokens IS NOT NULL OR tc_tokens.tc_output_tokens IS NOT NULL
                                THEN COALESCE(tc_tokens.tc_input_tokens, 0) + COALESCE(tc_tokens.tc_output_tokens, 0)
                        END
                    ) AS total_tokens,
                    COALESCE(
                        NULLIF(aeh.output_result->>'inputTokens', '')::integer,
                        NULLIF(aeh.output_result->>'input_tokens', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,inputTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,input_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{metrics,inputTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{metrics,input_tokens}', '')::integer,
                        NULLIF(aeh.output_result->>'promptTokens', '')::integer,
                        NULLIF(aeh.output_result->>'prompt_tokens', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,inputTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,input_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,promptTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,prompt_tokens}', '')::integer,
                        atu_usage.atu_input_tokens,
                        tc_tokens.tc_input_tokens
                    ) AS input_tokens,
                    COALESCE(
                        NULLIF(aeh.output_result->>'outputTokens', '')::integer,
                        NULLIF(aeh.output_result->>'output_tokens', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,outputTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,output_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{metrics,outputTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{metrics,output_tokens}', '')::integer,
                        NULLIF(aeh.output_result->>'completionTokens', '')::integer,
                        NULLIF(aeh.output_result->>'completion_tokens', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,outputTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,output_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,completionTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,completion_tokens}', '')::integer,
                        atu_usage.atu_output_tokens,
                        tc_tokens.tc_output_tokens
                    ) AS output_tokens,
                    COALESCE(
                        NULLIF(aeh.output_result->>'retryCount', '')::integer,
                        NULLIF(aeh.output_result->>'retry_count', '')::integer,
                        NULLIF(aeh.input_payload->>'retryCount', '')::integer
                    ) AS retry_count,
                    NULLIF(aeh.output_result->>'verdict', '') AS verdict,
                    COALESCE(
                        NULLIF(aeh.output_result->>'baselineCostDeltaPercent', '')::double precision,
                        NULLIF(aeh.output_result->>'baseline_cost_delta_percent', '')::double precision,
                        NULLIF(aeh.output_result->>'costDeltaPercent', '')::double precision,
                        NULLIF(aeh.output_result->>'cost_delta_percent', '')::double precision,
                        NULLIF(aeh.output_result#>>'{metrics,baselineCostDeltaPercent}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{metrics,baseline_cost_delta_percent}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{metrics,costDeltaPercent}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{metrics,cost_delta_percent}', '')::double precision
                    ) AS baseline_cost_delta_percent
                FROM agent_execution_history aeh
                LEFT JOIN LATERAL (
                    SELECT
                        SUM(atu.prompt_tokens)::integer AS atu_input_tokens,
                        SUM(atu.completion_tokens)::integer AS atu_output_tokens,
                        SUM(atu.total_tokens)::integer AS atu_total_tokens,
                        SUM(atu.total_cost_usd)::double precision AS atu_total_cost_usd,
                        MAX(atu.model_name) AS atu_model_name
                    FROM agent_token_usage atu
                    WHERE atu.execution_id = aeh.id::text
                       OR (aeh.execution_id IS NOT NULL AND atu.execution_id = aeh.execution_id::text)
                ) AS atu_usage ON TRUE
                LEFT JOIN LATERAL (
                    SELECT
                        SUM(tc.input_tokens)::integer AS tc_input_tokens,
                        SUM(tc.output_tokens)::integer AS tc_output_tokens,
                        SUM(COALESCE(tc.input_tokens, 0) + COALESCE(tc.output_tokens, 0))::integer AS tc_total_tokens
                    FROM jsonb_path_query(aeh.output_result, '$.**.testCaseIds[*]') AS tc_id(token_id)
                    JOIN test_cases tc ON tc.id::text = trim(both '"' from tc_id.token_id::text)
                ) AS tc_tokens ON TRUE
                WHERE aeh.started_at >= :start
                  AND aeh.started_at <= :end
                  AND (:projectId IS NULL OR aeh.project_id = :projectId)
                ORDER BY aeh.started_at DESC
                LIMIT :limit
                """;

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("start", OffsetDateTime.ofInstant(start, ZoneOffset.UTC))
                .bind("end", OffsetDateTime.ofInstant(end, ZoneOffset.UTC));
        spec = projectId == null ? spec.bindNull("projectId", UUID.class) : spec.bind("projectId", projectId);

        return spec
                .bind("limit", Math.max(limit, 1))
                .map(this::mapRow)
                .all();
    }

    @Override
    public Mono<AgentRunReadModel> findRunById(UUID runId, UUID projectId) {
        String sql = """
                SELECT
                    aeh.id,
                    aeh.project_id,
                    aeh.agent_name,
                    aeh.input_payload,
                    aeh.output_result,
                    COALESCE(
                        NULLIF(aeh.input_payload->>'agentLevel', ''),
                        NULLIF(aeh.input_payload->>'agent_level', ''),
                        NULLIF(aeh.input_payload->>'agentGroup', ''),
                        NULLIF(aeh.input_payload->>'agent_group', ''),
                        NULLIF(aeh.input_payload->>'level', ''),
                        NULLIF(aeh.output_result->>'agentLevel', ''),
                        NULLIF(aeh.output_result->>'agent_level', ''),
                        NULLIF(aeh.output_result#>>'{data,agentLevel}', ''),
                        NULLIF(aeh.output_result#>>'{data,agent_level}', ''),
                        NULLIF(aeh.output_result#>>'{metrics,agentLevel}', ''),
                        NULLIF(aeh.output_result#>>'{metrics,agent_level}', '')
                    ) AS agent_level,
                    aeh.status,
                    aeh.duration_ms,
                    aeh.started_at,
                    COALESCE(
                        NULLIF(aeh.input_payload->>'model', ''),
                        NULLIF(aeh.input_payload->>'modelName', ''),
                        NULLIF(aeh.input_payload->>'model_name', ''),
                        NULLIF(aeh.input_payload#>>'{llm,model}', ''),
                        NULLIF(aeh.input_payload#>>'{model,name}', ''),
                        NULLIF(aeh.output_result->>'model', ''),
                        NULLIF(aeh.output_result->>'modelName', ''),
                        NULLIF(aeh.output_result->>'model_name', ''),
                        NULLIF(aeh.output_result#>>'{data,model}', ''),
                        NULLIF(aeh.output_result#>>'{data,modelName}', ''),
                        NULLIF(aeh.output_result#>>'{data,model_name}', ''),
                        NULLIF(aeh.output_result#>>'{metrics,model}', ''),
                        NULLIF(aeh.output_result#>>'{metrics,modelName}', ''),
                        NULLIF(aeh.output_result#>>'{metrics,model_name}', ''),
                        NULLIF(aeh.output_result#>>'{usage,model}', ''),
                        NULLIF(aeh.output_result#>>'{usage,modelName}', ''),
                        NULLIF(aeh.output_result#>>'{usage,model_name}', ''),
                        NULLIF(atu_usage.atu_model_name, '')
                    ) AS model_name,
                    COALESCE(
                        NULLIF(aeh.output_result->>'costUsd', '')::double precision,
                        NULLIF(aeh.output_result->>'cost_usd', '')::double precision,
                        NULLIF(aeh.output_result->>'totalCostUsd', '')::double precision,
                        NULLIF(aeh.output_result->>'total_cost_usd', '')::double precision,
                        NULLIF(aeh.output_result->>'cost', '')::double precision,
                        NULLIF(aeh.output_result#>>'{data,costUsd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{data,cost_usd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{metrics,costUsd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{metrics,cost_usd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{usage,totalCostUsd}', '')::double precision,
                        NULLIF(aeh.output_result#>>'{usage,total_cost_usd}', '')::double precision,
                        atu_usage.atu_total_cost_usd
                    ) AS cost_usd,
                    COALESCE(
                        NULLIF(aeh.output_result->>'totalTokens', '')::integer,
                        NULLIF(aeh.output_result->>'total_tokens', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,totalTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,total_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{metrics,totalTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{metrics,total_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,totalTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,total_tokens}', '')::integer,
                        CASE
                            WHEN NULLIF(aeh.output_result->>'inputTokens', '') IS NOT NULL OR NULLIF(aeh.output_result->>'outputTokens', '') IS NOT NULL
                                THEN COALESCE(NULLIF(aeh.output_result->>'inputTokens', '')::integer, 0)
                                     + COALESCE(NULLIF(aeh.output_result->>'outputTokens', '')::integer, 0)
                            WHEN NULLIF(aeh.output_result->>'promptTokens', '') IS NOT NULL OR NULLIF(aeh.output_result->>'completionTokens', '') IS NOT NULL
                                THEN COALESCE(NULLIF(aeh.output_result->>'promptTokens', '')::integer, 0)
                                     + COALESCE(NULLIF(aeh.output_result->>'completionTokens', '')::integer, 0)
                        END,
                        atu_usage.atu_total_tokens
                    ) AS total_tokens,
                    COALESCE(
                        NULLIF(aeh.output_result->>'inputTokens', '')::integer,
                        NULLIF(aeh.output_result->>'input_tokens', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,inputTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,input_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{metrics,inputTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{metrics,input_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,inputTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,input_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,usage,promptTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,usage,prompt_tokens}', '')::integer,
                        NULLIF(aeh.output_result->>'promptTokens', '')::integer,
                        NULLIF(aeh.output_result->>'prompt_tokens', '')::integer,
                        atu_usage.atu_input_tokens
                    ) AS input_tokens,
                    COALESCE(
                        NULLIF(aeh.output_result->>'outputTokens', '')::integer,
                        NULLIF(aeh.output_result->>'output_tokens', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,outputTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,output_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{metrics,outputTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{metrics,output_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,outputTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{usage,output_tokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,usage,completionTokens}', '')::integer,
                        NULLIF(aeh.output_result#>>'{data,usage,completion_tokens}', '')::integer,
                        NULLIF(aeh.output_result->>'completionTokens', '')::integer,
                        NULLIF(aeh.output_result->>'completion_tokens', '')::integer,
                        atu_usage.atu_output_tokens
                    ) AS output_tokens,
                    COALESCE(
                        NULLIF(aeh.output_result->>'retryCount', '')::integer,
                        NULLIF(aeh.output_result->>'retry_count', '')::integer,
                        NULLIF(aeh.input_payload->>'retryCount', '')::integer
                    ) AS retry_count,
                    NULLIF(aeh.output_result->>'verdict', '') AS verdict,
                    COALESCE(
                        NULLIF(aeh.output_result->>'baselineCostDeltaPercent', '')::double precision,
                        NULLIF(aeh.output_result->>'baseline_cost_delta_percent', '')::double precision,
                        NULLIF(aeh.output_result->>'costDeltaPercent', '')::double precision,
                        NULLIF(aeh.output_result->>'cost_delta_percent', '')::double precision
                    ) AS baseline_cost_delta_percent
                FROM agent_execution_history aeh
                LEFT JOIN LATERAL (
                    SELECT
                        SUM(atu.prompt_tokens)::integer AS atu_input_tokens,
                        SUM(atu.completion_tokens)::integer AS atu_output_tokens,
                        SUM(atu.total_tokens)::integer AS atu_total_tokens,
                        SUM(atu.total_cost_usd)::double precision AS atu_total_cost_usd,
                        MAX(atu.model_name) AS atu_model_name
                    FROM agent_token_usage atu
                    WHERE atu.execution_id = aeh.id::text
                       OR (aeh.execution_id IS NOT NULL AND atu.execution_id = aeh.execution_id::text)
                ) AS atu_usage ON TRUE
                WHERE aeh.id = :runId
                  AND (:projectId IS NULL OR aeh.project_id = :projectId)
                LIMIT 1
                """;

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("runId", runId);
        spec = projectId == null ? spec.bindNull("projectId", UUID.class) : spec.bind("projectId", projectId);

        return spec
                .map(this::mapRow)
                .one();
    }

    private AgentRunReadModel mapRow(Row row, RowMetadata metadata) {
        return AgentRunReadModel.builder()
                .id(row.get("id", UUID.class))
                .projectId(row.get("project_id", UUID.class))
                .agentName(row.get("agent_name", String.class))
                .agentLevel(row.get("agent_level", String.class))
                .status(row.get("status", String.class))
                .durationMs(row.get("duration_ms", Long.class))
                .startedAt(row.get("started_at", OffsetDateTime.class))
                .modelName(row.get("model_name", String.class))
                .costUsd(row.get("cost_usd", Double.class))
                .totalTokens(row.get("total_tokens", Integer.class))
                .inputTokens(row.get("input_tokens", Integer.class))
                .outputTokens(row.get("output_tokens", Integer.class))
                .retryCount(row.get("retry_count", Integer.class))
                .verdict(row.get("verdict", String.class))
                .baselineCostDeltaPercent(row.get("baseline_cost_delta_percent", Double.class))
                .inputPayload(row.get("input_payload", io.r2dbc.postgresql.codec.Json.class))
                .outputResult(row.get("output_result", io.r2dbc.postgresql.codec.Json.class))
                .build();
    }
}
