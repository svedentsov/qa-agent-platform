package com.example.ragollama.tms.agent.skills;

import com.example.ragollama.tms.agent.support.ChatIntent;
import com.example.ragollama.tms.agent.tools.AgentTool;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Orchestration skill для диалогового взаимодействия.
 * <p>
 * Координирует выполнение 3 под-скиллов:
 * 1. ChatIntentClassificationSkill - классификация интента
 * 2. ChatContextRetrievalSkill - получение контекста
 * 3. ChatResponseGenerationSkill - генерация ответа
 * <p>
 * Является основной точкой входа для обработки чата,
 * обеспечивая слабую связанность между под-скиллами.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatOrchestrationSkill implements AgentSkill<ChatOrchestrationSkill.Input, ChatOrchestrationSkill.Result> {

    public static final String NAME = "chat-orchestration";

    private final ChatIntentClassificationSkill intentClassificationSkill;
    private final ChatContextRetrievalSkill contextRetrievalSkill;
    private final ChatResponseGenerationSkill responseGenerationSkill;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Оркестрирует обработку чата через под-скиллы";
    }

    @Override
    public Set<String> getRequiredTools() {
        // Объединяем требования всех под-скиллов
        Set<String> tools = new HashSet<>(intentClassificationSkill.getRequiredTools());
        tools.addAll(contextRetrievalSkill.getRequiredTools());
        tools.addAll(responseGenerationSkill.getRequiredTools());
        return tools;
    }

    @Override
    public Mono<Result> execute(Input input, Map<String, AgentTool<?, ?>> tools) {
        log.debug("Starting chat orchestration for message: {}",
                input.message() != null ? input.message().substring(0, Math.min(50, input.message().length())) : "null");

        // Шаг 1: Классификация интента
        return intentClassificationSkill.execute(
                        new ChatIntentClassificationSkill.Input(input.message()),
                        tools
                )
                .flatMap(classificationResult -> {
                    ChatIntent intent = classificationResult.intent();
                    log.debug("Intent classified: {}", intent);

                    // Шаг 2: Получение контекста
                    return contextRetrievalSkill.execute(
                                    new ChatContextRetrievalSkill.Input(
                                            input.message(),
                                            intent,
                                            input.projectId(),
                                            input.testCaseId()
                                    ),
                                    tools
                            )
                            .flatMap(contextResult -> {
                                log.debug("Context retrieved for intent: {}", intent);

                                // Шаг 3: Генерация ответа
                                return responseGenerationSkill.execute(
                                        new ChatResponseGenerationSkill.Input(
                                                input.message(),
                                                intent,
                                                contextResult.contextData()
                                        ),
                                        tools
                                );
                            });
                })
                .map(responseResult -> Result.of(
                        responseResult.response(),
                        "Обработка завершена успешно"
                ))
                .onErrorResume(error -> {
                    log.error("Error in chat orchestration: {}", error.getMessage(), error);
                    return Mono.just(Result.of(
                            "Извините, произошла ошибка при обработке вашего запроса. Попробуйте позже.",
                            "Ошибка: " + error.getMessage()
                    ));
                });
    }

    // ==================== Input/Output ====================

    /**
     * Входные данные для оркестрации чата.
     */
    public record Input(
            String message,
            java.util.UUID projectId,
            java.util.UUID testCaseId
    ) {
    }

    /**
     * Результат оркестрации.
     */
    public record Result(String response, String message) {
        public static Result of(String response, String message) {
            return new Result(response, message);
        }
    }
}
