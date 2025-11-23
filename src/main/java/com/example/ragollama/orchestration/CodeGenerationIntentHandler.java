package com.example.ragollama.orchestration;

import com.example.ragollama.agent.codegeneration.domain.CodeGenerationService;
import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.chat.domain.ChatHistoryService;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.dto.UniversalSyncResponse;
import com.example.ragollama.orchestration.handlers.IntentHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Обработчик для намерения "Генерация кода".
 * Адаптирован для поддержки любого языка программирования и неблокирующего создания промптов.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class CodeGenerationIntentHandler implements IntentHandler {

    private final CodeGenerationService codeGenerationService;
    private final DialogManager dialogManager;
    private final ChatHistoryService chatHistoryService;

    // Регулярка для поиска языка в начале markdown блока: ```python
    private static final Pattern CODE_BLOCK_LANGUAGE_PATTERN = Pattern.compile("^\\s*```(\\w+)");

    @Override
    public QueryIntent canHandle() {
        return QueryIntent.CODE_GENERATION;
    }

    @Override
    public CompletableFuture<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session ->
                        chatHistoryService.getLastNMessages(session.getSessionId(), 10)
                                .flatMap(history -> codeGenerationService.generateCode(request.toCodeGenerationRequest())
                                        .flatMap(response -> {
                                            // Пытаемся определить язык из сгенерированного контента
                                            String detectedLang = detectLanguage(response.generatedCode());

                                            return dialogManager.saveTurn(
                                                    session,
                                                    request.query(),
                                                    response.generatedCode(),
                                                    taskId,
                                                    response.finalPrompt()
                                            ).thenReturn(new UniversalSyncResponse(
                                                    null,
                                                    response.generatedCode(),
                                                    detectedLang, // Используем определенный язык
                                                    null, null,
                                                    response.finalPrompt(),
                                                    null, canHandle(), null
                                            ));
                                        }))
                ).toFuture();
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMapMany(session ->
                        chatHistoryService.getLastNMessages(session.getSessionId(), 10)
                                .flatMapMany(history ->
                                        // ИСПРАВЛЕНО: createPrompt теперь возвращает Mono<Prompt>, используем flatMapMany
                                        codeGenerationService.createPrompt(request.toCodeGenerationRequest())
                                                .flatMapMany(prompt -> {
                                                    String finalPromptContent = prompt.getContents();
                                                    final StringBuilder fullResponseBuilder = new StringBuilder();

                                                    return codeGenerationService.generateCodeStream(prompt)
                                                            .doOnNext(fullResponseBuilder::append)
                                                            .map(text -> (UniversalResponse) new UniversalResponse.Content(text))
                                                            .concatWith(Mono.defer(() -> {
                                                                String fullCode = fullResponseBuilder.toString();
                                                                String detectedLang = detectLanguage(fullCode);

                                                                return Mono.just(new UniversalResponse.Code(
                                                                        fullCode,
                                                                        detectedLang,
                                                                        finalPromptContent
                                                                ));
                                                            }))
                                                            .doFinally(signalType -> {
                                                                if (signalType == SignalType.CANCEL) {
                                                                    log.warn("Поток генерации кода отменен. TaskId: {}", taskId);
                                                                }
                                                                String fullResponse = fullResponseBuilder.toString();
                                                                if (!fullResponse.isBlank()) {
                                                                    dialogManager.saveTurn(session, request.query(), fullResponse, taskId, finalPromptContent)
                                                                            .subscribe(null, error -> log.error("Ошибка сохранения кода", error));
                                                                }
                                                            });
                                                })
                                )
                );
    }

    /**
     * Извлекает название языка из первой строки markdown блока.
     * Пример: ```python -> python
     */
    private String detectLanguage(String code) {
        if (code == null || code.isBlank()) return "java"; // Fallback по умолчанию
        Matcher matcher = CODE_BLOCK_LANGUAGE_PATTERN.matcher(code);
        if (matcher.find()) {
            return matcher.group(1).toLowerCase();
        }
        return "java"; // Fallback если язык не указан
    }
}
