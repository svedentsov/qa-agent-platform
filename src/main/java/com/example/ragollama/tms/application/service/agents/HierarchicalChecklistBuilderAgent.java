package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.domain.model.HierarchicalChecklist;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L3 Specialist Agent для построения иерархических чек-листов.
 * Строит иерархический, контекстно-богатый план тестирования.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 * 
 * @see AbstractLlmAgent
 * @see UnifiedLlmClient
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3,
        categories = {"TESTING", "CHECKLIST", "PLANNING"},
        requiresApproval = false
)
public class HierarchicalChecklistBuilderAgent extends AbstractLlmAgent {

    private final PromptService promptService;

    public HierarchicalChecklistBuilderAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            PromptService promptService,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentPromptBuilder promptBuilder) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, promptBuilder);
        this.promptService = promptService;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        String goal = (String) context.getInput("goal");
        String analysisJson = (String) context.getInput("analysis_results_json");
        
        if (goal == null || goal.isBlank()) {
            return Mono.just(AgentResult.failure(getAgentName(), "goal is required"));
        }
        if (analysisJson == null || analysisJson.isBlank()) {
            return Mono.just(AgentResult.failure(getAgentName(), "analysis_results_json is required"));
        }
        
        return promptService.renderAsync("hierarchicalChecklistBuilderPrompt", Map.of(
                        "goal", goal,
                        "analysis_results_json", analysisJson
                ))
                .flatMap(this::executeLlmCall)
                .map(this::parseLlmResponse)
                .map(testPlan -> resultBuilder()
                        .message("Иерархический план тестирования успешно сгенерирован.")
                        .data("testPlan", testPlan)
                        .analyzedAt()
                        .build());
    }

    private HierarchicalChecklist parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, HierarchicalChecklist.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Hierarchical Checklist Builder LLM вернул невалидный JSON.", e);
        }
    }
}