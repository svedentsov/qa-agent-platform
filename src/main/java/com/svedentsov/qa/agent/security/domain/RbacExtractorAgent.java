package com.svedentsov.qa.agent.security.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.SECURITY, tags = {"rbac", "acl", "extraction", "security-analysis"})
@RequiredArgsConstructor
public class RbacExtractorAgent implements ToolAgent {

    private final GitApiClient gitApiClient;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "rbac-extractor";
    }

    @Override
    public String getDescription() {
        return "Extracts RBAC/ACL rules from Java source code with an LLM.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return hasGitInput(context) || hasInlineSourceCode(context);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        if (hasInlineSourceCode(context)) {
            String filePath = stringValue(context.payload().get("filePath"), "DirectSecurityController.java");
            return extractRulesFromCode(sourceCode(context), filePath)
                    .map(this::successResult);
        }

        List<String> changedFiles = (List<String>) context.payload().get("changedFiles");
        String newRef = (String) context.payload().get("newRef");

        log.info("RbacExtractorAgent: analyzing {} changed files in ref '{}'", changedFiles.size(), newRef);

        return Flux.fromIterable(changedFiles)
                .filter(filePath -> filePath.endsWith(".java") && (filePath.contains("controller") || filePath.contains("config")))
                .flatMap(filePath -> gitApiClient.getFileContent(filePath, newRef)
                        .flatMap(content -> extractRulesFromCode(content, filePath))
                        .onErrorResume(e -> {
                            log.error("Failed to process file {}: {}", filePath, e.getMessage());
                            return Mono.empty();
                        }))
                .collectList()
                .map(allRules -> {
                    List<Map<String, String>> flattenedRules = allRules.stream()
                            .flatMap(List::stream)
                            .toList();
                    AgentResult result = successResult(flattenedRules);
                    log.info(result.summary());
                    return result;
                });
    }

    private AgentResult successResult(List<Map<String, String>> rules) {
        String summary = String.format("Security analysis completed. Found %d access rules.", rules.size());
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                summary,
                Map.of("extractedRules", rules)
        );
    }

    private boolean hasGitInput(AgentContext context) {
        return context.payload().containsKey("changedFiles") && context.payload().containsKey("newRef");
    }

    private boolean hasInlineSourceCode(AgentContext context) {
        return !sourceCode(context).isBlank();
    }

    private String sourceCode(AgentContext context) {
        for (String key : List.of("sourceCode", "code", "fileContent")) {
            Object value = context.payload().get(key);
            if (value instanceof String text && !text.isBlank()) {
                return text;
            }
        }
        return "";
    }

    private String stringValue(Object value, String defaultValue) {
        return value instanceof String text && !text.isBlank() ? text : defaultValue;
    }

    private Mono<List<Map<String, String>>> extractRulesFromCode(String code, String filePath) {
        if (code == null || code.isBlank()) {
            return Mono.just(Collections.emptyList());
        }
        return promptService.renderAsync("rbacExtractorPrompt", Map.of("code", code, "filePath", filePath))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                .map(tuple -> parseLlmResponse(tuple.getT1()));
    }

    private List<Map<String, String>> parseLlmResponse(String llmResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(llmResponse);
            if (cleanedJson.isEmpty() || "[]".equals(cleanedJson)) {
                return Collections.emptyList();
            }
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode rulesNode = extractRulesNode(root);
            if (rulesNode == null || rulesNode.isNull()) {
                return Collections.emptyList();
            }
            if (rulesNode.isArray()) {
                return objectMapper.convertValue(rulesNode, new TypeReference<List<Map<String, String>>>() {
                });
            }
            if (rulesNode.isObject()) {
                return List.of(objectMapper.convertValue(rulesNode, new TypeReference<Map<String, String>>() {
                }));
            }
            return Collections.emptyList();
        } catch (JsonProcessingException e) {
            log.error("Failed to parse RBAC JSON from LLM response: {}", llmResponse, e);
            throw new ProcessingException("LLM returned invalid RBAC JSON.", e);
        }
    }

    private JsonNode extractRulesNode(JsonNode root) {
        if (root == null || root.isArray()) {
            return root;
        }
        for (String fieldName : List.of("rules", "extractedRules", "rbacRules", "items", "results")) {
            JsonNode candidate = root.get(fieldName);
            if (candidate != null) {
                return candidate;
            }
        }
        if (root.has("resource") || root.has("action") || root.has("principal")) {
            return root;
        }
        return null;
    }
}
