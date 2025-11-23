package com.example.ragollama.optimization;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.agent.registry.ToolRegistryService;
import com.example.ragollama.shared.exception.LlmJsonResponseParseException;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * L4 Сервис-оркестратор, реализующий итеративный, самокорректирующийся
 * процесс планирования рабочего процесса (workflow).
 * <p>
 * Этот сервис заменяет однократный вызов LLM на надежный цикл "генерация-проверка-исправление",
 * что значительно повышает отказоустойчивость автономной системы.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SelfCorrectingPlannerService {

    private static final int MAX_CORRECTION_ATTEMPTS = 2;

    private final LlmClient llmClient;
    private final ToolRegistryService toolRegistryService;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final PlanValidatorAgent planValidator;

    /**
     * Создает валидный граф выполнения (DAG) для достижения высокоуровневой цели.
     * <p>
     * Реализует цикл самокоррекции: генерирует черновик плана, валидирует его,
     * и в случае ошибок, отправляет его обратно LLM на исправление.
     *
     * @param goal    Задача на естественном языке.
     * @param context Начальные данные для выполнения.
     * @return {@link Mono} со списком узлов {@link ComputableGraph.Node}, представляющих валидный граф.
     * @throws ProcessingException если не удалось сгенерировать валидный план за установленное число попыток.
     */
    public Mono<List<ComputableGraph.Node>> createWorkflow(String goal, Map<String, Object> context) {
        return generatePlanAttempt(goal, context, null, null, 0);
    }

    private Mono<List<ComputableGraph.Node>> generatePlanAttempt(String goal, Map<String, Object> context, List<ComputableGraph.Node> flawedPlan, List<String> errors, int attempt) {
        if (attempt >= MAX_CORRECTION_ATTEMPTS) {
            return Mono.error(new ProcessingException("Не удалось сгенерировать валидный план после " + attempt + " попыток."));
        }

        Mono<String> llmResponseMono;
        if (attempt == 0) {
            llmResponseMono = draftPlan(goal, context);
        } else {
            llmResponseMono = correctPlan(goal, flawedPlan, errors);
        }

        return llmResponseMono
                .map(this::parseWorkflow)
                .flatMap(draftPlan -> planValidator.execute(new AgentContext(Map.of("plan", draftPlan)))
                        .flatMap(validationResult -> {
                            boolean isValid = (boolean) validationResult.details().get("isValid");
                            if (isValid) {
                                log.info("Сгенерированный план успешно прошел валидацию (попытка {}).", attempt + 1);
                                return Mono.just(draftPlan);
                            } else {
                                log.warn("План не прошел валидацию (попытка {}). Запуск цикла коррекции...", attempt + 1);
                                List<String> validationErrors = (List<String>) validationResult.details().get("errors");
                                return generatePlanAttempt(goal, context, draftPlan, validationErrors, attempt + 1);
                            }
                        }));
    }

    private Mono<String> draftPlan(String goal, Map<String, Object> context) {
        String availableToolsJson = toolRegistryService.getToolDescriptionsAsJson();
        try {
            String contextAsJson = objectMapper.writeValueAsString(context);
            return promptService.renderAsync("workflowPlannerPrompt", Map.of(
                    "goal", goal,
                    "tools", availableToolsJson,
                    "context", contextAsJson
            )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                    .map(tuple -> tuple.getT1()));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка подготовки контекста для Workflow-планировщика.", e));
        }
    }

    private Mono<String> correctPlan(String goal, List<ComputableGraph.Node> flawedPlan, List<String> errors) {
        try {
            String flawedPlanJson = objectMapper.writeValueAsString(flawedPlan);
            String errorsJson = objectMapper.writeValueAsString(errors);
            return promptService.renderAsync("planCorrectionPrompt", Map.of(
                    "goal", goal,
                    "flawed_plan_json", flawedPlanJson,
                    "validation_errors_json", errorsJson
            )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                    .map(tuple -> tuple.getT1()));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка подготовки контекста для коррекции плана.", e));
        }
    }

    /**
     * Выполняет антихрупкий парсинг JSON-ответа от LLM.
     *
     * @param jsonResponse Сырой ответ от LLM.
     * @return Список узлов workflow.
     * @throws LlmJsonResponseParseException если не удалось извлечь валидный массив.
     */
    private List<ComputableGraph.Node> parseWorkflow(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                return Collections.emptyList();
            }

            JsonNode rootNode = objectMapper.readTree(cleanedJson);

            if (rootNode.isObject()) {
                JsonNode planNode = rootNode.has("plan") ? rootNode.get("plan") : rootNode.get("steps");
                if (planNode != null && planNode.isArray()) {
                    return objectMapper.convertValue(planNode, new TypeReference<>() {
                    });
                }
            }

            if (rootNode.isArray()) {
                return objectMapper.convertValue(rootNode, new TypeReference<>() {
                });
            }

            throw new LlmJsonResponseParseException("Ожидался JSON-массив или объект с ключом 'plan'/'steps', но получена иная структура.", null, jsonResponse);

        } catch (JsonProcessingException e) {
            throw new LlmJsonResponseParseException("Планировщик LLM вернул невалидный JSON-workflow.", e, jsonResponse);
        }
    }
}
