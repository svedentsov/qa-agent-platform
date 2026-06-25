package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.optimization.model.PrioritizedBacklog;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L4, category = AgentCategory.STRATEGY, tags = {"prioritization", "backlog", "planning", "sprint"})
@RequiredArgsConstructor
public class PrioritizationAgent implements ToolAgent {

    private final ProjectHealthAggregatorService healthAggregatorService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "prioritization";
    }

    @Override
    public String getDescription() {
        return "Анализирует комплексные отчеты о здоровье проекта и генерирует приоритизированный бэклог.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("goal");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String goal = (String) context.payload().get("goal");

        if (isDryRun(context.payload())) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: prioritization workflow validated without aggregating project health reports.",
                    Map.of(
                            "goal", goal,
                            "dryRun", true,
                            "wouldAggregateHealthReports", true,
                            "wouldCallLlm", true
                    )
            ));
        }

        return Mono.fromFuture(healthAggregatorService.aggregateHealthReports(context))
                .flatMap(healthReport -> {
                    try {
                        String reportJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(healthReport);
                        return promptService.renderAsync("prioritizationAgentPrompt", Map.of(
                                        "sprint_goal", goal,
                                        "health_report_json", reportJson
                                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                                .map(tuple -> parseLlmResponse(tuple.getT1()))
                                .map(backlog -> new AgentResult(
                                        getName(),
                                        AgentResult.Status.SUCCESS,
                                        "Бэклог успешно приоритизирован. Цель: " + backlog.sprintGoal(),
                                        Map.of("prioritizedBacklog", backlog)
                                ));
                    } catch (JsonProcessingException e) {
                        return Mono.error(new ProcessingException("Ошибка сериализации отчета о здоровье.", e));
                    }
                });
    }

    private PrioritizedBacklog parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode backlogNode = unwrapBacklogNode(root);
            return objectMapper.treeToValue(backlogNode, PrioritizedBacklog.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("PrioritizationAgent LLM вернул невалидный JSON.", e);
        }
    }
    private JsonNode unwrapBacklogNode(JsonNode root) {
        for (String field : java.util.List.of("prioritizedBacklog", "backlog", "result", "data")) {
            JsonNode node = root.get(field);
            if (node != null && node.isObject()) {
                return node;
            }
        }
        return root;
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
