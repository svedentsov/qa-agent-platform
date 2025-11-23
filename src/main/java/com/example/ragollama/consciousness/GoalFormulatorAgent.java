package com.example.ragollama.consciousness;

import com.example.ragollama.shared.exception.LlmJsonResponseParseException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * L6 Агент, отвечающий за формирование "Желаний" (Desires) системы.
 * <p>
 * На основе текущих "Убеждений", он генерирует список потенциальных,
 * высокоуровневых целей для самосовершенствования или исследования.
 */
@Service
@RequiredArgsConstructor
public class GoalFormulatorAgent {

    private record PotentialGoals(List<PotentialGoal> goals) {
    }

    public record PotentialGoal(String goal, Map<String, Object> context, String justification) {
    }

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    /**
     * Генерирует список потенциальных целей на основе убеждений системы.
     *
     * @param beliefs Текущие убеждения системы.
     * @return {@link Mono} со списком потенциальных целей.
     */
    public Mono<List<PotentialGoal>> formulateGoals(Beliefs beliefs) {
        try {
            String beliefsJson = objectMapper.writeValueAsString(beliefs);
            return promptService.renderAsync("goalFormulatorPrompt", Map.of("beliefs_json", beliefsJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseResponse(tuple.getT1()).goals());
        } catch (JsonProcessingException e) {
            return Mono.error(new RuntimeException("Ошибка сериализации Beliefs для GoalFormulator", e));
        }
    }

    private PotentialGoals parseResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                return new PotentialGoals(Collections.emptyList());
            }
            return objectMapper.readValue(cleanedJson, PotentialGoals.class);
        } catch (JsonProcessingException e) {
            throw new LlmJsonResponseParseException("GoalFormulatorAgent LLM вернул невалидный JSON.", e, jsonResponse);
        }
    }
}
