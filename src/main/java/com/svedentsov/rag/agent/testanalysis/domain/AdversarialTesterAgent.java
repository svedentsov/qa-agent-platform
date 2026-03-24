package com.svedentsov.rag.agent.testanalysis.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.*;
import com.svedentsov.rag.shared.exception.ProcessingException;
import com.svedentsov.rag.shared.llm.LlmClient;
import com.svedentsov.rag.shared.llm.ModelCapability;
import com.svedentsov.rag.shared.prompts.PromptService;
import com.svedentsov.rag.shared.util.JsonExtractorUtil;
import com.svedentsov.rag.tms.domain.testcase.model.GeneratedTestCase;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.TESTING, tags = {"adversarial", "negative-testing", "edge-cases", "test-generation"})
@RequiredArgsConstructor
public class AdversarialTesterAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "adversarial-tester";
    }

    @Override
    public String getDescription() {
        return "Анализирует существующий тест и генерирует негативные и граничные тесты для упущенных сценариев.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("requirementsText") && context.payload().containsKey("initialTestCase");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String requirements = (String) context.payload().get("requirementsText");
        GeneratedTestCase initialTest = (GeneratedTestCase) context.payload().get("initialTestCase");

        // Валидация входных данных
        if (requirements == null || requirements.isBlank()) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Отсутствуют требования (requirementsText) для анализа",
                    Map.of()
            ));
        }
        if (initialTest == null) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Отсутствует исходный тест-кейс (initialTestCase) для анализа",
                    Map.of()
            ));
        }

        try {
            String initialTestJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(initialTest);

            // Используем HashMap вместо Map.of() для поддержки null-значений
            Map<String, Object> promptParams = new HashMap<>();
            promptParams.put("requirements", requirements);
            promptParams.put("initial_test_json", initialTestJson);

            return promptService.renderAsync("adversarialTesterPrompt", promptParams)
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(adversarialCases -> {
                        log.info("AdversarialTesterAgent сгенерировал {} дополнительных тестов.", adversarialCases.size());
                        return new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                "Анализ завершен, сгенерировано " + adversarialCases.size() + " дополнительных тестов.",
                                Map.of("adversarialTestCases", adversarialCases)
                        );
                    });
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации исходного теста", e));
        }
    }

    private List<GeneratedTestCase> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new ProcessingException("AdversarialTesterAgent LLM вернул невалидный JSON.", e);
        }
    }
}
