package com.example.ragollama.agent.codegeneration.domain;

import com.example.ragollama.agent.codegeneration.api.dto.CodeGenerationRequest;
import com.example.ragollama.agent.codegeneration.api.dto.CodeGenerationResponse;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Сервис, реализующий логику агента для генерации кода.
 * Обновлен для использования полностью неблокирующего API.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CodeGenerationService {

    private final LlmClient llmClient;
    private final PromptService promptService;

    // Регулярка для поиска языка в начале markdown блока: ```python
    private static final Pattern CODE_BLOCK_LANGUAGE_PATTERN = Pattern.compile("^\\s*```(\\w+)");

    /**
     * Асинхронно создает объект Prompt на основе запроса.
     *
     * @param request DTO запроса.
     * @return Mono с готовым объектом Prompt.
     */
    public Mono<Prompt> createPrompt(CodeGenerationRequest request) {
        // Используем renderAsync вместо блокирующего render
        return promptService.renderAsync("codeGenerationPrompt", Map.of(
                "instruction", request.instruction(),
                "context", request.context()
        )).map(Prompt::new);
    }

    /**
     * Асинхронно генерирует фрагмент кода на основе запроса.
     * Автоматически определяет язык программирования из ответа LLM.
     *
     * @param request DTO с инструкцией и контекстом для генерации.
     * @return {@link Mono}, который по завершении будет содержать
     * {@link CodeGenerationResponse} со сгенерированным кодом и определенным языком.
     */
    public Mono<CodeGenerationResponse> generateCode(CodeGenerationRequest request) {
        log.info("CodeGenerationAgent: получен запрос на генерацию кода.");

        return createPrompt(request)
                .flatMap(prompt -> llmClient.callChat(prompt, ModelCapability.BALANCED, false) // isJson = false
                        .map(tuple -> {
                            String content = tuple.getT1();
                            String finalPrompt = tuple.getT2().getContents();
                            String detectedLang = detectLanguage(content);

                            return new CodeGenerationResponse(content, detectedLang, finalPrompt);
                        }));
    }

    /**
     * Асинхронно генерирует фрагмент кода в потоковом режиме.
     *
     * @param request DTO с инструкцией.
     * @return Flux с токенами.
     */
    public Flux<String> generateCodeStream(CodeGenerationRequest request) {
        return createPrompt(request)
                .flatMapMany(this::generateCodeStream);
    }

    /**
     * Асинхронно генерирует фрагмент кода в потоковом режиме на основе готового промпта.
     *
     * @param prompt Готовый промпт.
     * @return {@link Flux}, который по мере генерации будет передавать
     * фрагменты (токены) сгенерированного кода.
     */
    public Flux<String> generateCodeStream(Prompt prompt) {
        log.info("CodeGenerationAgent: получен потоковый запрос на генерацию кода.");
        return llmClient.streamChat(prompt, ModelCapability.BALANCED);
    }

    /**
     * Извлекает название языка из первой строки markdown блока.
     * Пример: ```python -> python
     * Если язык не указан, возвращает "java" как дефолтное значение.
     */
    private String detectLanguage(String code) {
        if (code == null || code.isBlank()) return "java";
        Matcher matcher = CODE_BLOCK_LANGUAGE_PATTERN.matcher(code);
        if (matcher.find()) {
            return matcher.group(1).toLowerCase();
        }
        return "java";
    }
}
