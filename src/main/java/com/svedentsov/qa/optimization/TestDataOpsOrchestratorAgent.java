package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.registry.ToolRegistryService;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L4, category = AgentCategory.DATA, tags = {"test-data", "orchestration", "data-generation"})
@RequiredArgsConstructor
public class TestDataOpsOrchestratorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<ToolRegistryService> toolRegistryProvider;
    private final AgentPipelineExecutionService orchestratorService;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "test-data-ops-orchestrator";
    }

    @Override
    public String getDescription() {
        return "Анализирует запрос на тестовые данные и оркестрирует их генерацию.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("goal");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String goal = (String) context.payload().get("goal");

        ToolRegistryService toolRegistry = toolRegistryProvider.getObject();
        String availableToolsJson = getFilteredToolDescriptions(toolRegistry);

        try {
            String contextJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(context.payload());
            return promptService.renderAsync("testDataOpsOrchestratorPrompt", Map.of(
                            "goal", goal,
                            "context", contextJson,
                            "tools", availableToolsJson
                    )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .flatMap(tuple -> {
                        ComputableGraph.Node nodeToExecute = parseLlmResponseOrFallback(tuple.getT1(), context.payload());
                        Map<String, Object> arguments = new HashMap<>(context.payload());
                        if (nodeToExecute.arguments() != null) {
                            arguments.putAll(nodeToExecute.arguments());
                        }
                        return orchestratorService.runSingleAgent(nodeToExecute.agentName(), new AgentContext(arguments));
                    });

        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации контекста для TestDataOps", e));
        }
    }

    private String getFilteredToolDescriptions(ToolRegistryService toolRegistry) {
        return toolRegistry.getToolDescriptionsAsJson();
    }

    private ComputableGraph.Node parseLlmResponseOrFallback(String jsonResponse, Map<String, Object> originalPayload) {
        try {
            return parseLlmResponse(jsonResponse);
        } catch (ProcessingException e) {
            if (originalPayload.containsKey("classDefinition") && originalPayload.containsKey("count")) {
                log.warn("TestDataOps LLM did not return a valid routing node. Falling back to synthetic-data-builder.", e);
                return new ComputableGraph.Node(
                        "synthetic-data-builder",
                        "synthetic-data-builder",
                        Map.of(),
                        List.of()
                );
            }
            throw e;
        }
    }

    private ComputableGraph.Node parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode node = root.isArray() ? root.path(0) : root;
            if (node.has("node")) {
                node = node.get("node");
            } else if (node.has("selectedNode")) {
                node = node.get("selectedNode");
            } else if (node.has("selectedTool")) {
                node = node.get("selectedTool");
            }

            String agentName = firstText(node, "agentName", "agent_name", "agent", "toolName", "tool_name", "tool", "name");
            if (agentName == null || agentName.isBlank()) {
                throw new ProcessingException("TestDataOps Orchestrator LLM не указал agentName/tool. JSON: " + cleanedJson);
            }

            String id = firstText(node, "id", "nodeId", "node_id");
            Map<String, Object> arguments = firstMap(node, "arguments", "args", "input", "payload", "params");
            List<String> dependencies = firstList(node, "dependencies", "dependsOn", "depends_on");
            return new ComputableGraph.Node(
                    id != null && !id.isBlank() ? id : agentName,
                    agentName,
                    arguments,
                    dependencies
            );
        } catch (JsonProcessingException e) {
            throw new ProcessingException("TestDataOps Orchestrator LLM вернул невалидный JSON.", e);
        }
    }

    private String firstText(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode value = node.get(fieldName);
            if (value != null && value.isTextual() && !value.asText().isBlank()) {
                return value.asText();
            }
        }
        return null;
    }

    private Map<String, Object> firstMap(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode value = node.get(fieldName);
            if (value != null && value.isObject()) {
                return objectMapper.convertValue(value, new TypeReference<>() {
                });
            }
        }
        return Map.of();
    }

    private List<String> firstList(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode value = node.get(fieldName);
            if (value != null && value.isArray()) {
                return objectMapper.convertValue(value, new TypeReference<>() {
                });
            }
        }
        return List.of();
    }
}
