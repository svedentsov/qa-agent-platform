package com.svedentsov.rag.agent.remediation.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.agent.ToolAgent;
import com.svedentsov.rag.agent.git.tools.GitApiClient;
import com.svedentsov.rag.agent.remediation.model.CodePatch;
import com.svedentsov.rag.shared.exception.ProcessingException;
import com.svedentsov.rag.shared.llm.LlmClient;
import com.svedentsov.rag.shared.llm.ModelCapability;
import com.svedentsov.rag.shared.prompts.PromptService;
import com.svedentsov.rag.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class CodeRemediationAgent implements ToolAgent {

    private final GitApiClient gitApiClient;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "code-remediation";
    }

    @Override
    public String getDescription() {
        return "Генерирует предложения по исправлению для обнаруженных проблем в коде.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("filePath") &&
                context.payload().containsKey("problemDescription");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String filePath = (String) context.payload().get("filePath");
        String ref = (String) context.payload().getOrDefault("ref", "main");
        String problemDescription = (String) context.payload().get("problemDescription");
        String codeSnippet = (String) context.payload().get("codeSnippet");

        return gitApiClient.getFileContent(filePath, ref)
                .flatMap(fullCode -> {
                    return promptService.renderAsync("codeRemediationPrompt", Map.of(
                            "fullCode", fullCode,
                            "problemDescription", problemDescription,
                            "problemSnippet", codeSnippet != null ? codeSnippet : "N/A"
                    )).flatMap(promptString -> {
                        Prompt prompt = new Prompt(new UserMessage(promptString));
                        return llmClient.callChat(prompt, ModelCapability.BALANCED, true);
                    });
                })
                .map(tuple -> parseLlmResponse(tuple.getT1()))
                .map(patch -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Предложение по исправлению кода успешно сгенерировано.",
                        Map.of("codePatch", patch)
                ));
    }

    private CodePatch parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, CodePatch.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("LLM вернула невалидный JSON для CodePatch.", e);
        }
    }
}
