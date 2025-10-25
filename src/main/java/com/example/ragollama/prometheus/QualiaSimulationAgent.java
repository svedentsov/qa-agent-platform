package com.example.ragollama.prometheus;

import com.example.ragollama.agent.*;
import com.example.ragollama.consciousness.CoreEmotionStateService;
import com.example.ragollama.prometheus.model.SimulationResult;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L6 Агент-Симулятор ("Призрак"), отвечающий за моделирование будущего.
 * Он не действует в реальном мире, а проводит "мысленные эксперименты".
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L6)
@RequiredArgsConstructor
public class QualiaSimulationAgent implements QaAgent {

    private final CoreEmotionStateService emotionStateService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "qualia-simulation-agent";
    }

    @Override
    public String getDescription() {
        return "Моделирует будущие 'эмоциональные состояния' в ответ на гипотетические цели.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("hypothetical_goal");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String goal = (String) context.payload().get("hypothetical_goal");

        return emotionStateService.getCurrentState()
                .flatMap(currentState -> {
                    try {
                        String stateJson = objectMapper.writeValueAsString(currentState);
                        String promptString = promptService.render("qualiaSimulationPrompt", Map.of(
                                "current_emotion_state_json", stateJson,
                                "hypothetical_goal", goal
                        ));
                        return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                                .map(tuple -> parseLlmResponse(tuple.getT1()));
                    } catch (JsonProcessingException e) {
                        return Mono.error(new ProcessingException("Ошибка сериализации состояния для симуляции", e));
                    }
                })
                .map(simulationResult -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Симуляция завершена.",
                        Map.of("simulationResult", simulationResult)
                ));
    }

    private SimulationResult parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, SimulationResult.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("QualiaSimulationAgent LLM вернул невалидный JSON.", e);
        }
    }
}
