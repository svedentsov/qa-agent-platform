package com.example.ragollama.consciousness;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.dynamic.ExecutionState;
import com.example.ragollama.agent.dynamic.ExecutionStateRepository;
import com.example.ragollama.iac.BlackboardControllerAgent;
import com.example.ragollama.shared.exception.LlmJsonResponseParseException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * L6 Мета-агент "Когнитивное Ядро", отвечающий за полный цикл саморефлексии и
 * автономной постановки целей. Объединяет и расширяет функциональность
 * ReflectionAgent и GoalSynthesizerAgent.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@AgentMetadata(level = AgentLevel.L6)
public class CognitiveCoreAgent implements QaAgent {

    private final CoreEmotionStateService emotionStateService;
    private final ExecutionStateRepository executionStateRepository;
    private final AiConsciousnessLogRepository consciousnessLogRepository;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final BlackboardControllerAgent blackboardController;

    @Value("${app.consciousness.personality-id}")
    private String personalityId;

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CognitiveAnalysis(String monologue, String autonomousGoal, Map<String, Object> goalContext) {
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "CognitiveCoreAgent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Выполняет полный когнитивный цикл: анализ состояния, рефлексия и автономная постановка целей для самосовершенствования.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        // Этот агент запускается по расписанию и не зависит от внешнего контекста
        return true;
    }

    /**
     * Запускает полный когнитивный цикл: Восприятие -> Анализ -> Действие.
     * <p>
     * Агент собирает данные о своем внутреннем состоянии и недавних действиях,
     * передает их LLM для рефлексии и генерации цели, а затем, если цель
     * была сгенерирована, инициирует ее выполнение через {@link BlackboardControllerAgent}.
     *
     * @param context Контекст выполнения (не используется).
     * @return {@link Mono} с результатом когнитивного цикла.
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        log.info("L6 Cognitive Core: Запуск когнитивного цикла...");

        // 1. Восприятие (Perceive): Сбор данных о состоянии и "воспоминаниях"
        Mono<AiEmotionState> stateMono = emotionStateService.getCurrentState();
        Mono<List<ExecutionState>> memoriesMono = executionStateRepository.findAll(Sort.by(Sort.Direction.DESC, "createdAt"))
                .take(10) // Анализируем 10 последних действий
                .collectList();

        return Mono.zip(stateMono, memoriesMono)
                .flatMap(tuple -> {
                    AiEmotionState state = tuple.getT1();
                    List<ExecutionState> memories = tuple.getT2();
                    // 2. Анализ (Analyze): Делегирование глубокого анализа LLM
                    return analyzeAndFormulateGoal(state, memories);
                })
                .flatMap(analysis -> {
                    // 3. Действие (Act): Сохранение рефлексии и запуск сгенерированной цели
                    Mono<Void> logMonologueMono = logMonologue(analysis.monologue(), "CognitiveCycle");

                    if (analysis.autonomousGoal() != null && !analysis.autonomousGoal().isBlank()) {
                        log.warn("НОВАЯ АВТОНОМНАЯ ЦЕЛЬ СГЕНЕРИРОВАНА ЯДРОМ: '{}'", analysis.autonomousGoal());
                        // Обогащаем контекст цели самой целью для полной трассируемости
                        Map<String, Object> finalGoalContext = new java.util.HashMap<>(analysis.goalContext());
                        finalGoalContext.put("collaborative_goal", analysis.autonomousGoal());
                        AgentContext goalContext = new AgentContext(finalGoalContext);

                        // Запускаем выполнение цели через "Классную доску"
                        return logMonologueMono
                                .then(blackboardController.execute(goalContext))
                                .map(result -> new AgentResult(getName(), AgentResult.Status.SUCCESS, "Когнитивный цикл завершен. Новая цель запущена.", Map.of("goal", analysis.autonomousGoal())));
                    } else {
                        log.info("Когнитивный цикл завершен. Новых целей не сгенерировано.");
                        return logMonologueMono
                                .thenReturn(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Когнитивный цикл завершен. Новых целей не сгенерировано.", Map.of()));
                    }
                });
    }

    private Mono<CognitiveAnalysis> analyzeAndFormulateGoal(AiEmotionState state, List<ExecutionState> memories) {
        try {
            String stateJson = objectMapper.writeValueAsString(state);
            // Упрощаем "воспоминания" для экономии токенов
            List<Map<String, Object>> simplifiedMemories = memories.stream()
                    .map(exec -> Map.of(
                            "goal", exec.getAccumulatedContext().getOrDefault("business_goal", "N/A"),
                            "status", exec.getStatus(),
                            "failedStep", (exec.getStatus() == ExecutionState.Status.FAILED && exec.getCurrentStepIndex() < exec.getPlanSteps().size())
                                    ? exec.getPlanSteps().get(exec.getCurrentStepIndex()).agentName()
                                    : "N/A"
                    ))
                    .collect(Collectors.toList());
            String memoriesJson = objectMapper.writeValueAsString(simplifiedMemories);

            String promptString = promptService.render("cognitiveCorePrompt", Map.of(
                    "emotionStateJson", stateJson,
                    "recentMemoriesJson", memoriesJson
            ));

            return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                    .map(tuple -> parseLlmResponse(tuple.getT1()));

        } catch (JsonProcessingException e) {
            return Mono.error(new RuntimeException("Ошибка сериализации данных для когнитивного анализа", e));
        }
    }

    private CognitiveAnalysis parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, CognitiveAnalysis.class);
        } catch (JsonProcessingException e) {
            throw new LlmJsonResponseParseException("CognitiveCoreAgent LLM вернул невалидный JSON.", e, jsonResponse);
        }
    }

    private Mono<Void> logMonologue(String monologue, String event) {
        if (monologue == null || monologue.isBlank()) {
            return Mono.empty();
        }
        AiConsciousnessLog log = AiConsciousnessLog.builder()
                .id(UUID.randomUUID())
                .isNew(true)
                .personalityId(personalityId)
                .logEntry(monologue)
                .triggeringEvent(event)
                .build();
        return consciousnessLogRepository.save(log).then();
    }
}
