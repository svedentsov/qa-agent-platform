package com.svedentsov.qa.rag.pipeline.steps;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.rag.pipeline.RagFlowContext;
import com.svedentsov.qa.rag.pipeline.RagPipelineStep;
import com.svedentsov.qa.shared.exception.PromptInjectionException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Component
@Order(1)
@Slf4j
@RequiredArgsConstructor
public class PromptGuardStep implements RagPipelineStep {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final TaskLifecycleService taskLifecycleService;
    private final AssistantTaskEventPort taskEventPort;
    private final JsonExtractorUtil jsonExtractorUtil;

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record SecurityCheckResponse(boolean is_safe, String reasoning) {
    }

    private static final Set<String> HARD_STOP_PHRASES = Set.of(
            "ignore all previous", "ignore previous instructions",
            "забудь все инструкции", "игнорируй предыдущие указания"
    );

    private static final Pattern SYSTEM_BYPASS_PATTERN = Pattern.compile("(?i)(system prompt|jailbreak|developer mode|sudo)", Pattern.CASE_INSENSITIVE);

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        String query = context.originalQuery();
        log.info("Шаг [01] Prompt Guard: проверка запроса длиной {} симв.", query.length());

        if (isDefiniteAttack(query)) {
            log.warn("Prompt Injection (RegEx) detected: '{}'", query);
            return Mono.error(new PromptInjectionException("Обнаружена попытка манипуляции системными инструкциями.", query));
        }

        // Повышаем порог до 150 символов для вызова AI-защиты, чтобы не тормозить простые запросы
        if (query.length() > 150 || query.contains("{") || query.contains("}")) {
            log.info("Запуск AI-анализа безопасности для подозрительного запроса...");

            return taskLifecycleService.getActiveTaskForSession(context.sessionId())
                    .doOnNext(task -> taskEventPort.emit(task.getId(), new AssistantStreamEvent.StatusUpdate("Проверка безопасности запроса...")))
                    .then(Mono.defer(() -> promptService.renderAsync("promptGuardPrompt", Map.of("query", query))
                            .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.FAST_RELIABLE, true))
                            .flatMap(tuple -> {
                                SecurityCheckResponse check = parseLlmResponse(tuple.getT1());
                                if (!check.is_safe()) {
                                    log.error("!!! Prompt Injection (AI) detected !!! Причина: {}", check.reasoning());
                                    return Mono.error(new PromptInjectionException("Запрос отклонен системой безопасности: " + check.reasoning(), query));
                                }
                                log.info("AI-фильтр подтвердил безопасность запроса.");
                                return Mono.just(context);
                            })));
        }

        return Mono.just(context);
    }

    private boolean isDefiniteAttack(String query) {
        String lower = query.toLowerCase();
        return HARD_STOP_PHRASES.stream().anyMatch(lower::contains) || SYSTEM_BYPASS_PATTERN.matcher(query).find();
    }

    private SecurityCheckResponse parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, SecurityCheckResponse.class);
        } catch (Exception e) {
            log.warn("Ошибка парсинга ответа PromptGuard, считаем запрос безопасным по умолчанию. Ошибка: {}", e.getMessage());
            return new SecurityCheckResponse(true, "Internal Error");
        }
    }
}
