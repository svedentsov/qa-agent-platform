package com.svedentsov.qa.agent.datageneration.impl;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.datageneration.domain.DataSubsetService;
import com.svedentsov.qa.agent.datageneration.model.DataSubsetResult;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L2,
        category = AgentCategory.DATA,
        tags = {"data-subset", "masking", "pii", "sql"},
        requiresApproval = true,
        permissions = {"DATA_MASKING_APPROVE"},
        readScopes = {"database:schema", "database:sample"},
        writeScopes = {"database:masked-subset"},
        riskLevel = "HIGH"
)
@RequiredArgsConstructor
public class DataSubsetMaskerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final DataSubsetService dataSubsetService;

    @Override
    public String getName() {
        return "data-subset-masker";
    }

    @Override
    public String getDescription() {
        return "Генерирует SQL для создания репрезентативного подмножества данных и маскирует в нем PII.";
    }

    @Override
    public Map<String, Object> getInputSchema() {
        return Map.of(
                "type", "object",
                "additionalProperties", true,
                "required", List.of("tableSchema", "goal"),
                "properties", Map.of(
                        "tableSchema", Map.of(
                                "type", "string",
                                "description", "SQL DDL schema used to generate a representative subset."
                        ),
                        "goal", Map.of(
                                "type", "string",
                                "description", "Subset and masking objective."
                        ),
                        "limit", Map.of(
                                "type", "integer",
                                "minimum", 1,
                                "description", "Maximum number of representative rows."
                        ),
                        "dryRun", Map.of(
                                "type", "boolean",
                                "description", "Generate SQL without executing or masking the subset."
                        )
                )
        );
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("tableSchema") && context.payload().containsKey("goal");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String tableSchema = (String) context.payload().get("tableSchema");
        String goal = (String) context.payload().get("goal");
        int limit = toInt(context.payload().get("limit"), 100);
        boolean dryRun = isDryRun(context.payload());

        if (!hasText(tableSchema) || !hasText(goal)) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Data subset masking requires tableSchema and goal before SQL generation.",
                    Map.of(
                            "missingFields", List.of(
                                    hasText(tableSchema) ? "" : "tableSchema",
                                    hasText(goal) ? "" : "goal"
                            ).stream().filter(this::hasText).toList(),
                            "dryRun", dryRun
                    )
            ));
        }

        return generateSql(tableSchema, goal, limit)
                .flatMap(generatedSql -> Mono.fromCallable(() -> {
                            if (dryRun) {
                                return new AgentResult(
                                        getName(),
                                        AgentResult.Status.SUCCESS,
                                        "Dry run: SQL generated; subset execution and masking skipped.",
                                        Map.of(
                                                "generatedSql", generatedSql,
                                                "limit", limit,
                                                "dryRun", true
                                        )
                                );
                            }
                            List<Map<String, Object>> maskedData = dataSubsetService.executeAndMask(generatedSql);
                            int rowsSelected = maskedData.size();
                            List<Map<String, Object>> returnedData = maskedData.stream().limit(limit).toList();
                            int rowsReturned = returnedData.size();

                            DataSubsetResult result = new DataSubsetResult(generatedSql, rowsSelected, rowsReturned, returnedData);
                            String summary = String.format(
                                    "Успешно сгенерирован SQL и создано подмножество из %d строк (%d возвращено).",
                                    rowsSelected, rowsReturned
                            );

                            return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, Map.of("subsetResult", result));
                        }).subscribeOn(Schedulers.boundedElastic())
                );
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private int toInt(Object value, int defaultValue) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String string && !string.isBlank()) {
            return Integer.parseInt(string);
        }
        return defaultValue;
    }

    private Mono<String> generateSql(String schema, String goal, int limit) {
        return promptService.renderAsync("dataSubsetSqlGeneratorPrompt", Map.of(
                "table_schema", schema,
                "goal", goal,
                "limit", limit * 5
        )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED)
                .map(tuple -> tuple.getT1().replaceAll("(?i)```sql|```", "").trim()));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
