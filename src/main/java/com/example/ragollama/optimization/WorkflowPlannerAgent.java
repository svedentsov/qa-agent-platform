package com.example.ragollama.optimization;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.registry.ToolRegistryService;
import com.example.ragollama.optimization.model.WorkflowNode;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Slf4j
@Service
@AgentMetadata(level = AgentLevel.L4, category = AgentCategory.STRATEGY, tags = {"workflow", "planning", "orchestration", "dag"})
@RequiredArgsConstructor
public class WorkflowPlannerAgent {

    private final LlmClient llmClient;
    private final ToolRegistryService toolRegistryService;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    public Mono<List<WorkflowNode>> createWorkflow(String goal, Map<String, Object> context) {
        String availableToolsJson = toolRegistryService.getToolDescriptionsAsJson();
        String contextAsJson;
        try {
            contextAsJson = objectMapper.writeValueAsString(context);
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка подготовки контекста для Workflow-планировщика.", e));
        }
        return promptService.renderAsync("workflowPlannerPrompt", Map.of(
                        "goal", goal,
                        "tools", availableToolsJson,
                        "context", contextAsJson
                )).flatMap(promptString -> {
                    log.info("Запрос к LLM-планировщику для построения workflow: '{}'", goal);
                    return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true);
                }).map(tuple -> parseWorkflow(tuple.getT1()))
                .doOnSuccess(plan -> log.info("LLM-планировщик сгенерировал workflow из {} узлов.", plan.size()));
    }

    private List<WorkflowNode> parseWorkflow(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-workflow от LLM: {}", jsonResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON-workflow.", e);
        }
    }
}
