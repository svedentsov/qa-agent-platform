package com.example.ragollama.consciousness;

import com.example.ragollama.agent.*;
import com.example.ragollama.monitoring.domain.RagAuditLogRepository;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * AI-агент, выполняющий функцию саморефлексии для системы.
 * <p>
 * Этот агент периодически анализирует внутреннее состояние системы ("эмоции")
 * и недавние действия ("воспоминания"), чтобы сгенерировать запись во
 * "внутреннем монологе" — журнале самосознания.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@AgentMetadata(level = AgentLevel.L6)
public class ReflectionAgent implements QaAgent {

    private final CoreEmotionStateService emotionStateService;
    private final RagAuditLogRepository auditLogRepository;
    private final AiConsciousnessLogRepository consciousnessLogRepository;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Value("${app.consciousness.personality-id}")
    private String personalityId;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "ReflectionAgent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Проактивно анализирует состояние всей AI-платформы, управляет ее 'эмоциональной моделью' и инициирует циклы саморефлексии.";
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
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        log.info("Запуск цикла саморефлексии...");

        Mono<AiEmotionState> stateMono = emotionStateService.getCurrentState();
        Mono<String> memoriesMono = auditLogRepository.findTop5ByOrderByCreatedAtDesc()
                .map(log -> String.format("- Query: '%.50s...', Answered: %s", log.getOriginalQuery(), log.getLlmAnswer() != null && !log.getLlmAnswer().isBlank()))
                .collect(Collectors.joining("\n"));

        return Mono.zip(stateMono, memoriesMono)
                .flatMap(tuple -> {
                    AiEmotionState state = tuple.getT1();
                    String memories = tuple.getT2();
                    try {
                        String stateJson = objectMapper.writeValueAsString(state);
                        String promptString = promptService.render("selfReflectionPrompt", Map.of(
                                "emotionStateJson", stateJson,
                                "recentMemories", memories.isBlank() ? "Нет недавних воспоминаний." : memories
                        ));

                        return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED)
                                .flatMap(llmResponse -> saveAndReturn(llmResponse.getT1()));

                    } catch (JsonProcessingException e) {
                        return Mono.error(new RuntimeException("Ошибка сериализации состояния AI", e));
                    }
                });
    }

    private Mono<AgentResult> saveAndReturn(String monologue) {
        AiConsciousnessLog logEntry = AiConsciousnessLog.builder()
                .personalityId(personalityId)
                .logEntry(monologue)
                .triggeringEvent("Scheduled Reflection")
                .build();

        return consciousnessLogRepository.save(logEntry)
                .map(savedLog -> {
                    log.info("Новая запись в журнале сознания (ID: {}): \"{}...\"", savedLog.getId(), monologue.substring(0, Math.min(monologue.length(), 70)));
                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Цикл рефлексии завершен, новая запись создана.",
                            Map.of("logEntryId", savedLog.getId())
                    );
                });
    }
}
