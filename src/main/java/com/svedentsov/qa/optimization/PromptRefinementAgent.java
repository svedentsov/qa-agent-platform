package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.optimization.model.InteractionAnalysisReport;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class PromptRefinementAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "prompt-refinement";
    }

    @Override
    public String getDescription() {
        return "Анализирует неэффективность и предлагает улучшение для промпта.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("interactionAnalysis");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        InteractionAnalysisReport analysis;
        try {
            analysis = toInteractionAnalysisReport(context.payload().get("interactionAnalysis"));
        } catch (IllegalArgumentException e) {
            return Mono.error(new ProcessingException("Некорректный формат interactionAnalysis.", e));
        }
        String targetPromptName = "planningAgent";
        String originalPrompt;
        try {
            originalPrompt = new String(new ClassPathResource("prompts/planning-agent-prompt.ftl").getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return Mono.error(new ProcessingException("Не удалось прочитать исходный промпт.", e));
        }

        try {
            String analysisJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(analysis);
            return promptService.renderAsync("promptRefinementPrompt", Map.of(
                            "analysis_json", analysisJson,
                            "prompt_name", targetPromptName,
                            "original_prompt", originalPrompt
                    )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                    .map(diff -> new AgentResult(
                            getName(), AgentResult.Status.SUCCESS,
                            "Предложено улучшение для промпта '" + targetPromptName + "'.",
                            Map.of("promptDiff", diff.getT1())
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации анализа.", e));
        }
    }

    private InteractionAnalysisReport toInteractionAnalysisReport(Object value) {
        if (value instanceof InteractionAnalysisReport report) {
            return report;
        }
        if (value == null) {
            throw new IllegalArgumentException("interactionAnalysis is required");
        }
        return objectMapper.convertValue(value, InteractionAnalysisReport.class);
    }
}
