package com.svedentsov.rag.agent.testanalysis.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.agent.ToolAgent;
import com.svedentsov.rag.agent.testanalysis.model.TestRefactoringResult;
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
@RequiredArgsConstructor
public class TestSmellRefactorerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "test-smell-refactorer";
    }

    @Override
    public String getDescription() {
        return "Анализирует код автотеста на 'запахи' и предлагает отрефакторенную версию.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("testCode");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String testCode = (String) context.payload().get("testCode");
        log.info("TestSmellRefactorerAgent: запуск анализа и рефакторинга кода...");
        return promptService.renderAsync("testSmellRefactorerPrompt", Map.of("testCode", testCode))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                .map(tuple -> parseLlmResponse(tuple.getT1()))
                .map(refactoringResult -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Рефакторинг кода успешно предложен. Найдено запахов: " + refactoringResult.smellsFound().size(),
                        Map.of("refactoringResult", refactoringResult)
                ));
    }

    private TestRefactoringResult parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, TestRefactoringResult.class);
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM для TestRefactoringResult: {}", jsonResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON для TestRefactoringResult.", e);
        }
    }
}
