package com.svedentsov.rag.agent.strategy.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.*;
import com.svedentsov.rag.agent.analytics.model.BugPatternReport;
import com.svedentsov.rag.agent.strategy.model.SprintPlan;
import com.svedentsov.rag.shared.exception.ProcessingException;
import com.svedentsov.rag.shared.llm.LlmClient;
import com.svedentsov.rag.shared.llm.ModelCapability;
import com.svedentsov.rag.shared.prompts.PromptService;
import com.svedentsov.rag.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.STRATEGY, tags = {"sprint-planning", "bugs", "planning", "agile"})
@RequiredArgsConstructor
public class SprintPlannerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "sprint-planner";
    }

    @Override
    public String getDescription() {
        return "Анализирует паттерны багов и формирует план на спринт.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("bugPatternReport");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        BugPatternReport bugPatternReport = (BugPatternReport) context.payload().get("bugPatternReport");

        try {
            String reportJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(bugPatternReport);
            return promptService.renderAsync("sprintPlannerPrompt", Map.of("bug_pattern_report_json", reportJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(plan -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            plan.sprintGoal(),
                            Map.of("sprintPlan", plan)
                    ));

        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации отчета о паттернах багов", e));
        }
    }

    private SprintPlan parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, SprintPlan.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Sprint Planner LLM вернул невалидный JSON.", e);
        }
    }
}
