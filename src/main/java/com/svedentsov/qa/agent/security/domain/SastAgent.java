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
import com.svedentsov.qa.agent.security.model.SecurityFinding;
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
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.SECURITY, tags = {"sast", "vulnerability", "security-scan"})
@RequiredArgsConstructor
public class SastAgent implements ToolAgent {

    private final GitApiClient gitApiClient;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "sast";
    }

    @Override
    public String getDescription() {
        return "Runs SAST analysis for Java source code.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return hasGitInput(context) || hasInlineSourceCode(context);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        if (hasInlineSourceCode(context)) {
            String filePath = stringValue(context.payload().get("filePath"), "DirectSecuritySource.java");
            return scanFile(filePath, sourceCode(context))
                    .map(this::successResult);
        }

        List<String> changedFiles = (List<String>) context.payload().get("changedFiles");
        String newRef = (String) context.payload().get("newRef");

        return Flux.fromIterable(changedFiles)
                .filter(file -> file.endsWith(".java"))
                .flatMap(file -> gitApiClient.getFileContent(file, newRef)
                        .flatMap(content -> scanFile(file, content)))
                .collectList()
                .map(allFindings -> {
                    List<SecurityFinding> flattened = allFindings.stream().flatMap(List::stream).toList();
                    AgentResult result = successResult(flattened);
                    log.info(result.summary());
                    return result;
                });
    }

    private AgentResult successResult(List<SecurityFinding> findings) {
        String summary = "SAST scan completed. Findings: " + findings.size();
        return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, Map.of("sastFindings", findings));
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

    private Mono<List<SecurityFinding>> scanFile(String filePath, String content) {
        if (content == null || content.isBlank()) {
            return Mono.just(Collections.emptyList());
        }
        return promptService.renderAsync("sastAgentPrompt", Map.of("filePath", filePath, "code", content))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                .map(tuple -> parseLlmResponse(tuple.getT1()));
    }

    private List<SecurityFinding> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty() || "[]".equals(cleanedJson)) {
                return Collections.emptyList();
            }
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode findingsNode = extractFindingsNode(root);
            if (findingsNode == null || findingsNode.isNull()) {
                return Collections.emptyList();
            }
            if (findingsNode.isArray()) {
                return objectMapper.convertValue(findingsNode, new TypeReference<>() {
                });
            }
            if (findingsNode.isObject()) {
                return List.of(objectMapper.convertValue(findingsNode, SecurityFinding.class));
            }
            return Collections.emptyList();
        } catch (JsonProcessingException e) {
            log.error("Failed to parse SAST JSON from LLM response: {}", jsonResponse, e);
            throw new ProcessingException("SAST LLM returned invalid JSON.", e);
        }
    }

    private JsonNode extractFindingsNode(JsonNode root) {
        if (root == null || root.isArray()) {
            return root;
        }
        for (String fieldName : List.of("findings", "sastFindings", "securityFindings", "items", "results")) {
            JsonNode candidate = root.get(fieldName);
            if (candidate != null) {
                return candidate;
            }
        }
        if (root.has("severity") || root.has("description") || root.has("findingId")) {
            return root;
        }
        return null;
    }
}
