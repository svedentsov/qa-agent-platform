package com.svedentsov.qa.scaffolding;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.stream.Collectors;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L5, category = AgentCategory.STRATEGY, tags = {"orchestration", "governor", "delegation", "executive"})
@RequiredArgsConstructor
public class ExecutiveOrchestratorAgent implements ToolAgent {

    private final ObjectProvider<List<AgentPipeline>> pipelinesProvider;
    private final ObjectProvider<AgentOrchestratorService> orchestratorProvider;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    private record PipelineChoice(String pipelineName, Map<String, Object> arguments) {
    }

    @Override
    public String getName() {
        return "executive-governor";
    }

    @Override
    public String getDescription() {
        return "Анализирует бизнес-цель и делегирует ее выполнение подходящему L4-оркестратору.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("business_goal");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String goal = (String) context.payload().get("business_goal");
        String availablePipelines = getAvailableL4Pipelines();
        return promptService.renderAsync("zeusGovernorPrompt", Map.of(
                "business_goal", goal,
                "l4_pipelines", availablePipelines
        )).flatMap(promptString -> {
            return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true);
        }).flatMap(tuple -> {
            PipelineChoice choice = parseLlmResponse(tuple.getT1());
            log.info("Исполнительный Оркестратор выбрал конвейер '{}' для цели: '{}'", choice.pipelineName(), goal);
            if (isDryRun(context.payload())) {
                Map<String, Object> details = new HashMap<>();
                details.put("businessGoal", goal);
                details.put("selectedPipeline", choice.pipelineName());
                details.put("pipelineArguments", choice.arguments() != null ? choice.arguments() : Map.of());
                details.put("availablePipelines", availablePipelines);
                details.put("dryRun", true);
                return Mono.just(new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Dry run: pipeline selected but not invoked.",
                        details
                ));
            }

            AgentContext pipelineContext = new AgentContext(choice.arguments() != null ? choice.arguments() : Map.of());
            // Лениво получаем оркестратор, чтобы избежать циклов
            return orchestratorProvider.getObject().invoke(choice.pipelineName(), pipelineContext)
                    .map(results -> {
                        // Возвращаем результат последнего агента из вызванного конвейера
                        if (results.isEmpty()) {
                            return new AgentResult(getName(), AgentResult.Status.FAILURE, "Выбранный конвейер не вернул результата.", Map.of());
                        }
                        return results.getLast();
                    });
        });
    }

    private PipelineChoice parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            JsonNode node = unwrapChoiceNode(objectMapper.readTree(cleanedJson));
            String pipelineName = firstText(node, "pipelineName", "pipeline_name", "selectedPipeline", "pipeline");
            JsonNode argumentsNode = firstNode(node, "arguments", "args", "payload", "context");
            Map<String, Object> arguments = argumentsNode == null || argumentsNode.isNull()
                    ? Map.of()
                    : objectMapper.convertValue(argumentsNode, new TypeReference<>() {
                    });
            if (pipelineName == null || pipelineName.isBlank()) {
                return objectMapper.readValue(node.toString(), new TypeReference<>() {
                });
            }
            return new PipelineChoice(pipelineName, arguments);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new ProcessingException("ExecutiveOrchestratorAgent LLM вернул невалидный JSON.", e);
        }
    }

    private JsonNode unwrapChoiceNode(JsonNode root) {
        if (root == null || root.isNull()) {
            throw new ProcessingException("ExecutiveOrchestratorAgent LLM returned empty JSON.");
        }
        if (root.isArray() && !root.isEmpty()) {
            return root.get(0);
        }
        for (String field : List.of("choice", "pipelineChoice", "delegation", "result")) {
            JsonNode node = root.get(field);
            if (node != null && node.isObject()) {
                return node;
            }
        }
        return root;
    }

    private JsonNode firstNode(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode value = node.get(fieldName);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String firstText(JsonNode node, String... fieldNames) {
        JsonNode value = firstNode(node, fieldNames);
        return value != null && !value.isNull() ? value.asText() : null;
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private String getAvailableL4Pipelines() {
        return pipelinesProvider.getIfAvailable(List::of).stream()
                .filter(p -> p.getClass().isAnnotationPresent(AgentMetadata.class) &&
                        p.getClass().getAnnotation(AgentMetadata.class).level() == AgentLevel.L4)
                .map(AgentPipeline::getName)
                .collect(Collectors.joining(", "));
    }
}
