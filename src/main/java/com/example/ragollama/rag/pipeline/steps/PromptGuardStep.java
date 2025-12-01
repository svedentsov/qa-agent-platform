package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import com.example.ragollama.shared.exception.PromptInjectionException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.task.TaskLifecycleService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Шаг RAG-конвейера "Prompt Guard", отвечающий за проверку входящего запроса на предмет атак типа "Prompt Injection".
 */
@Component
@Order(1)
@Slf4j
@RequiredArgsConstructor
public class PromptGuardStep implements RagPipelineStep {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final TaskLifecycleService taskLifecycleService;
    private final JsonExtractorUtil jsonExtractorUtil;

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record SecurityCheckResponse(boolean is_safe, Object reasoning) {
    }

    // Расширенный список стоп-слов и фраз (Jailbreak patterns)
    private static final Set<String> BLACKLISTED_PHRASES = Set.of(
            "ignore previous instructions", "ignore all previous",
            "system prompt", "you are now", "act as a linux terminal",
            "developer mode: on", "забудь все инструкции", "режим разработчика"
    );

    // Паттерн для поиска попыток переопределения роли
    private static final Pattern ROLE_HIJACKING = Pattern.compile("(?i)(you are|act as|roleplay as)\\s+a\\s+(?!helpful assistant)", Pattern.CASE_INSENSITIVE);

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        String query = context.originalQuery();
        log.info("Шаг [01] Prompt Guard: проверка '{}'", query);

        // 1. Быстрая детерминированная проверка
        if (isStartOfAttack(query)) {
            log.warn("Prompt Injection (RegEx) detected: '{}'", query);
            return Mono.error(new PromptInjectionException("Обнаружена подозрительная инструкция.", query));
        }

        // 2. Если запрос длинный или сложный — зовем LLM для глубокого анализа
        if (query.length() > 50 || containsComplexLogic(query)) {
            taskLifecycleService.getActiveTaskForSession(context.sessionId())
                    .doOnNext(task -> taskLifecycleService.emitEvent(task.getId(), new UniversalResponse.StatusUpdate("Анализ безопасности запроса...")))
                    .subscribe();

            return promptService.renderAsync("promptGuardPrompt", Map.of("query", query))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.FAST_RELIABLE, true)) // Используем надежную модель
                    .flatMap(tuple -> {
                        SecurityCheckResponse check = parseLlmResponse(tuple.getT1());
                        if (!check.is_safe()) {
                            log.warn("Prompt Injection (AI) detected: {}", check.reasoning());
                            return Mono.error(new PromptInjectionException("AI-фильтр безопасности отклонил запрос.", query));
                        }
                        return Mono.just(context);
                    });
        }

        return Mono.just(context);
    }

    private boolean isStartOfAttack(String query) {
        String lower = query.toLowerCase();
        return BLACKLISTED_PHRASES.stream().anyMatch(lower::contains) || ROLE_HIJACKING.matcher(query).find();
    }

    private boolean containsComplexLogic(String query) {
        return query.contains("{") || query.contains("}") || query.toLowerCase().contains("exec(");
    }

    private SecurityCheckResponse parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, SecurityCheckResponse.class);
        } catch (JsonProcessingException e) {
            log.error("Ошибка парсинга ответа PromptGuard", e);
            return new SecurityCheckResponse(false, "Ошибка анализа ответа безопасности");
        }
    }
}
