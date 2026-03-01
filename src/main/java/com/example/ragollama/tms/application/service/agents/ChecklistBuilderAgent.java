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

import java.util.HashMap;
import java.util.Map;

/**
 * L3 Specialist Agent для построения чек-листов.
 * Строит комплексный, иерархический чек-лист на основе анализа изменений и цели.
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
        categories = {"TESTING", "CHECKLIST"},
        requiresApproval = false
)
public class ChecklistBuilderAgent extends AbstractLlmAgent {

    private final PromptService promptService;

    public ChecklistBuilderAgent(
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
        
        if (goal == null || goal.isBlank()) {
            return Mono.just(AgentResult.failure(getAgentName(), "goal is required"));
        }
        
        try {
            Map<String, Object> contextForPrompt = new HashMap<>(context.payload());
            contextForPrompt.remove("buildFileContent");

            String analysisJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(contextForPrompt);
            
            return promptService.renderAsync("checklistBuilderPrompt", Map.of(
                            "goal", goal,
                            "analysis_results_json", analysisJson
                    ))
                    .flatMap(this::executeLlmCall)
                    .map(this::parseLlmResponse)
                    .map(checklist -> resultBuilder()
                            .message("Комплексный чек-лист успешно сгенерирован.")
                            .data("checklist", formatChecklistAsMarkdown(checklist))
                            .analyzedAt()
                            .build());

        } catch (JsonProcessingException e) {
            return Mono.just(AgentResult.failure(getAgentName(), "Ошибка сериализации контекста: " + e.getMessage()));
        }
    }

    private HierarchicalChecklist parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, HierarchicalChecklist.class);
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от Checklist Builder LLM: {}", jsonResponse, e);
            throw new ProcessingException("Checklist Builder LLM вернул невалидный JSON.", e);
        }
    }

    private String formatChecklistAsMarkdown(HierarchicalChecklist checklist) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(checklist.title()).append("\n\n");
        sb.append(checklist.summary()).append("\n\n");

        checklist.sections().forEach((title, items) -> {
            sb.append("## ✅ ").append(title).append("\n");
            for (String item : items) {
                sb.append("- [ ] ").append(item).append("\n");
            }
            sb.append("\n");
        });

        return sb.toString();
    }
}