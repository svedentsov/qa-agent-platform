package com.svedentsov.qa.agent.security.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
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
        return "Выполняет статическое сканирование (SAST) измененного Java-кода на предмет уязвимостей.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("changedFiles") && context.payload().containsKey("newRef");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        List<String> changedFiles = (List<String>) context.payload().get("changedFiles");
        String newRef = (String) context.payload().get("newRef");

        return Flux.fromIterable(changedFiles)
                .filter(file -> file.endsWith(".java"))
                .flatMap(file -> gitApiClient.getFileContent(file, newRef)
                        .flatMap(content -> scanFile(file, content))
                )
                .collectList()
                .map(allFindings -> {
                    List<SecurityFinding> flattened = allFindings.stream().flatMap(List::stream).toList();
                    String summary = "SAST-сканирование завершено. Найдено уязвимостей: " + flattened.size();
                    log.info(summary);
                    return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, Map.of("sastFindings", flattened));
                });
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
            log.error("Не удалось распарсить JSON-ответ от SAST LLM: {}", jsonResponse, e);
            throw new ProcessingException("SAST LLM вернул невалидный JSON.", e);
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
