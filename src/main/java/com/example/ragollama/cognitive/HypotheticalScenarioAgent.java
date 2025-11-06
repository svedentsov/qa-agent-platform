package com.example.ragollama.cognitive;

import com.example.ragollama.agent.*;
import com.example.ragollama.cognitive.model.SimulationResult;
import com.example.ragollama.consciousness.CoreEmotionStateService;
import com.example.ragollama.shared.exception.LlmJsonResponseParseException;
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
import reactor.util.function.Tuple2;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;

/**
 * L6 Агент-Симулятор, отвечающий за моделирование будущего.
 * <p>
 * Этот агент не действует в реальном мире, а проводит "мысленные эксперименты",
 * прогнозируя исходы гипотетических целей. Он является ключевым компонентом
 * в BDI-архитектуре, позволяя когнитивному ядру оценивать потенциальные
 * цели перед их выбором в качестве "Намерения" (Intention).
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L6)
@RequiredArgsConstructor
public class HypotheticalScenarioAgent implements QaAgent {

    private final CoreEmotionStateService emotionStateService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "hypothetical-scenario-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Моделирует будущие 'эмоциональные состояния' в ответ на гипотетические цели.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("hypothetical_goal");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String goal = (String) context.payload().get("hypothetical_goal");

        return emotionStateService.getCurrentState()
                .flatMap(currentState -> {
                    try {
                        String stateJson = objectMapper.writeValueAsString(currentState);
                        String promptString = promptService.render("hypotheticalScenarioPrompt", Map.of(
                                "current_emotion_state_json", stateJson,
                                "hypothetical_goal", goal
                        ));
                        return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                                .map(Tuple2::getT1) // Извлекаем String из Tuple2<String, Prompt>
                                .map(this::parseLlmResponse);
                    } catch (JsonProcessingException e) {
                        return Mono.error(new LlmJsonResponseParseException("Ошибка сериализации состояния для симуляции", e, ""));
                    }
                })
                .map(simulationResult -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Симуляция завершена.",
                        Map.of("simulationResult", simulationResult)
                ));
    }

    /**
     * Безопасно парсит JSON-ответ от LLM в {@link SimulationResult}.
     *
     * @param jsonResponse Сырой ответ от LLM.
     * @return Валидный объект {@link SimulationResult}.
     */
    private SimulationResult parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            // Используем Optional для безопасного извлечения и предоставления defaults
            SimulationResult parsed = objectMapper.readValue(cleanedJson, SimulationResult.class);

            SimulationResult.Scenario bestCase = Optional.ofNullable(parsed.bestCase())
                    .orElse(new SimulationResult.Scenario("Симуляция не удалась.", Collections.emptyMap()));

            SimulationResult.Scenario worstCase = Optional.ofNullable(parsed.worstCase())
                    .orElse(new SimulationResult.Scenario("Симуляция не удалась.", Collections.emptyMap()));

            return new SimulationResult(bestCase, worstCase);

        } catch (JsonProcessingException e) {
            log.error("HypotheticalScenarioAgent LLM вернул невалидный JSON, используется fallback. Ответ: {}", jsonResponse, e);
            // В случае полного провала парсинга, возвращаем "безопасный" пустой объект
            SimulationResult.Scenario fallbackScenario = new SimulationResult.Scenario("Ошибка симуляции из-за невалидного ответа AI.", Collections.emptyMap());
            return new SimulationResult(fallbackScenario, fallbackScenario);
        }
    }
}
